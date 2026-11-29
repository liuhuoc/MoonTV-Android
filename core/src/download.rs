//! 下载引擎
//!
//! m3u8 分片并发下载 + 断点续传 + 进度回调。
//! 每个分片下载前检查本地是否已有且大小合理，有则跳过（断点续传）。
//! 任务状态实时写入 SQLite，App 被杀掉后重启可恢复列表。

use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::Arc;

use anyhow::{anyhow, Result};
use futures::stream::{self, StreamExt};
use reqwest::{Client, Url};
use tokio::sync::Mutex;
use tokio_util::sync::CancellationToken;

use crate::model::{DownloadStatus, DownloadTaskInfo};
use crate::storage::Storage;

const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36";
const DEFAULT_CONCURRENCY: usize = 6;

/// 下载进度回调 —— UniFFI 会把它暴露成 Kotlin interface
#[uniffi::export(callback_interface)]
pub trait DownloadListener: Send + Sync {
    fn on_progress(&self, task_id: String, downloaded: u64, total: u64);
    fn on_status(&self, task_id: String, status: DownloadStatus);
}

/// 打印到终端的监听器，CLI 和测试用
pub struct PrintListener;
impl DownloadListener for PrintListener {
    fn on_progress(&self, task_id: String, downloaded: u64, total: u64) {
        let pct = if total > 0 {
            (downloaded as f64 / total as f64) * 100.0
        } else {
            0.0
        };
        println!("  [{}] {:.1}% ({}/{} bytes)", task_id, pct, downloaded, total);
    }
    fn on_status(&self, task_id: String, status: DownloadStatus) {
        println!("  [{}] 状态 → {}", task_id, status.as_str());
    }
}

pub struct DownloadManager {
    http: Client,
    storage: Arc<Storage>,
    output_dir: PathBuf,
    listener: Mutex<Option<Box<dyn DownloadListener>>>,
    cancel_tokens: Mutex<HashMap<String, CancellationToken>>,
    concurrency: usize,
}

impl DownloadManager {
    pub fn new(storage: Arc<Storage>, output_dir: PathBuf) -> Self {
        Self {
            http: Client::builder()
                .timeout(std::time::Duration::from_secs(60))
                .build()
                .expect("HTTP client 初始化失败"),
            storage,
            output_dir,
            listener: Mutex::new(None),
            cancel_tokens: Mutex::new(HashMap::new()),
            concurrency: DEFAULT_CONCURRENCY,
        }
    }

    pub fn with_concurrency(mut self, n: usize) -> Self {
        self.concurrency = n.max(1);
        self
    }

    pub async fn set_listener(&self, listener: Box<dyn DownloadListener>) {
        *self.listener.lock().await = Some(listener);
    }

    async fn notify_progress(&self, id: &str, downloaded: u64, total: u64) {
        if let Some(l) = self.listener.lock().await.as_ref() {
            l.on_progress(id.to_string(), downloaded, total);
        }
    }

    async fn notify_status(&self, id: &str, status: DownloadStatus) {
        if let Some(l) = self.listener.lock().await.as_ref() {
            l.on_status(id.to_string(), status);
        }
    }

    /// 创建新任务，立即持久化
    pub fn create_task(&self, title: &str, episode_label: &str, url: &str) -> Result<String> {
        let id = format!(
            "{}-{}",
            chrono::Utc::now().timestamp_millis(),
            &uuid_like()
        );
        let task = DownloadTaskInfo {
            id: id.clone(),
            title: title.to_string(),
            episode_label: episode_label.to_string(),
            url: url.to_string(),
            status: DownloadStatus::Pending,
            progress: 0.0,
            downloaded_bytes: 0,
            total_bytes: 0,
            local_path: None,
            error: None,
        };
        self.storage.save_download_task(&task)?;
        Ok(id)
    }

