//! 高层统一 API
//!
//! CLI 和 Android (UniFFI) 共用这一层，保证两端行为完全一致。

use std::path::Path;
use std::sync::Arc;

use anyhow::{anyhow, Result};
use reqwest::Url;

use crate::download::DownloadManager;
use crate::model::{
    ApiSite, Favorite, HeaderPair, MediaDetail, PlayRecord, PlaybackInfo, SearchOutcome,
};
use crate::search::SearchEngine;
use crate::source::SourceRegistry;
use crate::storage::Storage;

const UA: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";

/// 内置真实源（来自原 MoonTV 项目的 config.json）。
/// 首次启动时自动写入数据库，保证 App 装好即可搜索，无需用户手动导入配置。
pub fn default_sources() -> Vec<ApiSite> {
    fn site(key: &str, name: &str, api: &str, detail: &str, enabled: bool, priority: i32) -> ApiSite {
        ApiSite {
            key: key.into(),
            name: name.into(),
            api: api.into(),
            detail: Some(detail.into()),
            enabled,
            priority,
        }
    }

    vec![
        site("hongniu", "红牛资源", "https://www.hongniuzy3.com/api.php/provide/vod", "https://www.hongniuzy3.com", true, 100),
        site("ffzycj", "非凡资源", "https://cj.ffzyapi.com/api.php/provide/vod", "https://cj.ffzyapi.com", true, 99),
        site("zy360zz", "360资源", "https://360zyzz.com/api.php/provide/vod", "https://360zyzz.com", true, 98),
        site("dyttzy", "电影天堂", "http://caiji.dyttzyapi.com/api.php/provide/vod", "http://caiji.dyttzyapi.com", true, 97),
        site("bfzy", "暴风资源", "https://bfzyapi.com/api.php/provide/vod", "https://bfzyapi.com", true, 96),
        site("ffzy", "非凡影视", "http://ffzy5.tv/api.php/provide/vod", "http://ffzy5.tv", true, 95),
        site("taopian", "淘片资源", "https://taopianapi.com/cjapi/mc10/vod/json.html", "https://taopianapi.com", true, 94),
        site("iqiyi", "iQiyi资源", "https://iqiyizyapi.com/api.php/provide/vod", "https://iqiyizyapi.com", true, 93),
        // 以下为备用源，默认关闭，用户可在设置里启用
        site("lzi", "量子资源(备用)", "https://cj.lziapi.com/api.php/provide/vod", "https://cj.lziapi.com", false, 50),
        site("ffzyapi", "非凡备用", "https://api.ffzyapi.com/api.php/provide/vod", "https://api.ffzyapi.com", false, 49),
    ]
}

/// MoonTV Core 的门面对象
pub struct MoonTV {
    pub registry: Arc<SourceRegistry>,
    pub search: SearchEngine,
    pub storage: Arc<Storage>,
    pub download: DownloadManager,
}

impl MoonTV {
    pub fn new(db_path: &Path, download_dir: &Path) -> Result<Self> {
        std::fs::create_dir_all(download_dir)?;
        let storage = Arc::new(Storage::open(db_path)?);
        let mut sources = storage.load_sources()?;
        if sources.is_empty() {
            // 首次启动：写入内置真实源，App 开箱可用
            sources = default_sources();
            storage.save_sources(&sources)?;
        }
        let registry = Arc::new(SourceRegistry::new(sources));
        let search = SearchEngine::new(registry.clone());
        let download = DownloadManager::new(storage.clone(), download_dir.to_path_buf());
        Ok(Self {
            registry,
            search,
            storage,
            download,
        })
    }

    // ---------- 源管理 ----------

    /// 从 JSON 配置加载源（格式见 config.example.json）
    pub fn load_sources_from_json(&self, path: &Path) -> Result<usize> {
        let json = std::fs::read_to_string(path)?;
        let sites: Vec<ApiSite> = serde_json::from_str(&json)?;
        self.apply_sources(sites.clone())?;
        Ok(sites.len())
    }

    /// 直接传入源配置
    pub fn apply_sources(&self, sites: Vec<ApiSite>) -> Result<()> {
        self.storage.save_sources(&sites)?;
        self.registry.replace_all(sites);
        Ok(())
    }

