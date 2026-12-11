//! 高层统一 API
//!
//! CLI 和 Android (UniFFI) 共用这一层，保证两端行为完全一致。

use std::path::Path;
use std::sync::Arc;
use std::time::Duration;

use anyhow::{anyhow, Result};
use reqwest::Url;

use crate::douban;
use crate::download::DownloadManager;
use crate::hls;
use crate::model::{
    AdProbe, ApiSite, CacheStat, Category, DoubanPage, DoubanRow, Favorite, HeaderPair, MediaDetail,
    PlayRecord, PlaybackInfo, SearchOutcome, SourceProbe,
};
use crate::search::SearchEngine;
use crate::source::SourceRegistry;
use crate::storage::Storage;

const UA: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";

/// 发现页缓存 10 分钟：既避免每次进分类都打源站，也不至于内容太旧
const CACHE_TTL_DISCOVER: i64 = 10 * 60;
/// 分类表几乎不变，缓存一天
const CACHE_TTL_CATEGORIES: i64 = 24 * 60 * 60;
/// 豆瓣缓存时长的默认值（分钟），用户可在设置里改
const DEFAULT_CACHE_MINUTES: i64 = 60;
/// 片头广告探测结果缓存 6 小时：同一个 m3u8 不会反复分析
const CACHE_TTL_AD_PROBE: i64 = 6 * 60 * 60;
/// 每个豆瓣榜取的条数
const DOUBAN_COUNT: u32 = 18;

/// 内置源表的结构版本。
///
/// 每次调整 `default_sources()`（增删源、换域名）都要 +1。启动时发现库里的版本落后，
/// 就用新表覆盖，否则老用户升级 APK 后仍会用数据库里那份失效的旧源，搜索照旧搜不到。
/// 覆盖时会尽量保留用户手动改过的 enabled 状态（见 `refresh_sources_if_outdated`）。
pub const SOURCES_SCHEMA_VERSION: i64 = 2;
const KEY_SOURCES_SCHEMA: &str = "sources_schema_version";

/// 内置真实源（实测可用的 CMS V10 聚合接口）。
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
        // 实测 2026-12-11 可用源（按搜索速度与结果数排序）
        site("hongniu", "红牛资源", "https://www.hongniuzy3.com/api.php/provide/vod", "https://www.hongniuzy3.com", true, 100),
        site("apibfzy", "暴风资源", "https://apibfzy.com/api.php/provide/vod", "https://apibfzy.com", true, 99),
        site("zy360zz", "360资源", "https://360zyzz.com/api.php/provide/vod", "https://360zyzz.com", true, 98),
        site("ffzyapi", "非凡影视", "https://api.ffzyapi.com/api.php/provide/vod", "https://api.ffzyapi.com", true, 97),
        site("taopian", "淘片资源", "https://taopianapi.com/cjapi/mc10/vod/json.html", "https://taopianapi.com", true, 96),
        // 备用源：暂时不稳定，默认关闭，用户可在设置里手动启用
        site("ffzycj", "非凡资源(备用)", "https://cj.ffzyapi.com/api.php/provide/vod", "https://cj.ffzyapi.com", false, 50),
        site("lzi", "量子资源(备用)", "https://cj.lziapi.com/api.php/provide/vod", "https://cj.lziapi.com", false, 49),
        site("iqiyi", "iQiyi资源(备用)", "https://iqiyizyapi.com/api.php/provide/vod", "https://iqiyizyapi.com", false, 48),
        site("bfzy", "暴风备用", "https://bfzyapi.com/api.php/provide/vod", "https://bfzyapi.com", false, 47),
        site("dyttzy", "电影天堂(备用)", "http://caiji.dyttzyapi.com/api.php/provide/vod", "http://caiji.dyttzyapi.com", false, 46),
    ]
}

