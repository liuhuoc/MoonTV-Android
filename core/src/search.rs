//! 搜索聚合引擎
//!
//! 并发 fan-out 到所有健康源，聚合结果后按「标题 + 年份」去重。
//! 每个源的成败都会回写健康度，实现自动降权和熔断。

use std::collections::HashMap;
use std::sync::Arc;
use std::time::{Duration, Instant};

use anyhow::{anyhow, Result};
use reqwest::{Client, Url};
use tokio::sync::RwLock;

use crate::model::{
    ApiSite, Category, MediaDetail, MediaItem, SearchOutcome, SourceOutcome, SourceProbe,
};
use crate::parser::{parse_categories_response, parse_detail_response, parse_search_response};
use crate::source::SourceRegistry;

const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";
const DEFAULT_TIMEOUT: Duration = Duration::from_secs(12);
/// 一次搜索的总预算：超过就先把已有结果返回，慢源不阻塞界面
const SEARCH_BUDGET: Duration = Duration::from_secs(6);
/// 每源分类表在内存里缓存 30 分钟：分类几乎不变，没必要每次进分类页都重拉
const CATEGORY_CACHE_TTL: Duration = Duration::from_secs(30 * 60);

pub struct SearchEngine {
    registry: Arc<SourceRegistry>,
    http: Client,
    timeout: Duration,
    /// source_key -> 该源的分类表
    category_cache: RwLock<Option<(Instant, HashMap<String, Vec<Category>>)>>,
}

impl SearchEngine {
    pub fn new(registry: Arc<SourceRegistry>) -> Self {
        Self {
            registry,
            http: Client::builder()
                .timeout(DEFAULT_TIMEOUT)
                .build()
                .expect("HTTP client 初始化失败"),
            timeout: DEFAULT_TIMEOUT,
            category_cache: RwLock::new(None),
        }
    }

    pub fn with_timeout(mut self, timeout: Duration) -> Self {
        self.timeout = timeout;
        self
    }

