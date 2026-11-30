//! 搜索聚合引擎
//!
//! 并发 fan-out 到所有健康源，聚合结果后按「标题 + 年份」去重。
//! 每个源的成败都会回写健康度，实现自动降权和熔断。

use std::collections::HashMap;
use std::sync::Arc;
use std::time::{Duration, Instant};

use anyhow::{anyhow, Result};
use reqwest::{Client, Url};

use crate::model::{ApiSite, Category, MediaDetail, MediaItem, SearchOutcome, SourceOutcome};
use crate::parser::{parse_categories_response, parse_detail_response, parse_search_response};
use crate::source::SourceRegistry;

const USER_AGENT: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";
const DEFAULT_TIMEOUT: Duration = Duration::from_secs(10);

pub struct SearchEngine {
    registry: Arc<SourceRegistry>,
    http: Client,
    timeout: Duration,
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
        // 按任务下标顺序 await，保证结果顺序与源优先级一致
        let mut handles = Vec::with_capacity(sites.len());
        for site in sites {
            let http = self.http.clone();
            let site_for_task = site.clone();
            let kw = keyword.to_string();
            let timeout = self.timeout;
            handles.push(tokio::spawn(async move {
                let started = Instant::now();
                let result = fetch_search(&http, &site_for_task, &kw, timeout).await;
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
                    self.registry.record_failure(&site.key);
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: false,
                        item_count: 0,
                        error: Some(format!("{:#}", err)),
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

    /// 发现页：从健康源拉取「按分类 + 分页」的列表并聚合去重。
    ///
    /// category 为空时拉取全部最新（CMS 的 videolist 列表），
    /// 非空时按分类名过滤。结果与搜索一致复用 SearchOutcome 结构。
    pub async fn discover(&self, category: &str, page: u32) -> SearchOutcome {
        let started = Instant::now();
        let sites = self.registry.ranked_sites();
        let page = page.max(1);

        let mut handles = Vec::with_capacity(sites.len());
        for site in sites {
            let http = self.http.clone();
            let site_for_task = site.clone();
            let cat = category.to_string();
            let timeout = self.timeout;
            handles.push(tokio::spawn(async move {
                let started = Instant::now();
                let result = fetch_discover(&http, &site_for_task, &cat, page, timeout).await;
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
                    self.registry.record_failure(&site.key);
                    outcomes.push(SourceOutcome {
                        source_key: site.key.clone(),
                        source_name: site.name.clone(),
                        success: false,
                        item_count: 0,
                        error: Some(format!("{:#}", err)),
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
    category: &str,
    page: u32,
    timeout: Duration,
) -> Result<Vec<MediaItem>> {
    let mut url = Url::parse(site.api.trim_end_matches('/'))
        .map_err(|e| anyhow!("源地址非法: {}", e))?;
    {
        let mut pairs = url.query_pairs_mut();
        pairs.append_pair("ac", "videolist");
        pairs.append_pair("pg", &page.to_string());
        if !category.trim().is_empty() {
            pairs.append_pair("t", category.trim());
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

/// 标题归一化：去空白和标点，保留字母数字与汉字，转小写
fn normalize_title(title: &str) -> String {
    title
        .chars()
        .filter(|c| c.is_alphanumeric())
        .flat_map(|c| c.to_lowercase())
        .collect()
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
}
