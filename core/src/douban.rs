//! 豆瓣榜单抓取
//!
//! 首页推荐用豆瓣的口碑榜单，而不是把同一批 CMS 最新资源重复排几遍。
//! 豆瓣对请求频率很敏感，所以这里固定串行 + 间隔，并在上层做本地缓存。

use std::time::Duration;

use anyhow::{anyhow, Result};
use reqwest::Client;
use serde_json::Value;

use crate::model::{DoubanItem, DoubanPage, DoubanRow};

const UA: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";

/// 首页展示的榜单，顺序即展示顺序
pub const BOARDS: &[(&str, &str)] = &[
    ("movie_hot_gaia", "热门电影"),
    ("tv_hot", "热门剧集"),
    ("tv_variety_show", "热门综艺"),
    ("tv_animation", "热门动漫"),
];

/// 依次抓取所有榜单。单个榜单失败不影响其他榜单。
pub async fn fetch_rows(http: &Client, count: u32, timeout: Duration) -> Vec<DoubanRow> {
    let mut rows = Vec::new();
    for (idx, (key, title)) in BOARDS.iter().enumerate() {
        if idx > 0 {
            // 串行 + 间隔，降低触发豆瓣限流的概率
            tokio::time::sleep(Duration::from_millis(280)).await;
        }
        match fetch_board(http, key, count, timeout).await {
            Ok(items) if !items.is_empty() => rows.push(DoubanRow {
                key: (*key).to_string(),
                title: (*title).to_string(),
                items,
            }),
            _ => continue,
        }
    }
    rows
}

async fn fetch_board(
    http: &Client,
    board: &str,
    count: u32,
    timeout: Duration,
) -> Result<Vec<DoubanItem>> {
    let url = format!(
        "https://m.douban.com/rexxar/api/v2/subject_collection/{}/items?start=0&count={}",
        board, count
    );
    let resp = http
        .get(&url)
        .header("User-Agent", UA)
        .header("Referer", "https://m.douban.com/")
        .header("Accept", "application/json, text/plain, */*")
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求失败: {}", e))?;

    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let text = resp.text().await?;
    parse_board(&text)
}

fn str_of(v: Option<&Value>) -> Option<String> {
    match v {
        Some(Value::String(s)) => {
            let t = s.trim();
            if t.is_empty() || t == "null" {
                None
            } else {
                Some(t.to_string())
            }
        }
        Some(Value::Number(n)) => Some(n.to_string()),
        _ => None,
    }
}

fn extract_year(text: &str) -> Option<String> {
    let bytes: Vec<char> = text.chars().collect();
    let mut i = 0;
    while i + 4 <= bytes.len() {
        if bytes[i..i + 4].iter().all(|c| c.is_ascii_digit()) {
            let year: String = bytes[i..i + 4].iter().collect();
            if year.starts_with('1') || year.starts_with('2') {
                return Some(year);
            }
        }
        i += 1;
    }
    None
}

/// 解析单条豆瓣条目
fn parse_item(raw: &Value) -> Option<DoubanItem> {
    let id = str_of(raw.get("id"))?;
    let title = str_of(raw.get("title"))?;
    let poster = raw
        .get("pic")
        .and_then(|p| str_of(p.get("normal")).or_else(|| str_of(p.get("large"))))
        .or_else(|| raw.get("cover").and_then(|c| str_of(c.get("url"))))
        .or_else(|| str_of(raw.get("cover_url")));

    // 评分 0 表示暂无评分（未上映），干脆不展示
    let rate = raw
        .get("rating")
        .and_then(|r| r.get("value"))
        .and_then(|r| match r {
            Value::Number(n) => n.as_f64().filter(|f| *f > 0.0).map(|f| format!("{:.1}", f)),
            Value::String(s) if !s.trim().is_empty() => Some(s.trim().to_string()),
            _ => None,
        });

    let subtitle = str_of(raw.get("card_subtitle")).or_else(|| str_of(raw.get("info")));
    let year = str_of(raw.get("year")).or_else(|| subtitle.as_deref().and_then(extract_year));

    Some(DoubanItem {
        id,
        title,
        poster,
        rate,
        year,
        subtitle,
    })
}