    /// 并发搜索所有健康源
    pub async fn search(&self, keyword: &str) -> SearchOutcome {
        let started = Instant::now();
        let keyword = keyword.trim();
        if keyword.is_empty() {
            return SearchOutcome {
                items: Vec::new(),
                sources: Vec::new(),
                elapsed_ms: 0,
            };
        }

        let sites = self.registry.ranked_sites();
        let total = sites.len();
        // 本次实际参与 fan-out 的源 key，用于超时后精确识别慢源
        let participating: Vec<String> = sites.iter().map(|s| s.key.clone()).collect();
        // 谁先回来先用谁：慢源不再拖住整次搜索
        let (tx, mut rx) = tokio::sync::mpsc::channel::<
            (ApiSite, Result<Vec<MediaItem>>, u64),
        >(total.max(1));

        for site in sites {
            let http = self.http.clone();
            let tx = tx.clone();
            let kw = keyword.to_string();
            let timeout = self.timeout;
            tokio::spawn(async move {
                let started = Instant::now();
                let result = fetch_search(&http, &site, &kw, timeout).await;
                let _ = tx.send((site, result, started.elapsed().as_millis() as u64)).await;
            });
        }
        drop(tx);

        let deadline = tokio::time::Instant::now() + SEARCH_BUDGET;
        let mut all_items = Vec::new();
        let mut outcomes = Vec::with_capacity(total);
        // 记录预算内已返回的源；超时未返回的视为慢源，做软降权，
        // 否则它们每次都占满 fan-out 名额、却永远不会被排到后面。
        let mut returned: std::collections::HashSet<String> = std::collections::HashSet::new();

        for _ in 0..total {
            let next = match tokio::time::timeout_at(deadline, rx.recv()).await {
                Ok(Some(msg)) => msg,
                // 通道关闭或整体预算用完：剩下的按「慢源」处理，先把手上的结果给用户
                _ => break,
            };
            let (site, result, ms) = next;
            returned.insert(site.key.clone());
            match result {
                Ok(items) => {
                    self.registry.record_success(&site.key);
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: true,
                        item_count: items.len() as u32,
                        error: None,
                        elapsed_ms: ms,
                    });
                    all_items.extend(items);
                }
                Err(err) => {
                    let msg = format!("{:#}", err);
                    if is_soft_error(&msg) {
                        self.registry.record_soft_failure(&site.key);
                    } else {
                        self.registry.record_failure(&site.key);
                    }
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: false,
                        item_count: 0,
                        error: Some(msg),
                        elapsed_ms: ms,
                    });
                }
            }
        }

        // 预算内没返回的慢源：记一次软失败让它们逐步降权，
        // 否则每次搜索都会重新 fan-out 到同一批慢源，6 秒预算被反复浪费。
        // 只针对本次实际参与的源，避免误伤熔断/禁用中的源。
        // 软失败只降分不熔断，网络恢复后仍有机会靠前（见 source.rs）。
        if returned.len() < total {
            for key in &participating {
                if !returned.contains(key) {
                    self.registry.record_soft_failure(key);
                }
            }
        }

        SearchOutcome {
            items: deduplicate(all_items),
            sources: outcomes,
            elapsed_ms: started.elapsed().as_millis() as u64,
        }
    }

    /// 发现页：从健康源拉取「按分类 + 分页」的列表并聚合去重。
    ///
    /// category 是**分类名**（如「电影」）。CMS V10 的 `t` 参数要的是各源自己的
    /// type_id，直接把中文名传给源站等于没过滤——这正是之前每个分类都返回同一批
    /// 推荐的原因。这里先把每源的分类表拉出来（内存缓存 30 分钟），把名称映射成
    /// 各自源的 type_id 再请求。
    pub async fn discover(&self, category: &str, page: u32) -> SearchOutcome {
        let name = category.trim().to_string();
        let sites = self.registry.ranked_sites();

        let mut targets: Vec<(ApiSite, Option<String>)> = Vec::with_capacity(sites.len());
        if name.is_empty() {
            targets = sites.into_iter().map(|s| (s, None)).collect();
        } else {
            let index = self.category_index().await;
            for site in sites {
                if let Some(cats) = index.get(&site.key) {
                    if let Some(cat) = cats.iter().find(|c| category_matches(&name, &c.name)) {
                        targets.push((site, Some(cat.id.clone())));
                    }
                }
            }
            // 拿不到任何源的分类表时退化为直传，至少不至于空列表
            if targets.is_empty() {
                targets = self
                    .registry
                    .ranked_sites()
                    .into_iter()
                    .map(|s| (s, Some(name.clone())))
                    .collect();
            }
        }

        self.run_discover(targets, page).await
    }

    /// 并发拉取每源分类表，内存缓存 30 分钟
    pub async fn category_index(&self) -> HashMap<String, Vec<Category>> {
        {
            let guard = self.category_cache.read().await;
            if let Some((ts, map)) = guard.as_ref() {
                if ts.elapsed() < CATEGORY_CACHE_TTL {
                    return map.clone();
                }
            }
        }

        let mut handles = Vec::new();
        for site in self.registry.ranked_sites() {
            let http = self.http.clone();
            let timeout = self.timeout;
            handles.push(tokio::spawn(async move {
                let r = fetch_categories(&http, &site, timeout).await;
                (site.key, r)
            }));
        }

        let mut map: HashMap<String, Vec<Category>> = HashMap::new();
        for handle in handles {
            if let Ok((key, Ok(cats))) = handle.await {
                if !cats.is_empty() {
                    map.insert(key, cats);
                }
            }
        }

        let mut guard = self.category_cache.write().await;
        *guard = Some((Instant::now(), map.clone()));
        map
    }

    /// 对指定 (源, type_id) 组合分页拉取并聚合
    async fn run_discover(
        &self,
        targets: Vec<(ApiSite, Option<String>)>,
        page: u32,
    ) -> SearchOutcome {
        let started = Instant::now();
        let page = page.max(1);

        let mut handles = Vec::with_capacity(targets.len());
        for (site, type_id) in targets {
            let http = self.http.clone();
            let site_for_task = site.clone();
            let timeout = self.timeout;
            handles.push(tokio::spawn(async move {
                let started = Instant::now();
                let result = fetch_discover(&http, &site_for_task, type_id.as_deref(), page, timeout).await;
                (site_for_task, result, started.elapsed().as_millis() as u64)
            }));
        }

        let mut all_items = Vec::new();
        let mut outcomes = Vec::with_capacity(handles.len());
        for handle in handles {
            match handle.await {
                Ok((site, Ok(items), ms)) => {
                    self.registry.record_success(&site.key);
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: true,
                        item_count: items.len() as u32,
                        error: None,
                        elapsed_ms: ms,
                    });
                    all_items.extend(items);
                }
                Ok((site, Err(err), ms)) => {
                    let msg = format!("{:#}", err);
                    if is_soft_error(&msg) {
                        self.registry.record_soft_failure(&site.key);
                    } else {
                        self.registry.record_failure(&site.key);
                    }
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: false,
                        item_count: 0,
                        error: Some(msg),
                        elapsed_ms: ms,
                    });
                }
                Err(err) => {
                    outcomes.push(SourceOutcome {
                        source_key: String::new(),
                        source_name: "未知源".to_string(),
                        success: false,
                        item_count: 0,
                        error: Some(format!("任务异常: {}", err)),
                        elapsed_ms: 0,
                    });
                }
            }
        }

        SearchOutcome {
            items: deduplicate(all_items),
            sources: outcomes,
            elapsed_ms: started.elapsed().as_millis() as u64,
        }
    }

    /// 源自检：不理会熔断状态，逐个（并发）打一次真实搜索请求。
    /// 给设置页的「源自检」用——把每个源的真实耗时和错误原文摆出来。
    pub async fn probe_all(&self) -> Vec<SourceProbe> {
        let sites = self.registry.all_sites().into_iter().filter(|s| s.enabled).collect::<Vec<_>>();
        let mut handles = Vec::with_capacity(sites.len());
        for site in sites {
            let http = self.http.clone();
            let site_for_task = site.clone();
            handles.push(tokio::spawn(async move {
                let started = Instant::now();
                let result = fetch_search(&http, &site_for_task, "爱", Duration::from_secs(10)).await;
                let ms = started.elapsed().as_millis() as u64;
                match result {
                    Ok(items) => SourceProbe {
                        key: site_for_task.key.clone(),
                        name: site_for_task.name.clone(),
                        ok: true,
                        elapsed_ms: ms,
                        item_count: items.len() as u32,
                        error: String::new(),
                    },
                    Err(err) => SourceProbe {
                        key: site_for_task.key.clone(),
                        name: site_for_task.name.clone(),
                        ok: false,
                        elapsed_ms: ms,
                        item_count: 0,
                        error: format!("{:#}", err),
                    },
                }
            }));
        }

        let mut out = Vec::with_capacity(handles.len());
        for handle in handles {
            if let Ok(probe) = handle.await {
                out.push(probe);
            }
        }
        out.sort_by(|a, b| b.ok.cmp(&a.ok).then(a.elapsed_ms.cmp(&b.elapsed_ms)));
        out
    }

    /// 分类列表：从健康源中依次尝试，取第一个成功返回非空的分类集合。
    pub async fn categories(&self) -> Result<Vec<Category>> {
        let sites = self.registry.ranked_sites();
        let mut last_err = None;
        for site in sites {
            match fetch_categories(&self.http, &site, self.timeout).await {
                Ok(cats) if !cats.is_empty() => {
                    self.registry.record_success(&site.key);
                    return Ok(cats);
                }
                Ok(_) => {
                    self.registry.record_failure(&site.key);
                    last_err = Some(anyhow!("源 {} 返回空分类", site.name));
                }
                Err(err) => {
                    self.registry.record_failure(&site.key);
                    last_err = Some(err);
                }
            }
        }
        Err(last_err.unwrap_or_else(|| anyhow!("没有可用的视频源")))
    }

    /// 获取单个作品详情
    pub async fn get_detail(&self, site: &ApiSite, id: &str) -> Result<MediaDetail> {
        let mut url = Url::parse(site.api.trim_end_matches('/'))
            .map_err(|e| anyhow!("源地址非法: {}", e))?;
        url.query_pairs_mut()
            .append_pair("ac", "videolist")
            .append_pair("ids", id);

        let resp = self
            .http
            .get(url)
            .header("User-Agent", USER_AGENT)
            .timeout(self.timeout)
            .send()
            .await
            .map_err(|e| anyhow!("请求失败: {}", e))?;

        if !resp.status().is_success() {
            return Err(anyhow!("HTTP {}", resp.status()));
        }
        let json = resp.text().await?;
        parse_detail_response(&json, site)
    }
}