    /// 启动（或恢复）一个任务
    pub async fn start_task(&self, id: &str) -> Result<PathBuf> {
        let mut task = self
            .storage
            .list_download_tasks()?
            .into_iter()
            .find(|t| t.id == id)
            .ok_or_else(|| anyhow!("任务不存在: {}", id))?;

        if task.status == DownloadStatus::Completed {
            if let Some(path) = &task.local_path {
                return Ok(PathBuf::from(path));
            }
        }

        let token = CancellationToken::new();
        self.cancel_tokens.lock().await.insert(id.to_string(), token.clone());

        self.update_status(&mut task, DownloadStatus::Downloading).await;

        let result = self.download_m3u8(&task, &token).await;

        self.cancel_tokens.lock().await.remove(id);

        match result {
            Ok(path) => {
                task.local_path = Some(path.to_string_lossy().to_string());
                task.status = DownloadStatus::Completed;
                task.progress = 100.0;
                self.storage.save_download_task(&task)?;
                self.notify_status(id, DownloadStatus::Completed).await;
                Ok(path)
            }
            Err(err) => {
                task.status = DownloadStatus::Failed;
                task.error = Some(format!("{:#}", err));
                self.storage.save_download_task(&task)?;
                self.notify_status(id, DownloadStatus::Failed).await;
                Err(err)
            }
        }
    }

    /// 取消任务
    pub async fn cancel_task(&self, id: &str) {
        if let Some(token) = self.cancel_tokens.lock().await.get(id) {
            token.cancel();
        }
        if let Some(mut task) = self
            .storage
            .list_download_tasks()
            .ok()
            .and_then(|v| v.into_iter().find(|t| t.id == id))
        {
            self.update_status(&mut task, DownloadStatus::Paused).await;
        }
    }

    async fn update_status(&self, task: &mut DownloadTaskInfo, status: DownloadStatus) {
        task.status = status;
        let _ = self.storage.save_download_task(task);
        self.notify_status(&task.id, status).await;
    }

    /// 核心下载流程：解析 m3u8 → 并发下载分片 → 合并
    async fn download_m3u8(&self, task: &DownloadTaskInfo, token: &CancellationToken) -> Result<PathBuf> {
        let segments = resolve_playlist(&self.http, &task.url).await?;
        if segments.is_empty() {
            return Err(anyhow!("播放列表中没有可下载分片"));
        }

        let task_dir = self.output_dir.join(&task.id);
        tokio::fs::create_dir_all(&task_dir).await?;

        let mut downloaded = 0u64;
        let mut completed_count = 0usize;
        let total = segments.len();
        let abort = Arc::new(AtomicBool::new(false));

        // 转成拥有所有权的 (idx, String)，避免异步闭包里的生命周期泛化问题
        let owned_segments: Vec<(usize, String)> = segments
            .into_iter()
            .enumerate()
            .map(|(idx, url)| (idx, url))
            .collect();
        let results = stream::iter(owned_segments)
            .map(|(idx, seg_url)| {
                let http = self.http.clone();
                let dir = task_dir.clone();
                let token = token.clone();
                let abort = abort.clone();
                async move {
                    if token.is_cancelled() || abort.load(Ordering::Relaxed) {
                        return Ok(0u64);
                    }
                    let path = dir.join(format!("{:05}.ts", idx));
                    // 断点续传：已存在且非空就跳过
                    if let Ok(meta) = tokio::fs::metadata(&path).await {
                        if meta.len() > 0 && meta.is_file() {
                            return Ok(meta.len());
                        }
                    }
                    let resp = http
                        .get(&seg_url)
                        .header("User-Agent", USER_AGENT)
                        .send()
                        .await?;
                    if !resp.status().is_success() {
                        return Err(anyhow!("分片 {} HTTP {}", idx, resp.status()));
                    }
                    let bytes = resp.bytes().await?;
                    tokio::fs::write(&path, &bytes).await?;
                    Ok(bytes.len() as u64)
                }
            })
            .buffer_unordered(self.concurrency)
            .collect::<Vec<Result<u64>>>()
            .await;

        for r in results {
            match r {
                Ok(n) => {
                    downloaded += n;
                    completed_count += 1;
                    let _ = completed_count;
                    self.notify_progress(&task.id, downloaded, total as u64).await;
                }
                Err(e) => {
                    abort.store(true, Ordering::Relaxed);
                    return Err(e);
                }
            }
        }

        if token.is_cancelled() {
            return Err(anyhow!("任务已取消"));
        }

        // 合并分片为单个 TS 文件
        let final_path = self.output_dir.join(format!("{}.ts", task.id));
        merge_segments(&task_dir, &final_path).await?;
        // 清理分片临时目录
        let _ = tokio::fs::remove_dir_all(&task_dir).await;

        Ok(final_path)
    }

