//! HLS 播放列表分析 —— 「智能跳过广告」的真实实现
//!
//! 上一版逻辑是「开启后无脑 seek 到 45 秒」，这既不是智能，也常常把正片开头切掉。
//! 这里改为解析 m3u8，靠三种业界通用的信号判断片头广告的结束点：
//!
//! 1. `#EXT-X-CUE-OUT` / `#EXT-X-CUE-IN`：标准 SCTE-35 广告插播标记，最可靠；
//! 2. `#EXT-X-DISCONTINUITY`：正片与广告拼接处的断点；
//! 3. 极短切片聚簇：贴片广告常被切成 2~4 秒的小段，正片切片通常 6~10 秒。
//!
//! 只有真正解析出边界才返回可跳过的毫秒数；识别不到就老实返回 0，
//! 由 UI 提示「本片未识别到广告」，绝不乱跳。

use std::time::Duration;

use anyhow::{anyhow, Result};
use reqwest::{Client, Url};

use crate::model::AdProbe;

const UA: &str = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0 Mobile Safari/537.36";
/// 片头广告边界只在这个区间内采信：太早说明是误判，太晚多半是正片中的插播
const MIN_INTRO_MS: u64 = 5_000;
const MAX_INTRO_MS: u64 = 240_000;

/// 解析结果（纯函数产物，便于单测）
#[derive(Debug, Clone, PartialEq)]
pub struct Analysis {
    pub intro_ms: u64,
    pub ad_ms: u64,
    pub method: &'static str,
    pub segments: u32,
    pub total_ms: u64,
    pub note: String,
}

impl Analysis {
    fn none(segments: u32, total_ms: u64, note: impl Into<String>) -> Self {
        Self {
            intro_ms: 0,
            ad_ms: 0,
            method: "none",
            segments,
            total_ms,
            note: note.into(),
        }
    }
}

/// 单段切片
#[derive(Debug, Clone, Copy)]
struct Seg {
    dur: f64,
    discontinuity_before: bool,
}

/// 解析 `#EXT-X-CUE-OUT` 后面的时长参数。
///
/// 现实中的写法不止一种，必须全部兼容：
/// - `#EXT-X-CUE-OUT:DURATION=30` → 30（最常见的 SCTE-35 写法）
/// - `#EXT-X-CUE-OUT:30` → 30（冒号后直接跟秒数）
/// - `#EXT-X-CUE-OUT` → 0（无时长，靠后面的 CUE-IN 定位）
/// 解析不出来就返回 0，交给 CUE-IN 兜底，不瞎猜。
fn cue_out_duration(rest: &str) -> f64 {
    let s = rest
        .trim()
        .trim_start_matches(|c| c == ':' || c == '=' || c == ' ');
    // 有的实现后面还跟其它属性，用逗号截断只取第一段
    let first = s.split(',').next().unwrap_or("").trim();
    let num = first
        .strip_prefix("DURATION=")
        .or_else(|| first.strip_prefix("DURATION:"))
        .or_else(|| first.strip_prefix("duration="))
        .unwrap_or(first);
    num.trim().parse::<f64>().unwrap_or(0.0)
}