async fn fetch_search(
    http: &Client,
    site: &ApiSite,
    keyword: &str,
    timeout: Duration,
) -> Result<Vec<MediaItem>> {
    let mut url = Url::parse(site.api.trim_end_matches('/'))
        .map_err(|e| anyhow!("源地址非法: {}", e))?;
    url.query_pairs_mut()
        .append_pair("ac", "videolist")
        .append_pair("wd", keyword);

    let resp = http
        .get(url)
        .header("User-Agent", USER_AGENT)
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求失败: {}", e))?;

    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let json = resp.text().await?;
    parse_search_response(&json, site)
}

async fn fetch_discover(
    http: &Client,
    site: &ApiSite,
    type_id: Option<&str>,
    page: u32,
    timeout: Duration,
) -> Result<Vec<MediaItem>> {
    let mut url = Url::parse(site.api.trim_end_matches('/'))
        .map_err(|e| anyhow!("源地址非法: {}", e))?;
    {
        let mut pairs = url.query_pairs_mut();
        pairs.append_pair("ac", "videolist");
        pairs.append_pair("pg", &page.to_string());
        if let Some(id) = type_id.map(str::trim).filter(|s| !s.is_empty()) {
            pairs.append_pair("t", id);
        }
    }

    let resp = http
        .get(url)
        .header("User-Agent", USER_AGENT)
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求失败: {}", e))?;

    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let json = resp.text().await?;
    parse_search_response(&json, site)
}