/// 从响应中取出条目数组（榜单用 subject_collection_items，recent_hot 用 items）
fn items_of(v: &Value) -> Option<Vec<Value>> {
    v.get("subject_collection_items")
        .or_else(|| v.get("items"))
        .and_then(|x| x.as_array())
        .cloned()
}

/// 解析豆瓣榜单响应
pub fn parse_board(json: &str) -> Result<Vec<DoubanItem>> {
    let v: Value = serde_json::from_str(json).map_err(|e| anyhow!("JSON 解析失败: {}", e))?;
    let arr = items_of(&v).ok_or_else(|| anyhow!("缺少条目数组"))?;
    Ok(arr.iter().filter_map(parse_item).collect())
}

/// 分类页分页抓取
///
/// `source` 形如：
///   · `col:movie_hot_gaia` —— 榜单（subject_collection）
///   · `hot:tv_domestic`    —— 近期热门（recent_hot，按类型）
pub async fn fetch_page(
    http: &Client,
    source: &str,
    start: u32,
    count: u32,
    timeout: Duration,
) -> Result<DoubanPage> {
    let url = if let Some(key) = source.strip_prefix("col:") {
        format!(
            "https://m.douban.com/rexxar/api/v2/subject_collection/{}/items?start={}&count={}",
            key, start, count
        )
    } else if let Some(kind) = source.strip_prefix("hot:") {
        format!(
            "https://m.douban.com/rexxar/api/v2/subject/recent_hot/tv?start={}&limit={}&category=tv&type={}",
            start, count, kind
        )
    } else {
        return Err(anyhow!("未知的豆瓣分类源: {}", source));
    };

    let resp = http
        .get(&url)
        .header("User-Agent", UA)
        .header("Referer", "https://m.douban.com/")
        .header("Accept", "application/json, text/plain, */*")
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求失败: {}", e))?;

    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let text = resp.text().await?;
    parse_page(&text, start, count)
}

/// 解析分页响应，算出是否还有下一页
pub fn parse_page(json: &str, start: u32, count: u32) -> Result<DoubanPage> {
    let v: Value = serde_json::from_str(json).map_err(|e| anyhow!("JSON 解析失败: {}", e))?;
    let arr = items_of(&v).ok_or_else(|| anyhow!("缺少条目数组"))?;
    let items: Vec<DoubanItem> = arr.iter().filter_map(parse_item).collect();

    let total = v
        .get("total")
        .and_then(|t| t.as_u64())
        .unwrap_or(items.len() as u64) as u32;

    let has_more = (start + items.len() as u32) < total && !items.is_empty() && items.len() as u32 >= count;

    Ok(DoubanPage {
        items,
        total,
        has_more,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn 解析榜单_兼容封面与封面对象() {
        let json = r#"{
            "subject_collection_items": [
                {"id": "1", "title": "测试剧", "pic": {"normal": "http://img/1.jpg"},
                 "rating": {"value": 8.6}, "card_subtitle": "2026 / 中国大陆 / 剧情"},
                {"id": 2, "title": "无评分电影", "cover": {"url": "http://img/2.jpg"},
                 "rating": {"value": 0}, "year": "2025"},
                {"title": "没有ID"}
            ]
        }"#;
        let items = parse_board(json).unwrap();
        assert_eq!(items.len(), 2);
        assert_eq!(items[0].rate.as_deref(), Some("8.6"));
        assert_eq!(items[0].year.as_deref(), Some("2026"));
        assert_eq!(items[0].poster.as_deref(), Some("http://img/1.jpg"));
        assert!(items[1].rate.is_none());
        assert_eq!(items[1].year.as_deref(), Some("2025"));
    }
}