/// 解析 m3u8 文本
pub fn analyze(text: &str) -> Analysis {
    let mut segs: Vec<Seg> = Vec::new();
    let mut cue_out: Vec<(f64, f64)> = Vec::new(); // (起点, 时长)
    let mut cue_in_at: Option<f64> = None;
    let mut t = 0.0_f64;
    let mut pending: Option<f64> = None;
    let mut disc_next = false;

    for raw in text.lines() {
        let line = raw.trim();
        if line.is_empty() {
            continue;
        }
        if let Some(rest) = line.strip_prefix("#EXTINF:") {
            let num = rest.split(',').next().unwrap_or("").trim();
            pending = num.parse::<f64>().ok().filter(|v| *v > 0.0);
        } else if line.starts_with("#EXT-X-DISCONTINUITY") {
            disc_next = true;
        } else if let Some(rest) = line.strip_prefix("#EXT-X-CUE-OUT") {
            cue_out.push((t, cue_out_duration(rest)));
        } else if line.starts_with("#EXT-X-CUE-IN") {
            if cue_in_at.is_none() {
                cue_in_at = Some(t);
            }
        } else if !line.starts_with('#') {
            // 真正的切片地址：消费前面记录的 EXTINF
            if let Some(dur) = pending.take() {
                segs.push(Seg {
                    dur,
                    discontinuity_before: disc_next,
                });
                t += dur;
                disc_next = false;
            }
        }
    }

    let total_ms = (t * 1000.0).round() as u64;
    let count = segs.len() as u32;
    if segs.is_empty() {
        return Analysis::none(0, 0, "播放列表为空");
    }

    // 1) 标准广告标记
    if let Some(&(start, dur)) = cue_out.first() {
        let end = if let Some(cin) = cue_in_at.filter(|v| *v > start) {
            cin
        } else if dur > 0.0 {
            start + dur
        } else {
            0.0
        };
        let intro = (end * 1000.0).round() as u64;
        if end > 0.0 && (MIN_INTRO_MS..=MAX_INTRO_MS).contains(&intro) {
            let ad = intro.saturating_sub((start * 1000.0) as u64);
            return Analysis {
                intro_ms: intro,
                ad_ms: ad,
                method: "cue",
                segments: count,
                total_ms,
                note: format!("标记识别到 {} 秒片头广告", ad / 1000),
            };
        }
    }

    // 2) 拼接断点：第一个断点之前的部分视为贴片
    let mut acc = 0.0_f64;
    for seg in &segs {
        if seg.discontinuity_before {
            let intro = (acc * 1000.0).round() as u64;
            if (MIN_INTRO_MS..=MAX_INTRO_MS).contains(&intro) {
                return Analysis {
                    intro_ms: intro,
                    ad_ms: intro,
                    method: "discontinuity",
                    segments: count,
                    total_ms,
                    note: format!("断点识别到 {} 秒片头广告", intro / 1000),
                };
            }
        }
        acc += seg.dur;
    }

    // 3) 极短切片聚簇：正片切片的中位时长作为基准
    if segs.len() >= 8 {
        let mut sorted: Vec<f64> = segs.iter().map(|s| s.dur).collect();
        sorted.sort_by(|a, b| a.partial_cmp(b).unwrap_or(std::cmp::Ordering::Equal));
        let median = sorted[sorted.len() / 2];
        if median >= 3.0 {
            let mut prefix = 0.0;
            let mut run = 0usize;
            for seg in &segs {
                if seg.dur < median * 0.55 {
                    prefix += seg.dur;
                    run += 1;
                } else {
                    break;
                }
            }
            let intro = (prefix * 1000.0).round() as u64;
            if run >= 3 && (MIN_INTRO_MS..=MAX_INTRO_MS).contains(&intro) {
                return Analysis {
                    intro_ms: intro,
                    ad_ms: intro,
                    method: "short-segments",
                    segments: count,
                    total_ms,
                    note: format!("按切片节奏识别到 {} 秒片头广告", intro / 1000),
                };
            }
        }
    }

    Analysis::none(count, total_ms, "未识别到片头广告")
}

/// 抓取并分析一个 m3u8（支持 master playlist 自动下钻一层）
pub async fn probe(client: &Client, url: &str, timeout: Duration) -> AdProbe {
    match probe_inner(client, url, timeout).await {
        Ok(a) => a,
        Err(err) => AdProbe {
            intro_ms: 0,
            ad_ms: 0,
            method: "error".to_string(),
            segments: 0,
            total_ms: 0,
            note: format!("检测失败：{:#}", err),
        },
    }
}

async fn probe_inner(client: &Client, url: &str, timeout: Duration) -> Result<AdProbe> {
    let parsed = Url::parse(url).map_err(|e| anyhow!("播放地址非法: {}", e))?;
    let referer = format!("{}://{}/", parsed.scheme(), parsed.host_str().unwrap_or_default());

    let text = fetch(client, url, &referer, timeout).await?;

    // master playlist：挑码率最高的一路继续分析
    if text.contains("#EXT-X-STREAM-INF") {
        if let Some(variant) = pick_variant(&text) {
            if let Ok(next) = parsed.join(&variant) {
                let sub = fetch(client, next.as_str(), &referer, timeout).await?;
                let a = analyze(&sub);
                return Ok(to_probe(a, "variant"));
            }
        }
    }

    Ok(to_probe(analyze(&text), "direct"))
}

fn to_probe(a: Analysis, _scope: &str) -> AdProbe {
    AdProbe {
        intro_ms: a.intro_ms,
        ad_ms: a.ad_ms,
        method: a.method.to_string(),
        segments: a.segments,
        total_ms: a.total_ms,
        note: a.note,
    }
}