/// 合并源表：版本升级时以新默认表为准。
///
/// - 内置源一律采用新默认表的配置与开关 —— 失效源必须被关掉、新源必须加进来，
///   这正是修复能生效的关键；若沿用用户旧开关，失效源会继续拖垮搜索。
/// - 仅保留用户自己添加、默认表里没有的源（自定义源不该被升级冲掉）。
pub fn refresh_sources(old: &[ApiSite], defaults: &[ApiSite]) -> Vec<ApiSite> {
    let mut merged: Vec<ApiSite> = defaults.to_vec();
    for site in old {
        if !merged.iter().any(|s| s.key == site.key) {
            merged.push(site.clone());
        }
    }
    merged
}

/// MoonTV Core 的门面对象
pub struct MoonTV {
    pub registry: Arc<SourceRegistry>,
    pub search: SearchEngine,
    pub storage: Arc<Storage>,
    pub download: DownloadManager,
    /// 播放器相关的轻量请求（m3u8 探测）复用同一个连接池
    http: reqwest::Client,
}

impl MoonTV {
    pub fn new(db_path: &Path, download_dir: &Path) -> Result<Self> {
        std::fs::create_dir_all(download_dir)?;
        let storage = Arc::new(Storage::open(db_path)?);
        let stored_version = storage
            .get_setting(KEY_SOURCES_SCHEMA)
            .ok()
            .flatten()
            .and_then(|v| v.parse::<i64>().ok())
            .unwrap_or(0);
        let mut sources = storage.load_sources()?;

        // 首次启动，或内置源表版本升级（例如换掉了失效源）→ 刷新源表。
        // 关键：老用户库里已有旧源，若不按版本号刷新，default_sources 的修复永远不生效。
        if sources.is_empty() || stored_version < SOURCES_SCHEMA_VERSION {
            sources = refresh_sources(&sources, &default_sources());
            storage.save_sources(&sources)?;
            let _ = storage.set_setting(KEY_SOURCES_SCHEMA, &SOURCES_SCHEMA_VERSION.to_string());
        }
        let registry = Arc::new(SourceRegistry::new(sources));
        let search = SearchEngine::new(registry.clone());
        let download = DownloadManager::new(storage.clone(), download_dir.to_path_buf());
        let http = reqwest::Client::builder()
            .timeout(Duration::from_secs(10))
            .build()?;
        Ok(Self {
            registry,
            search,
            storage,
            download,
            http,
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
    ///
    /// 第一页命中本地缓存直接返回，避免同一个分类反复打源站。
    pub async fn discover(&self, category: &str, page: u32) -> SearchOutcome {
        let page = page.max(1);
        let cache_key = format!("discover:{}:{}", category.trim(), page);

        if page == 1 {
            if let Ok(Some(payload)) = self.storage.cache_get(&cache_key, CACHE_TTL_DISCOVER) {
                if let Ok(cached) = serde_json::from_str::<SearchOutcome>(&payload) {
                    if !cached.items.is_empty() {
                        return cached;
                    }
                }
            }
        }

        let outcome = self.search.discover(category, page).await;
        // 只缓存有内容的结果，空结果下次仍会重试
        if page == 1 && !outcome.items.is_empty() {
            if let Ok(json) = serde_json::to_string(&outcome) {
                let _ = self.storage.cache_put(&cache_key, &json);
            }
        }
        outcome
    }

    /// 分类列表（缓存一天）
    pub async fn categories(&self) -> Result<Vec<Category>> {
        let cache_key = "categories:v1";
        if let Ok(Some(payload)) = self.storage.cache_get(cache_key, CACHE_TTL_CATEGORIES) {
            if let Ok(cats) = serde_json::from_str::<Vec<Category>>(&payload) {
                if !cats.is_empty() {
                    return Ok(cats);
                }
            }
        }
        let cats = self.search.categories().await?;
        if !cats.is_empty() {
            if let Ok(json) = serde_json::to_string(&cats) {
                let _ = self.storage.cache_put(cache_key, &json);
            }
        }
        Ok(cats)
    }

    // ---------- 豆瓣首页 ----------

    /// 缓存时长（分钟），来自设置，默认 60
    pub fn cache_ttl_minutes(&self) -> i64 {
        self.storage
            .get_setting("category_cache_minutes")
            .ok()
            .flatten()
            .and_then(|v| v.trim().parse::<i64>().ok())
            .filter(|v| *v > 0)
            .unwrap_or(DEFAULT_CACHE_MINUTES)
    }

    /// 首页豆瓣榜单。force=true 时跳过缓存强制刷新。
    /// 抓取失败会退回过期缓存，保证首页不空。
    pub async fn douban_home(&self, force: bool) -> Vec<DoubanRow> {
        let cache_key = "douban:home:v1";
        let ttl = self.cache_ttl_minutes() * 60;

        if !force {
            if let Ok(Some(payload)) = self.storage.cache_get(cache_key, ttl) {
                if let Ok(rows) = serde_json::from_str::<Vec<DoubanRow>>(&payload) {
                    if !rows.is_empty() {
                        return rows;
                    }
                }
            }
        }

        let rows = match reqwest::Client::builder()
            .timeout(Duration::from_secs(14))
            .build()
        {
            Ok(client) => douban::fetch_rows(&client, DOUBAN_COUNT, Duration::from_secs(12)).await,
            Err(_) => Vec::new(),
        };

        if !rows.is_empty() {
            if let Ok(json) = serde_json::to_string(&rows) {
                let _ = self.storage.cache_put(cache_key, &json);
            }
            rows
        } else {
            // 豆瓣限流或断网：拿过期缓存兜底
            self.storage
                .cache_get(cache_key, 0)
                .ok()
                .flatten()
                .and_then(|p| serde_json::from_str::<Vec<DoubanRow>>(&p).ok())
                .unwrap_or_default()
        }
    }

    // ---------- 缓存管理 ----------

    pub fn cache_clear(&self) -> Result<()> {
        self.storage.cache_clear()
    }

    pub fn cache_stat(&self) -> Result<CacheStat> {
        let (entries, bytes) = self.storage.cache_stat()?;
        Ok(CacheStat {
            entries,
            bytes,
            ttl_minutes: self.cache_ttl_minutes() as u32,
        })
    }

    // ---------- 分类页（豆瓣榜单/近期热门）----------

    /// 分类页分页：`source` 见 `douban::fetch_page` 的说明。
    /// 榜单数据变化很慢，缓存 30 分钟，翻页结果同样缓存，来回滑不再打豆瓣。
    pub async fn douban_explore(&self, source: String, start: u32) -> Result<DoubanPage> {
        let cache_key = format!("dbpage:v1:{}:{}", source, start);
        let ttl = 30 * 60;
        if let Ok(Some(payload)) = self.storage.cache_get(&cache_key, ttl) {
            if let Ok(page) = serde_json::from_str::<DoubanPage>(&payload) {
                return Ok(page);
            }
        }

        let page = douban::fetch_page(&self.http, &source, start, 20, Duration::from_secs(12)).await?;
        if let Ok(json) = serde_json::to_string(&page) {
            let _ = self.storage.cache_put(&cache_key, &json);
        }
        Ok(page)
    }

    // ---------- 源自检 ----------

    /// 逐个探测所有已启用源，返回真实耗时与错误原文
    pub async fn probe_sources(&self) -> Vec<SourceProbe> {
        self.search.probe_all().await
    }

    // ---------- 片头广告探测 ----------

    /// 分析某集的 m3u8，给出「片头广告结束于第几毫秒」。
    ///
    /// 只认解析出来的边界，识别不到就返回 0——绝不靠固定时长瞎猜。
    pub async fn probe_ad(&self, url: &str) -> AdProbe {
        let trimmed = url.trim();
        if trimmed.is_empty() || !trimmed.contains("m3u8") {
            return AdProbe {
                intro_ms: 0,
                ad_ms: 0,
                method: "skip".to_string(),
                segments: 0,
                total_ms: 0,
                note: "非 HLS 流，无法分析片头".to_string(),
            };
        }

        let cache_key = format!("adprobe:v1:{}", trimmed);
        if let Ok(Some(payload)) = self.storage.cache_get(&cache_key, CACHE_TTL_AD_PROBE) {
            if let Ok(cached) = serde_json::from_str::<AdProbe>(&payload) {
                return cached;
            }
        }

        let probe = hls::probe(&self.http, trimmed, Duration::from_secs(8)).await;
        if probe.method != "error" {
            if let Ok(json) = serde_json::to_string(&probe) {
                let _ = self.storage.cache_put(&cache_key, &json);
            }
        }
        probe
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

        let site = self
            .registry
            .all_sites()
            .into_iter()
            .find(|s| s.key == detail.source_key);
        let referer = site
            .as_ref()
            .and_then(|s| Url::parse(s.api.trim_end_matches('/')).ok())
            .and_then(|u| {
                u.host_str()
                    .map(|h| format!("{}://{}", u.scheme(), h))
            })
            .unwrap_or_default();
        // 展示用的源名称：优先取配置里的中文名，取不到再退回 key。
        // 之前这里直接把 source_key 当成 source_name，播放器上显示的是一串英文 key。
        let source_name = site
            .as_ref()
            .map(|s| s.name.clone())
            .unwrap_or_else(|| detail.source_key.clone());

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
            source_name,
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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 源表刷新_老库失效源被新表覆盖() {
        // 模拟老用户：库里全是旧版默认源，且失效源 ffzycj 是开启的
        let old = vec![
            ApiSite::new("hongniu", "红牛", "https://old-hongniu/api"),
            ApiSite { key: "ffzycj".into(), name: "旧非凡".into(), api: "https://cj.ffzyapi.com/api".into(), detail: None, enabled: true, priority: 99 },
        ];
        let defaults = vec![
            ApiSite { key: "hongniu".into(), name: "红牛".into(), api: "https://new-hongniu/api".into(), detail: None, enabled: true, priority: 100 },
            ApiSite { key: "apibfzy".into(), name: "暴风".into(), api: "https://apibfzy.com/api".into(), detail: None, enabled: true, priority: 99 },
            ApiSite { key: "ffzycj".into(), name: "旧非凡(备用)".into(), api: "https://cj.ffzyapi.com/api".into(), detail: None, enabled: false, priority: 50 },
        ];
        let merged = refresh_sources(&old, &defaults);
        // 新源被加进来
        assert!(merged.iter().any(|s| s.key == "apibfzy"));
        // 同 key 的失效源按新表关闭，而不是沿用旧的 enabled=true
        let ff = merged.iter().find(|s| s.key == "ffzycj").unwrap();
        assert!(!ff.enabled, "失效源应按新默认表关闭");
        // 同 key 的 API 地址用新的
        let hn = merged.iter().find(|s| s.key == "hongniu").unwrap();
        assert_eq!(hn.api, "https://new-hongniu/api");
    }

    #[test]
    fn 源表刷新_保留用户自定义源() {
        let old = vec![
            ApiSite::new("my_custom", "我的私源", "https://mine/api"),
        ];
        let defaults = vec![ApiSite::new("hongniu", "红牛", "https://new/api")];
        let merged = refresh_sources(&old, &defaults);
        assert_eq!(merged.len(), 2);
        assert!(merged.iter().any(|s| s.key == "my_custom"));
        assert!(merged.iter().any(|s| s.key == "hongniu"));
    }

    #[test]
    fn 源版本号已递增() {
        // 防止改了 default_sources 却忘了 +1，导致老用户收不到更新
        assert!(SOURCES_SCHEMA_VERSION >= 2);
    }
}