    pub fn list_tasks(&self) -> Result<Vec<DownloadTaskInfo>> {
        self.storage.list_download_tasks()
    }

    pub fn delete_task(&self, id: &str) -> Result<()> {
        self.storage.delete_download_task(id)
    }
}

/// 生成短随机串（避免额外依赖 uuid）
fn uuid_like() -> String {
    use std::time::{SystemTime, UNIX_EPOCH};
    let nanos = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default()
        .subsec_nanos();
    format!("{:08x}", nanos)
}

/// 解析 m3u8：master 列表自动选最高码率线路，再展开 media 列表
pub async fn resolve_playlist(client: &Client, url: &str) -> Result<Vec<String>> {
    let resp = client
        .get(url)
        .header("User-Agent", USER_AGENT)
        .send()
        .await?;
    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let text = resp.text().await?;
    let base = Url::parse(url)?;

    if text.contains("#EXT-X-STREAM-INF") {
        // master playlist：取 BANDWIDTH 最高的变体
        let lines: Vec<&str> = text.lines().collect();
        let mut best: Option<(u64, &str)> = None;
        for i in 0..lines.len() {
            if lines[i].starts_with("#EXT-X-STREAM-INF") {
                let bw = parse_attr(lines[i], "BANDWIDTH").unwrap_or(0);
                if let Some(next) = lines.get(i + 1) {
                    if !next.starts_with('#') && !next.trim().is_empty() {
                        if best.map_or(true, |(b, _)| bw > b) {
                            best = Some((bw, next.trim()));
                        }
                    }
                }
            }
        }
        let variant = best
            .map(|(_, p)| base.join(p))
            .ok_or_else(|| anyhow!("master 列表中没有有效变体"))??;
        return Box::pin(resolve_playlist(client, variant.as_str())).await;
    }

    // media playlist
    let segments: Vec<String> = text
        .lines()
        .map(str::trim)
        .filter(|line| !line.is_empty() && !line.starts_with('#'))
        .filter_map(|line| base.join(line).ok().map(|u| u.to_string()))
        .collect();
    Ok(segments)
}

fn parse_attr(line: &str, key: &str) -> Option<u64> {
    line.split(',')
        .find_map(|part| {
            let (k, v) = part.split_once('=')?;
            // key 可能带前缀（如 "#EXT-X-STREAM-INF:BANDWIDTH"），取冒号后最后一段
            let attr_name = k.rsplit(':').next().unwrap_or(k).trim();
            if attr_name == key {
                v.trim().parse().ok()
            } else {
                None
            }
        })
}

/// 按文件名顺序合并 TS 分片
async fn merge_segments(dir: &Path, output: &Path) -> Result<()> {
    let mut entries: Vec<PathBuf> = Vec::new();
    let mut rd = tokio::fs::read_dir(dir).await?;
    while let Some(entry) = rd.next_entry().await? {
        let p = entry.path();
        if p.extension().and_then(|s| s.to_str()) == Some("ts") {
            entries.push(p);
        }
    }
    entries.sort();
    if entries.is_empty() {
        return Err(anyhow!("没有分片可合并"));
    }
    let mut out = tokio::fs::File::create(output).await?;
    for p in &entries {
        let mut f = tokio::fs::File::open(p).await?;
        tokio::io::copy(&mut f, &mut out).await?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 解析带宽属性() {
        let line = "#EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS=\"avc1\"";
        assert_eq!(parse_attr(line, "BANDWIDTH"), Some(2_500_000));
        assert_eq!(parse_attr(line, "RESOLUTION"), None);
    }
}