    pub fn all_sites(&self) -> Vec<ApiSite> {
        self.registry.all_sites()
    }

    // ---------- 搜索与详情 ----------

    pub async fn search(&self, keyword: &str) -> SearchOutcome {
        self.search.search(keyword).await
    }

    /// 发现页：按分类分页拉取并聚合（category 为空表示全部最新）
    pub async fn discover(&self, category: &str, page: u32) -> SearchOutcome {
        self.search.discover(category, page).await
    }

    /// 分类列表
    pub async fn categories(&self) -> Result<Vec<crate::model::Category>> {
        self.search.categories().await
    }

    pub async fn get_detail(&self, site_key: &str, id: &str) -> Result<MediaDetail> {
        let site = self
            .registry
            .all_sites()
            .into_iter()
            .find(|s| s.key == site_key)
            .ok_or_else(|| anyhow!("源不存在: {}", site_key))?;
        self.search.get_detail(&site, id).await
    }

    /// 把详情中的某一集解析成播放器可直接使用的描述
    pub fn resolve_playback(
        &self,
        detail: &MediaDetail,
        line_index: usize,
        episode_index: usize,
    ) -> Result<PlaybackInfo> {
        let line = detail
            .play_lines
            .get(line_index)
            .ok_or_else(|| anyhow!("线路下标越界: {}", line_index))?;
        let episode = line
            .episodes
            .get(episode_index)
            .ok_or_else(|| anyhow!("剧集下标越界: {}", episode_index))?;

        let referer = self
            .registry
            .all_sites()
            .into_iter()
            .find(|s| s.key == detail.source_key)
            .and_then(|s| Url::parse(s.api.trim_end_matches('/')).ok())
            .and_then(|u| {
                u.host_str()
                    .map(|h| format!("{}://{}", u.scheme(), h))
            })
            .unwrap_or_default();

        let mut headers = vec![
            HeaderPair {
                name: "User-Agent".to_string(),
                value: UA.to_string(),
            },
        ];
        if !referer.is_empty() {
            headers.push(HeaderPair {
                name: "Referer".to_string(),
                value: format!("{}/", referer),
            });
        }

        // 备用线路：同一集在其他线路的播放地址
        let backups = detail
            .play_lines
            .iter()
            .enumerate()
            .filter(|(i, _)| *i != line_index)
            .filter_map(|(_, l)| l.episodes.get(episode_index).map(|e| e.url.clone()))
            .collect();

        Ok(PlaybackInfo {
            url: episode.url.clone(),
            headers,
            title: detail.title.clone(),
            episode_label: episode.label.clone(),
            source_name: detail.source_key.clone(),
            backups,
        })
    }

    // ---------- 播放记录 ----------

    pub fn save_play_record(&self, record: &PlayRecord) -> Result<()> {
        self.storage.save_play_record(record)
    }

    pub fn get_play_record(&self, media_id: &str, source_key: &str) -> Result<Option<PlayRecord>> {
        self.storage.get_play_record(media_id, source_key)
    }

    pub fn list_play_records(&self, limit: u32) -> Result<Vec<PlayRecord>> {
        self.storage.list_play_records(limit)
    }

    pub fn delete_play_record(&self, media_id: &str, source_key: &str) -> Result<()> {
        self.storage.delete_play_record(media_id, source_key)
    }

    // ---------- 收藏 ----------

    pub fn add_favorite(&self, favorite: &Favorite) -> Result<()> {
        self.storage.add_favorite(favorite)
    }

    pub fn remove_favorite(&self, media_id: &str, source_key: &str) -> Result<()> {
        self.storage.remove_favorite(media_id, source_key)
    }

    pub fn is_favorite(&self, media_id: &str, source_key: &str) -> Result<bool> {
        self.storage.is_favorite(media_id, source_key)
    }

    pub fn list_favorites(&self) -> Result<Vec<Favorite>> {
        self.storage.list_favorites()
    }

    // ---------- 设置 ----------

    pub fn set_setting(&self, key: &str, value: &str) -> Result<()> {
        self.storage.set_setting(key, value)
    }

    pub fn get_setting(&self, key: &str) -> Result<Option<String>> {
        self.storage.get_setting(key)
    }
}
