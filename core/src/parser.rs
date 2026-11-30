//! CMS V10 API 解析器
//!
//! 现实中的源站实现千奇百怪：字段缺失、数字当字符串、HTML 标签、
//! 播放地址分隔符不统一。全部在这一层消化，对外只输出干净的类型。

use std::sync::LazyLock;

use anyhow::{anyhow, Result};
use regex::Regex;
use serde_json::Value;

use crate::model::{ApiSite, Category, Episode, MediaDetail, MediaItem, PlayLine};

static TAG_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"<[^>]*>").unwrap());
static WS_RE: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\s+").unwrap());

/// 把任意 JSON 值转成干净字符串；空值返回 None
fn clean_string(v: Option<&Value>) -> Option<String> {
    let raw = match v {
        Some(Value::String(s)) => s.clone(),
        Some(Value::Number(n)) => n.to_string(),
        Some(Value::Bool(b)) => b.to_string(),
        _ => return None,
    };
    let s = raw.trim();
    if s.is_empty() || s == "null" || s == "undefined" {
        None
    } else {
        Some(s.to_string())
    }
}

/// 去掉 HTML 标签并折叠空白
fn strip_html(s: &str) -> String {
    let no_tags = TAG_RE.replace_all(s, " ");
    WS_RE.replace_all(&no_tags, " ").trim().to_string()
}

/// 从 JSON 中提取 list 数组（兼容外层对象 / 裸数组两种形态）
fn extract_list(value: &Value) -> Result<Vec<Value>> {
    match value {
        Value::Array(arr) => Ok(arr.clone()),
        Value::Object(obj) => {
            // 有些源失败时返回 {"code":0,"msg":"..."} 而不是 list
            if let Some(list) = obj.get("list").and_then(|v| v.as_array()) {
                return Ok(list.clone());
            }
            if let Some(list) = obj.get("data").and_then(|v| v.as_array()) {
                return Ok(list.clone());
            }
            let msg = clean_string(obj.get("msg"))
                .or_else(|| clean_string(obj.get("message")))
                .unwrap_or_else(|| "响应中缺少 list 数组".to_string());
            Err(anyhow!("{}", msg))
        }
        _ => Err(anyhow!("无法识别的响应格式")),
    }
}

/// 解析搜索响应
pub fn parse_search_response(json: &str, site: &ApiSite) -> Result<Vec<MediaItem>> {
    let value: Value = serde_json::from_str(json)
        .map_err(|e| anyhow!("JSON 解析失败: {}", e))?;
    let list = extract_list(&value)?;

    let mut items = Vec::with_capacity(list.len());
    for raw in &list {
        let id = match clean_string(raw.get("vod_id")) {
            Some(id) => id,
            None => continue, // 没有 ID 的条目无法定位，直接丢弃
        };
        let title = match clean_string(raw.get("vod_name")) {
            Some(t) => t,
            None => continue,
        };
        items.push(MediaItem {
            id,
            title,
            poster: clean_string(raw.get("vod_pic")),
            year: clean_string(raw.get("vod_year")),
            remarks: clean_string(raw.get("vod_remarks")),
            category: clean_string(raw.get("type_name"))
                .or_else(|| clean_string(raw.get("vod_class"))),
            description: clean_string(raw.get("vod_content")).map(|s| strip_html(&s)),
            source_key: site.key.clone(),
            source_name: site.name.clone(),
            also_on: Vec::new(),
        });
    }
    Ok(items)
}

/// 解析分类列表响应
///
/// CMS V10 常见字段名为 `class`，也有用 `type` / `categories` 的。
/// 每个分类项支持 `type_id`/`id` 与 `type_name`/`name` 两种命名。
pub fn parse_categories_response(json: &str) -> Result<Vec<Category>> {
    let value: Value = serde_json::from_str(json)
        .map_err(|e| anyhow!("JSON 解析失败: {}", e))?;

    let arr = value
        .get("class")
        .or_else(|| value.get("type"))
        .or_else(|| value.get("categories"))
        .and_then(|v| v.as_array())
        .or_else(|| value.as_array())
        .ok_or_else(|| anyhow!("响应中缺少分类数组"))?;

    let mut out = Vec::with_capacity(arr.len());
    for raw in arr {
        let id = clean_string(raw.get("type_id"))
            .or_else(|| clean_string(raw.get("id")))
            .unwrap_or_default();
        let name = clean_string(raw.get("type_name"))
            .or_else(|| clean_string(raw.get("name")))
            .or_else(|| clean_string(raw.get("type")));
        if let Some(name) = name {
            out.push(Category { id, name });
        }
    }
    Ok(out)
}