async fn fetch_categories(
    http: &Client,
    site: &ApiSite,
    timeout: Duration,
) -> Result<Vec<Category>> {
    let mut url = Url::parse(site.api.trim_end_matches('/'))
        .map_err(|e| anyhow!("源地址非法: {}", e))?;
    url.query_pairs_mut().append_pair("ac", "list");

    let resp = http
        .get(url)
        .header("User-Agent", USER_AGENT)
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求失败: {}", e))?;

    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let json = resp.text().await?;
    parse_categories_response(&json)
}

/// 网络类错误（超时、连不上）不算源坏了，只降权不熔断
fn is_soft_error(msg: &str) -> bool {
    msg.contains("请求失败")
        || msg.contains("timed out")
        || msg.contains("超时")
        || msg.contains("connection")
}

/// 标题归一化：去空白和标点，保留字母数字与汉字，转小写
///
/// 源站标题常把年份塞在末尾（「流浪地球2 2023」「庆余年 (2019)」），若不剥离，
/// 归一化后变成「流浪球球22023」，与「流浪球球2」对不上，同一部片会被重复展示。
/// 这里先剥掉尾部「分隔符 + 4 位年份」，再做归一化。
fn normalize_title(title: &str) -> String {
    let cleaned = strip_trailing_year(title);
    cleaned
        .chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(|c| c.to_lowercase())
        .collect()
}

/// 剥离标题尾部的 4 位年份（形如 ` 2023`、`(2023)`、`（2023）`、`·2023`）。
///
/// 只认「1949–2099」这种像年份的数字，且剥离后标题不能为空，
/// 避免把片名本身（如「2046」）误删。
fn strip_trailing_year(title: &str) -> &str {
    let t = title.trim();
    // 先去掉可能包裹年份的右括号
    let s = t.trim_end_matches(|c| matches!(c, ')' | '）' | ']' | '】' | ' '));
    // 找最后一个可作分隔的字符
    if let Some((idx, _)) = s
        .char_indices()
        .rev()
        .find(|(_, c)| c.is_whitespace() || matches!(c, '(' | '（' | '·' | '[' | '【' | '-' | '_' | '|' | '/'))
    {
        let tail = s[idx..].trim().trim_start_matches(|c| matches!(c, '(' | '（' | '[' | '【' | '-' | '_' | '|' | '/' | '·')).trim();
        if tail.len() == 4
            && tail.chars().all(|c| c.is_ascii_digit())
            && (tail.starts_with("19") || tail.starts_with("20"))
        {
            let head = s[..idx].trim();
            if !head.is_empty() {
                return head;
            }
        }
    }
    t
}

/// 分类名匹配：不同源对同一分类的命名略有差异（电影 / 电影片 / 动作片），
/// 用「相等或互相包含」做宽松匹配，避免因为一个字差异整个分类空掉。
fn category_matches(wanted: &str, actual: &str) -> bool {
    let w = wanted.trim();
    let a = actual.trim();
    if w.is_empty() || a.is_empty() {
        return false;
    }
    w == a || w.contains(a) || a.contains(w)
}

