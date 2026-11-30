//! 核心数据模型 —— 整个应用的数据契约
//!
//! 所有外部源站返回的脏数据，必须在 parser 层被转换成这里的类型。
//! 上层 UI 只认识这些类型，永远不接触原始 JSON。

use serde::{Deserialize, Serialize};

/// 视频源配置（对应 CMS V10 接口）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct ApiSite {
    pub key: String,
    pub name: String,
    /// API 根地址，如 https://example.com/api.php/provide/vod
    pub api: String,
    /// 详情页地址（可选）
    pub detail: Option<String>,
    pub enabled: bool,
    /// 优先级，越大越靠前。默认 0
    pub priority: i32,
}

impl ApiSite {
    pub fn new(key: impl Into<String>, name: impl Into<String>, api: impl Into<String>) -> Self {
        Self {
            key: key.into(),
            name: name.into(),
            api: api.into(),
            detail: None,
            enabled: true,
            priority: 0,
        }
    }
}

/// 影视分类（来自 CMS V10 的 `?ac=list` 接口）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct Category {
    /// 源站的 type_id —— 请求分类列表时必须传它，传中文名源站不认
    pub id: String,
    pub name: String,
}

/// 豆瓣榜单条目（只用于首页推荐展示，点开后会回到 CMS 源搜索）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct DoubanItem {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    /// 评分，如 "8.6"
    pub rate: Option<String>,
    pub year: Option<String>,
    /// 副标题，如「2026 / 中国大陆 / 剧情 古装」
    pub subtitle: Option<String>,
}

/// 豆瓣分页结果（分类页无限滚动用）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct DoubanPage {
    pub items: Vec<DoubanItem>,
    /// 该榜单总条数（豆瓣给的上限）
    pub total: u32,
    pub has_more: bool,
}

/// 单个源的连通性探测结果（「源自检」用）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct SourceProbe {
    pub key: String,
    pub name: String,
    pub ok: bool,
    pub elapsed_ms: u64,
    pub item_count: u32,
    /// 失败原因原文，成功时为空
    pub error: String,
}

/// 一组豆瓣榜单
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct DoubanRow {
    /// 榜单标识，如 movie_hot_gaia
    pub key: String,
    /// 展示名，如「热门电影」
    pub title: String,
    pub items: Vec<DoubanItem>,
}

/// 片头广告探测结果（解析 m3u8 得到，供播放器决定跳过多少）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct AdProbe {
    /// 建议跳到的位置（毫秒）；0 表示未识别到片头广告
    pub intro_ms: u64,
    /// 识别出的广告时长（毫秒）
    pub ad_ms: u64,
    /// 识别方式：cue / discontinuity / short-segments / none / error / skip
    pub method: String,
    /// 播放列表切片数
    pub segments: u32,
    /// 播放列表总时长（毫秒）
    pub total_ms: u64,
    /// 给用户看的中文说明
    pub note: String,
}

/// 本地缓存用量
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct CacheStat {
    pub entries: u32,
    pub bytes: u64,
    pub ttl_minutes: u32,
}

/// 搜索结果条目（聚合去重后的统一形态）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct MediaItem {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    pub year: Option<String>,
    /// 如「更新至第12集」「HD国语」等源站备注
    pub remarks: Option<String>,
    pub category: Option<String>,
    pub description: Option<String>,
    pub source_key: String,
    pub source_name: String,
    /// 同一部作品在其他源上的 key，去重时合并
    pub also_on: Vec<String>,
}

/// 单集
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct Episode {
    pub label: String,
    pub url: String,
}

/// 播放线路（一个源可能有多条线路）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct PlayLine {
    pub name: String,
    pub episodes: Vec<Episode>,
}

/// 作品详情
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct MediaDetail {
    pub id: String,
    pub title: String,
    pub poster: Option<String>,
    pub year: Option<String>,
    pub description: Option<String>,
    pub category: Option<String>,
    pub play_lines: Vec<PlayLine>,
    pub source_key: String,
}

/// 单个源在本次搜索中的结果
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct SourceOutcome {
    pub source_key: String,
    pub source_name: String,
    pub success: bool,
    pub item_count: u32,
    pub error: Option<String>,
    pub elapsed_ms: u64,
}

/// 聚合搜索结果（Core 交给 UI 的唯一形态）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct SearchOutcome {
    pub items: Vec<MediaItem>,
    pub sources: Vec<SourceOutcome>,
    pub elapsed_ms: u64,
}

/// HTTP 头（FFI 友好，不用 HashMap）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct HeaderPair {
    pub name: String,
    pub value: String,
}

/// 播放描述 —— Core 输出给播放器的最终形态
///
/// 播放器只拿这个结构去播，不参与任何解析。播放失败时 Core 负责决策换源。
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct PlaybackInfo {
    pub url: String,
    pub headers: Vec<HeaderPair>,
    pub title: String,
    pub episode_label: String,
    pub source_name: String,
    /// 备用地址，主地址失败时依次尝试
    pub backups: Vec<String>,
}

/// 源健康状态快照
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct SourceHealthInfo {
    pub key: String,
    pub name: String,
    /// 0-100，低于阈值会降权，连续失败会熔断
    pub score: f64,
    pub success: u32,
    pub failures: u32,
    pub circuit_open: bool,
}

/// 播放记录
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct PlayRecord {
    pub media_id: String,
    pub source_key: String,
    pub title: String,
    pub poster: Option<String>,
    pub episode_label: String,
    pub position_ms: u64,
    pub duration_ms: u64,
    /// Unix 时间戳（秒）
    pub updated_at: i64,
}

/// 收藏
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct Favorite {
    pub media_id: String,
    pub source_key: String,
    pub title: String,
    pub poster: Option<String>,
    pub created_at: i64,
}

/// 下载任务状态
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize, uniffi::Enum)]
pub enum DownloadStatus {
    Pending,
    Downloading,
    Paused,
    Completed,
    Failed,
}

impl DownloadStatus {
    pub fn as_str(&self) -> &'static str {
        match self {
            Self::Pending => "pending",
            Self::Downloading => "downloading",
            Self::Paused => "paused",
            Self::Completed => "completed",
            Self::Failed => "failed",
        }
    }

    pub fn from_str(s: &str) -> Self {
        match s {
            "downloading" => Self::Downloading,
            "paused" => Self::Paused,
            "completed" => Self::Completed,
            "failed" => Self::Failed,
            _ => Self::Pending,
        }
    }
}

/// 下载任务快照（UI 展示用）
#[derive(Debug, Clone, Serialize, Deserialize, uniffi::Record)]
pub struct DownloadTaskInfo {
    pub id: String,
    pub title: String,
    pub episode_label: String,
    pub url: String,
    pub status: DownloadStatus,
    /// 0.0 - 100.0
    pub progress: f64,
    pub downloaded_bytes: u64,
    pub total_bytes: u64,
    pub local_path: Option<String>,
    pub error: Option<String>,
}