/// 从 master playlist 里挑 BANDWIDTH 最大的一路
fn pick_variant(text: &str) -> Option<String> {
    let mut best: Option<(u64, String)> = None;
    let mut pending_bw: Option<u64> = None;

    for raw in text.lines() {
        let line = raw.trim();
        if let Some(rest) = line.strip_prefix("#EXT-X-STREAM-INF:") {
            let bw = rest
                .split(',')
                .find_map(|kv| kv.trim().strip_prefix("BANDWIDTH="))
                .and_then(|v| v.trim().parse::<u64>().ok())
                .unwrap_or(0);
            pending_bw = Some(bw);
        } else if !line.is_empty() && !line.starts_with('#') {
            if let Some(bw) = pending_bw.take() {
                if best.as_ref().map(|(b, _)| bw > *b).unwrap_or(true) {
                    best = Some((bw, line.to_string()));
                }
            }
        }
    }
    best.map(|(_, uri)| uri)
}

async fn fetch(client: &Client, url: &str, referer: &str, timeout: Duration) -> Result<String> {
    let resp = client
        .get(url)
        .header("User-Agent", UA)
        .header("Referer", referer)
        .timeout(timeout)
        .send()
        .await
        .map_err(|e| anyhow!("请求播放列表失败: {}", e))?;
    if !resp.status().is_success() {
        return Err(anyhow!("HTTP {}", resp.status()));
    }
    let body = resp.text().await?;
    if !body.contains("#EXTM3U") && !body.contains("#EXTINF") {
        return Err(anyhow!("返回内容不是 m3u8"));
    }
    Ok(body)
}

#[cfg(test)]
mod tests {
    use super::*;

    const HEAD: &str = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:10\n";

    #[test]
    fn 断点识别片头广告() {
        let mut s = String::from(HEAD);
        for _ in 0..6 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        s.push_str("#EXT-X-DISCONTINUITY\n");
        for _ in 0..20 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.method, "discontinuity");
        assert_eq!(a.intro_ms, 48_000);
    }

    #[test]
    fn cue_out优先于断点() {
        let mut s = String::from(HEAD);
        s.push_str("#EXT-X-CUE-OUT:DURATION=30\n");
        for _ in 0..4 {
            s.push_str("#EXTINF:7.5,\nseg.ts\n");
        }
        s.push_str("#EXT-X-CUE-IN\n#EXT-X-DISCONTINUITY\n");
        for _ in 0..20 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.method, "cue");
        assert_eq!(a.intro_ms, 30_000);
    }

    /// 真实源里大量广告只有 CUE-OUT:DURATION=xx 而没有 CUE-IN，
    /// 此时必须靠 DURATION 的值推断广告结束点。旧实现把 "DURATION=30"
    /// 当数字 parse 直接失败成 0，导致这类片头广告识别不出来。
    #[test]
    #[allow(non_snake_case)]
    fn cue_out的DURATION格式无CUE_IN也能识别() {
        let mut s = String::from(HEAD);
        s.push_str("#EXT-X-CUE-OUT:DURATION=30\n");
        for _ in 0..30 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.method, "cue");
        assert_eq!(a.intro_ms, 30_000);
        assert_eq!(a.ad_ms, 30_000);
    }

    /// 兼容另一种常见写法：#EXT-X-CUE-OUT:30（冒号后直接跟秒数）
    #[test]
    fn cue_out裸秒数格式能识别() {
        let mut s = String::from(HEAD);
        s.push_str("#EXT-X-CUE-OUT:20\n");
        for _ in 0..30 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.method, "cue");
        assert_eq!(a.intro_ms, 20_000);
    }

    #[test]
    fn 极短切片聚簇识别() {
        let mut s = String::from(HEAD);
        for _ in 0..5 {
            s.push_str("#EXTINF:3.0,\nseg.ts\n");
        }
        for _ in 0..20 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.method, "short-segments");
        assert_eq!(a.intro_ms, 15_000);
    }

    #[test]
    fn 正常片头不误判() {
        let mut s = String::from(HEAD);
        for _ in 0..30 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        let a = analyze(&s);
        assert_eq!(a.intro_ms, 0);
    }

    #[test]
    fn 太晚的断点不采信() {
        let mut s = String::from(HEAD);
        for _ in 0..60 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        s.push_str("#EXT-X-DISCONTINUITY\n");
        for _ in 0..10 {
            s.push_str("#EXTINF:8.0,\nseg.ts\n");
        }
        assert_eq!(analyze(&s).intro_ms, 0);
    }

    #[test]
    fn 选出最高码率变体() {
        let master = "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=800000\nlow.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2500000\nhigh.m3u8\n";
        assert_eq!(pick_variant(master).as_deref(), Some("high.m3u8"));
    }
}