/// 按「归一化标题 + 年份」去重
///
/// 同一部剧出现在多个源时合并为一条，其他源记入 also_on。
/// 保留信息最完整的那条（优先保留有海报/简介的）。
pub fn deduplicate(items: Vec<MediaItem>) -> Vec<MediaItem> {
    let mut map: HashMap<(String, String), MediaItem> = HashMap::new();
    let mut order: Vec<(String, String)> = Vec::new();

    for item in items {
        let key = (
            normalize_title(&item.title),
            item.year.clone().unwrap_or_default(),
        );
        match map.get_mut(&key) {
            Some(existing) => {
                // 1) 合并 also_on（记录同一作品出现在哪些源）
                if existing.source_key != item.source_key
                    && !existing.also_on.contains(&item.source_key)
                {
                    existing.also_on.push(item.source_key.clone());
                }
                // 2) 字段级互补：谁的信息更全用谁的（避免 move，全部 clone）
                if existing.poster.is_none() && item.poster.is_some() {
                    existing.poster = item.poster.clone();
                }
                if existing.description.is_none() && item.description.is_some() {
                    existing.description = item.description.clone();
                }
                let incoming_remark_len = item.remarks.as_deref().unwrap_or("").len();
                let current_remark_len = existing.remarks.as_deref().unwrap_or("").len();
                if incoming_remark_len > current_remark_len {
                    existing.remarks = item.remarks.clone();
                }
            }
            None => {
                order.push(key.clone());
                map.insert(key, item);
            }
        }
    }

    let mut result: Vec<MediaItem> = order
        .into_iter()
        .filter_map(|key| map.remove(&key))
        .collect();
    // 多源出现的作品优先（稳定排序，组内保持原有相关性顺序）
    result.sort_by_key(|item| std::cmp::Reverse(item.also_on.len()));
    result
}

#[cfg(test)]
mod tests {
    use super::*;

    fn item(title: &str, year: &str, source: &str) -> MediaItem {
        MediaItem {
            id: source.to_string(),
            title: title.to_string(),
            poster: None,
            year: Some(year.to_string()),
            remarks: None,
            category: None,
            description: None,
            source_key: source.to_string(),
            source_name: source.to_string(),
            also_on: Vec::new(),
        }
    }

    #[test]
    fn 去重_同标题同年份合并() {
        let items = vec![
            item("庆余年 第二季", "2024", "a"),
            item("庆余年第二季", "2024", "b"), // 空格不同
            item("庆余年 第二季", "2023", "c"), // 年份不同，保留
        ];
        let result = deduplicate(items);
        assert_eq!(result.len(), 2);
        let merged = result.iter().find(|i| i.year.as_deref() == Some("2024")).unwrap();
        assert_eq!(merged.also_on.len(), 1);
        assert!(merged.also_on.contains(&"b".to_string()));
    }

    #[test]
    fn 去重_保留信息更完整的条目() {
        let mut rich = item("测试", "2024", "a");
        rich.poster = Some("http://img".to_string());
        let result = deduplicate(vec![item("测试", "2024", "b"), rich]);
        assert_eq!(result.len(), 1);
        assert!(result[0].poster.is_some());
    }

    /// 源站标题常把年份塞在末尾：「流浪球球2 2023」和「流浪球球2」应是同一部，
    /// 归一化剥离尾部年份后才能合并。实测发现同一个源里两种写法并存过。
    #[test]
    fn 去重_标题尾部年份可合并() {
        let result = deduplicate(vec![
            item("流浪球球2", "2023", "a"),
            item("流浪球球2 2023", "2023", "b"),
            item("流浪球球2 (2023)", "2023", "c"),
        ]);
        assert_eq!(result.len(), 1, "三种写法应合并为一条");
        assert_eq!(result[0].also_on.len(), 2);
    }

    /// 片名本身就是年份/数字的不能被误删：「2046」是电影名，不是年份后缀。
    #[test]
    fn 去重_片名含年份数字不误伤() {
        // 只有尾部有分隔符+年份才剥离；「2046」没有分隔符，保持原样
        assert_eq!(normalize_title("2046"), "2046");
        // 「2046 2004」：片名 2046，尾部 2004 是年份 → 剥离后仍是 2046
        assert_eq!(normalize_title("2046 2004"), "2046");
        // 纯数字标题不应被剥成空
        assert_eq!(normalize_title("2023"), "2023");
    }
}