/// 解析详情响应（取 list 第一条）
pub fn parse_detail_response(json: &str, site: &ApiSite) -> Result<MediaDetail> {
    let value: Value = serde_json::from_str(json)
        .map_err(|e| anyhow!("JSON 解析失败: {}", e))?;
    let list = extract_list(&value)?;
    let raw = list.first().ok_or_else(|| anyhow!("详情列表为空"))?;

    let id = clean_string(raw.get("vod_id"))
        .ok_or_else(|| anyhow!("详情缺少 vod_id"))?;
    let title = clean_string(raw.get("vod_name"))
        .ok_or_else(|| anyhow!("详情缺少 vod_name"))?;

    let play_raw = clean_string(raw.get("vod_play_url")).unwrap_or_default();
    let from_raw = clean_string(raw.get("vod_play_from"));
    let play_lines = parse_play_urls(&play_raw, from_raw.as_deref());

    Ok(MediaDetail {
        id,
        title,
        poster: clean_string(raw.get("vod_pic")),
        year: clean_string(raw.get("vod_year")),
        description: clean_string(raw.get("vod_content")).map(|s| strip_html(&s)),
        category: clean_string(raw.get("type_name"))
            .or_else(|| clean_string(raw.get("vod_class"))),
        play_lines,
        source_key: site.key.clone(),
    })
}

/// 解析播放地址串
///
/// 标准格式：`标题1$url1#标题2$url2$$$标题1$url3`
/// 多线路用 `$$$` 分隔，线路名在 vod_play_from 中同样用 `$$$` 分隔。
/// 容错：没有标题只有 URL 的，自动生成「第N集」。
pub fn parse_play_urls(raw: &str, play_from: Option<&str>) -> Vec<PlayLine> {
    if raw.trim().is_empty() {
        return Vec::new();
    }
    let line_names: Vec<&str> = play_from
        .unwrap_or("")
        .split("$$$")
        .map(str::trim)
        .collect();

    raw.split("$$$")
        .enumerate()
        .filter_map(|(line_idx, line_raw)| {
            let mut episodes = Vec::new();
            for (ep_idx, seg) in line_raw.split('#').enumerate() {
                let seg = seg.trim();
                if seg.is_empty() {
                    continue;
                }
                let (label, url) = match seg.split_once('$') {
                    Some((label, url)) if !url.trim().is_empty() => {
                        (label.trim().to_string(), url.trim().to_string())
                    }
                    // 没有 `$` 分隔符：整段就是 URL
                    _ if seg.starts_with("http") => {
                        (format!("第{}集", ep_idx + 1), seg.to_string())
                    }
                    _ => continue,
                };
                if label.is_empty() {
                    episodes.push(Episode {
                        label: format!("第{}集", ep_idx + 1),
                        url,
                    });
                } else {
                    episodes.push(Episode { label, url });
                }
            }
            if episodes.is_empty() {
                return None;
            }
            let name = line_names
                .get(line_idx)
                .filter(|s| !s.is_empty())
                .map(|s| s.to_string())
                .unwrap_or_else(|| format!("线路{}", line_idx + 1));
            Some(PlayLine { name, episodes })
        })
        .collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn site() -> ApiSite {
        ApiSite::new("test", "测试源", "https://example.com/api")
    }

    #[test]
    fn 解析标准搜索响应_忽略坏条目() {
        let json = r#"{
            "code": 1,
            "list": [
                {"vod_id": 123, "vod_name": "测试电影", "vod_pic": "http://img/1.jpg",
                 "vod_year": 2024, "vod_remarks": "HD", "type_name": "电影",
                 "vod_content": "<p>这是一个<u>简介</u></p>"},
                {"vod_name": "没有ID的条目"},
                {"vod_id": "", "vod_name": "空ID"}
            ]
        }"#;
        let items = parse_search_response(json, &site()).unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].id, "123"); // 数字转字符串
        assert_eq!(items[0].title, "测试电影");
        assert_eq!(items[0].description.as_deref(), Some("这是一个 简介"));
        assert_eq!(items[0].source_key, "test");
    }

    #[test]
    fn 解析播放地址_多线路() {
        let raw = "第1集$http://a/1.m3u8#第2集$http://a/2.m3u8$$$正片$http://b/1.m3u8";
        let lines = parse_play_urls(raw, Some("线路A$$$线路B"));
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].name, "线路A");
        assert_eq!(lines[0].episodes.len(), 2);
        assert_eq!(lines[0].episodes[1].url, "http://a/2.m3u8");
        assert_eq!(lines[1].name, "线路B");
        assert_eq!(lines[1].episodes[0].label, "正片");
    }

    #[test]
    fn 解析播放地址_无标题容错() {
        let raw = "http://a/1.m3u8#http://a/2.m3u8";
        let lines = parse_play_urls(raw, None);
        assert_eq!(lines.len(), 1);
        assert_eq!(lines[0].name, "线路1");
        assert_eq!(lines[0].episodes[0].label, "第1集");
        assert_eq!(lines[0].episodes[1].label, "第2集");
    }

    #[test]
    fn 失败响应返回错误信息() {
        let json = r#"{"code":0,"msg":"接口维护中"}"#;
        let err = parse_search_response(json, &site()).unwrap_err();
        assert!(err.to_string().contains("接口维护中"));
    }

    #[test]
    fn 兼容裸数组响应() {
        let json = r#"[{"vod_id":"1","vod_name":"裸数组影片"}]"#;
        let items = parse_search_response(json, &site()).unwrap();
        assert_eq!(items.len(), 1);
        assert_eq!(items[0].title, "裸数组影片");
    }
}
