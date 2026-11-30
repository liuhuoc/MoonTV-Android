//! UniFFI 导出层
//!
//! Kotlin 侧看到的是 MoonTvClient 类，所有方法都走这一个门面。
//! 错误统一转成 MoonTvError，避免 anyhow::Error 跨 FFI 边界。

use std::path::Path;
use std::sync::Arc;

use crate::api::MoonTV as CoreMoonTV;
use crate::download::DownloadListener;
use crate::model::*;

/// FFI 友好的错误类型
#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum MoonTvError {
    #[error("{0}")]
    Failure(String),
}

impl From<anyhow::Error> for MoonTvError {
    fn from(err: anyhow::Error) -> Self {
        Self::Failure(format!("{:#}", err))
    }
}

/// Kotlin 侧使用的主对象
#[derive(uniffi::Object)]
pub struct MoonTvClient {
    inner: Arc<CoreMoonTV>,
}

#[uniffi::export(async_runtime = "tokio")]
impl MoonTvClient {
    #[uniffi::constructor]
    pub fn new(db_path: String, download_dir: String) -> Result<Arc<Self>, MoonTvError> {
        let inner = CoreMoonTV::new(Path::new(&db_path), Path::new(&download_dir))?;
        Ok(Arc::new(Self {
            inner: Arc::new(inner),
        }))
    }

    // ---------- 源 ----------

    pub fn load_sources_from_json(&self, path: String) -> Result<u64, MoonTvError> {
        let n = self.inner.load_sources_from_json(Path::new(&path))?;
        Ok(n as u64)
    }

    pub fn all_sites(&self) -> Vec<ApiSite> {
        self.inner.all_sites()
    }

    pub fn health_snapshot(&self) -> Vec<SourceHealthInfo> {
        self.inner.registry.health_snapshot()
    }

    pub fn set_site_enabled(&self, key: String, enabled: bool) {
        self.inner.registry.set_enabled(&key, enabled);
        // 同步持久化
        let mut sites = self.inner.all_sites();
        if let Some(s) = sites.iter_mut().find(|s| s.key == key) {
            s.enabled = enabled;
            let _ = self.inner.storage.save_sources(&sites);
        }
    }

    // ---------- 搜索 ----------

    pub async fn search(&self, keyword: String) -> SearchOutcome {
        self.inner.search(&keyword).await
    }

    /// 发现页：按分类分页拉取并聚合；category 传空字符串表示全部最新
    pub async fn discover(&self, category: String, page: u64) -> SearchOutcome {
        self.inner.discover(&category, page as u32).await
    }

    /// 分类列表
    pub async fn categories(&self) -> Result<Vec<Category>, MoonTvError> {
        Ok(self.inner.categories().await?)
    }

    // ---------- 豆瓣首页 ----------

    /// 首页豆瓣榜单；force=true 强制刷新（下拉刷新用）
    pub async fn douban_home(&self, force: bool) -> Vec<DoubanRow> {
        self.inner.douban_home(force).await
    }

    // ---------- 缓存 ----------

    pub fn cache_clear(&self) -> Result<(), MoonTvError> {
        Ok(self.inner.cache_clear()?)
    }

    pub fn cache_stat(&self) -> Result<CacheStat, MoonTvError> {
        Ok(self.inner.cache_stat()?)
    }

    /// 分类页分页（豆瓣榜单 / 近期热门）
    pub async fn douban_explore(&self, source: String, start: u32) -> Result<DoubanPage, MoonTvError> {
        self.inner
            .douban_explore(source, start)
            .await
            .map_err(MoonTvError::from)
    }

    /// 逐个探测源站，返回耗时与错误
    pub async fn probe_sources(&self) -> Vec<SourceProbe> {
        self.inner.probe_sources().await
    }

    /// 分析 m3u8 片头广告，返回建议跳过的时间点
    pub async fn probe_ad(&self, url: String) -> AdProbe {
        self.inner.probe_ad(&url).await
    }

    pub async fn get_detail(&self, site_key: String, id: String) -> Result<MediaDetail, MoonTvError> {
        Ok(self.inner.get_detail(&site_key, &id).await?)
    }

    pub fn resolve_playback(
        &self,
        detail: &MediaDetail,
        line_index: u64,
        episode_index: u64,
    ) -> Result<PlaybackInfo, MoonTvError> {
        Ok(self.inner.resolve_playback(
            detail,
            line_index as usize,
            episode_index as usize,
        )?)
    }

    // ---------- 播放记录 ----------

    pub fn save_play_record(&self, record: &PlayRecord) -> Result<(), MoonTvError> {
        Ok(self.inner.save_play_record(record)?)
    }

    pub fn get_play_record(&self, media_id: String, source_key: String) -> Result<Option<PlayRecord>, MoonTvError> {
        Ok(self.inner.get_play_record(&media_id, &source_key)?)
    }

    pub fn list_play_records(&self, limit: u64) -> Result<Vec<PlayRecord>, MoonTvError> {
        Ok(self.inner.list_play_records(limit as u32)?)
    }

    pub fn delete_play_record(&self, media_id: String, source_key: String) -> Result<(), MoonTvError> {
        Ok(self.inner.delete_play_record(&media_id, &source_key)?)
    }

    // ---------- 收藏 ----------

    pub fn add_favorite(&self, favorite: &Favorite) -> Result<(), MoonTvError> {
        Ok(self.inner.add_favorite(favorite)?)
    }

    pub fn remove_favorite(&self, media_id: String, source_key: String) -> Result<(), MoonTvError> {
        Ok(self.inner.remove_favorite(&media_id, &source_key)?)
    }

    pub fn is_favorite(&self, media_id: String, source_key: String) -> Result<bool, MoonTvError> {
        Ok(self.inner.is_favorite(&media_id, &source_key)?)
    }

    pub fn list_favorites(&self) -> Result<Vec<Favorite>, MoonTvError> {
        Ok(self.inner.list_favorites()?)
    }

    // ---------- 设置 ----------

    pub fn set_setting(&self, key: String, value: String) -> Result<(), MoonTvError> {
        Ok(self.inner.set_setting(&key, &value)?)
    }

    pub fn get_setting(&self, key: String) -> Result<Option<String>, MoonTvError> {
        Ok(self.inner.get_setting(&key)?)
    }

    // ---------- 下载 ----------

    pub async fn set_download_listener(&self, listener: Box<dyn DownloadListener>) {
        self.inner.download.set_listener(listener).await;
    }

    pub fn create_download_task(&self, title: String, episode_label: String, url: String) -> Result<String, MoonTvError> {
        Ok(self.inner.download.create_task(&title, &episode_label, &url)?)
    }

    pub async fn start_download(&self, id: String) -> Result<String, MoonTvError> {
        let path = self.inner.download.start_task(&id).await?;
        Ok(path.to_string_lossy().to_string())
    }

    pub async fn cancel_download(&self, id: String) {
        self.inner.download.cancel_task(&id).await;
    }

    pub fn list_download_tasks(&self) -> Result<Vec<DownloadTaskInfo>, MoonTvError> {
        Ok(self.inner.download.list_tasks()?)
    }

    pub fn delete_download_task(&self, id: String) -> Result<(), MoonTvError> {
        Ok(self.inner.download.delete_task(&id)?)
    }
}

// 让编译器检查这一层需要的 trait 约束都满足
fn _assert_send_sync<T: Send + Sync>() {}
fn _assert_client() {
    _assert_send_sync::<MoonTvClient>();
}
