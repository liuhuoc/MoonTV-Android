//! 端到端功能冒烟测试
//!
//! 目标：在没有 Android 运行时的情况下，把 App 依赖的**所有 Core 功能**在真实源站上跑一遍，
//! 逐项打印 PASS / WARN / FAIL，便于在服务器上一键验证「整个软件」是否正常。
//!
//! 覆盖：源加载 → 搜索 → 去重 → 详情 → 播放解析 → 分类 → 发现页 → 豆瓣首页/分页 →
//!       片头广告探测 → 收藏增删查 → 播放记录增删查 → 设置读写 → 缓存清理。
//!
//! 用法：cargo run -p moontv-core --bin smoke --release
//! 退出码：0 = 核心功能全通过；1 = 有关键功能失败（便于 CI/脚本判断）。

use std::path::PathBuf;
use std::time::Instant;

use anyhow::Result;
use moontv_core::api::MoonTV;
use moontv_core::model::{Favorite, PlayRecord};

/// 一个测试项的结果
struct Check {
    name: &'static str,
    status: Status,
    detail: String,
    ms: u128,
}

#[derive(PartialEq)]
enum Status {
    Pass,
    Warn,
    Fail,
}

impl Check {
    fn new(name: &'static str, status: Status, detail: impl Into<String>, ms: u128) -> Self {
        Self { name, status, detail: detail.into(), ms }
    }
}

#[tokio::main]
async fn main() -> Result<()> {
    let home = std::env::var("HOME").unwrap_or_else(|_| "/root".into());
    let base = PathBuf::from(home).join(".moontv-smoke");
    std::fs::create_dir_all(&base)?;
    let db = base.join("smoke.db");
    let dl = base.join("downloads");
    // 每次从头测，避免旧数据干扰
    let _ = std::fs::remove_file(&db);

    println!("══════════════════════════════════════════════════════════════");
    println!(" MoonTV 端到端功能冒烟测试");
    println!(" DB: {} ", db.display());
    println!("══════════════════════════════════════════════════════════════");

    let t0 = Instant::now();
    let app = MoonTV::new(&db, &dl)?;
    let mut checks: Vec<Check> = Vec::new();

    // ── 1. 源加载 ──────────────────────────────────────────────
    let sites = app.all_sites();
    let enabled = sites.iter().filter(|s| s.enabled).count();
    checks.push(Check::new(
        "源加载",
        if enabled >= 3 { Status::Pass } else { Status::Warn },
        format!("共 {} 个源，启用 {} 个", sites.len(), enabled),
        t0.elapsed().as_millis(),
    ));
    println!("\n内置源:");
    for s in &sites {
        println!("  [{}] {} {}  {}", if s.enabled { "启用" } else { "关闭" }, s.key, s.name, s.api);
    }

    // ── 2. 搜索（多个关键词，验证聚合并发+去重）──────────────────
    let keywords = ["庆余年", "流浪地球", "甄嬛传"];
    let mut search_items_for_detail: Option<(String, String)> = None;
    for kw in keywords {
        let t = Instant::now();
        let outcome = app.search(kw).await;
        let ok_src = outcome.sources.iter().filter(|s| s.success).count();
        let total_src = outcome.sources.len();
        let status = if !outcome.items.is_empty() && ok_src >= 2 {
            Status::Pass
        } else if !outcome.items.is_empty() {
            Status::Warn
        } else {
            Status::Fail
        };
        let detail = format!(
            "{} 条结果 · {}/{} 源在线 · {}ms",
            outcome.items.len(), ok_src, total_src, outcome.elapsed_ms
        );
        checks.push(Check::new(
            Box::leak(format!("搜索「{}」", kw).into_boxed_str()),
            status,
            detail,
            t.elapsed().as_millis(),
        ));
        // 记录第一个有结果的作品，供后续详情测试
        if search_items_for_detail.is_none() {
            if let Some(first) = outcome.items.first() {
                search_items_for_detail = Some((first.source_key.clone(), first.id.clone()));
            }
        }
        // 打印前 5 条
        for (i, item) in outcome.items.iter().take(5).enumerate() {
            println!("  {}. [{}] {} ({}) 其他源:{}",
                i + 1, item.source_name, item.title,
                item.year.as_deref().unwrap_or("-"),
                if item.also_on.is_empty() { "-".to_string() } else { item.also_on.join(",") });
        }
        // 打印各源状态
        for s in &outcome.sources {
            if s.success {
                println!("     ✓ {} {} 条 ({}ms)", s.source_name, s.item_count, s.elapsed_ms);
            } else {
                println!("     ✗ {} {}", s.source_name, s.error.as_deref().unwrap_or("?"));
            }
        }
        println!();
    }

    // ── 3. 详情 + 播放解析 ────────────────────────────────────
    if let Some((site_key, id)) = search_items_for_detail.clone() {
        let t = Instant::now();
        match app.get_detail(&site_key, &id).await {
            Ok(detail) => {
                let lines = detail.play_lines.len();
                let eps: usize = detail.play_lines.iter().map(|l| l.episodes.len()).sum();
                let status = if lines > 0 && eps > 0 { Status::Pass } else { Status::Warn };
                checks.push(Check::new(
                    "详情+播放线路",
                    status,
                    format!("《{}》{} 条线路 / {} 集", detail.title, lines, eps),
                    t.elapsed().as_millis(),
                ));
                // 播放解析
                if let Ok(pb) = app.resolve_playback(&detail, 0, 0) {
                    let t2 = Instant::now();
                    let is_m3u8 = pb.url.contains("m3u8");
                    checks.push(Check::new(
                        "播放地址解析",
                        if pb.url.starts_with("http") { Status::Pass } else { Status::Fail },
                        format!("{} · 备用 {} 条 · headers {}", truncate(&pb.url, 60), pb.backups.len(), pb.headers.len()),
                        t2.elapsed().as_millis(),
                    ));

                    // ── 4. 片头广告探测（HLS）──────────────────────
                    if is_m3u8 {
                        let t3 = Instant::now();
                        let probe = app.probe_ad(&pb.url).await;
                        let status = match probe.method.as_str() {
                            "cue" | "discontinuity" | "short-segments" => Status::Pass,
                            "none" => Status::Warn, // 识别不到广告正常，不算失败
                            _ => Status::Warn,
                        };
                        checks.push(Check::new(
                            "片头广告探测",
                            status,
                            format!("method={} intro={}ms 段数={} ({})",
                                probe.method, probe.intro_ms, probe.segments, probe.note),
                            t3.elapsed().as_millis(),
                        ));
                    } else {
                        checks.push(Check::new(
                            "片头广告探测",
                            Status::Warn,
                            "首集非 m3u8，跳过",
                            0,
                        ));
                    }
                } else {
                    checks.push(Check::new("播放地址解析", Status::Fail, "resolve_playback 失败", 0));
                }
            }
            Err(e) => {
                checks.push(Check::new(
                    "详情+播放线路",
                    Status::Fail,
                    format!("{:#}", e),
                    t.elapsed().as_millis(),
                ));
            }
        }
    } else {
        checks.push(Check::new("详情+播放线路", Status::Fail, "前面搜索无结果，无法测详情", 0));
    }

    // ── 5. 分类列表 ──────────────────────────────────────────
    let t = Instant::now();
    match app.categories().await {
        Ok(cats) => {
            let status = if cats.is_empty() { Status::Warn } else { Status::Pass };
            checks.push(Check::new(
                "分类列表",
                status,
                format!("{} 个分类: {}", cats.len(),
                    cats.iter().take(6).map(|c| c.name.clone()).collect::<Vec<_>>().join("/")),
                t.elapsed().as_millis(),
            ));
        }
        Err(e) => checks.push(Check::new("分类列表", Status::Warn, format!("{:#}", e), t.elapsed().as_millis())),
    }

    // ── 6. 发现页（按分类分页聚合）────────────────────────────
    let t = Instant::now();
    let disc = app.discover("电影", 1).await;
    let disc_ok = disc.sources.iter().filter(|s| s.success).count();
    checks.push(Check::new(
        "发现页(电影)",
        if !disc.items.is_empty() { Status::Pass } else { Status::Fail },
        format!("{} 条 · {}/{} 源在线 · {}ms", disc.items.len(), disc_ok, disc.sources.len(), disc.elapsed_ms),
        t.elapsed().as_millis(),
    ));

    // 再次请求应命中缓存（更快）
    let t = Instant::now();
    let disc2 = app.discover("电影", 1).await;
    checks.push(Check::new(
        "发现页缓存",
        if t.elapsed().as_millis() < 200 { Status::Pass } else { Status::Warn },
        format!("二次请求 {}ms（命中缓存应 <200ms）· {} 条", t.elapsed().as_millis(), disc2.items.len()),
        t.elapsed().as_millis(),
    ));

    // ── 7. 豆瓣首页榜单 ──────────────────────────────────────
    let t = Instant::now();
    let rows = app.douban_home(false).await;
    let row_count = rows.len();
    let item_count: usize = rows.iter().map(|r| r.items.len()).sum();
    checks.push(Check::new(
        "豆瓣首页榜单",
        if item_count > 0 { Status::Pass } else { Status::Warn },
        format!("{} 个榜单 / {} 部作品", row_count, item_count),
        t.elapsed().as_millis(),
    ));

    // ── 8. 豆瓣分页（两种 source 前缀都要能工作）──────────────
    // col: 前缀走 subject_collection 榜单；hot: 前缀走 recent_hot 类型榜。
    // Android UI 用的就是这两种格式（见 CategoryScreen.kt），因此这里按真实用法测。
    for (label, src) in [("豆瓣分页(col榜单)", "col:movie_hot_gaia"), ("豆瓣分页(hot类型)", "hot:tv_domestic")] {
        let t = Instant::now();
        match app.douban_explore(src.to_string(), 0).await {
            Ok(page) => {
                checks.push(Check::new(
                    label,
                    if !page.items.is_empty() { Status::Pass } else { Status::Warn },
                    format!("{} 条 · has_more={} · total={}", page.items.len(), page.has_more, page.total),
                    t.elapsed().as_millis(),
                ));
            }
            Err(e) => checks.push(Check::new(label, Status::Warn, format!("{:#}", e), t.elapsed().as_millis())),
        }
    }
    // 反向校验：非法 source 必须清晰报错（而不是静默返回空），避免 UI 传错前缀时无从排查
    let bad = app.douban_explore("movie_hot_gaia".to_string(), 0).await;
    checks.push(Check::new(
        "豆瓣分页(非法源报错)",
        if bad.is_err() { Status::Pass } else { Status::Warn },
        match &bad { Err(e) => format!("{:#}", e), Ok(_) => "非法 source 竟然成功了".to_string() },
        0,
    ));

    // ── 9. 收藏 增/查/删 ─────────────────────────────────────
    let fav = Favorite {
        media_id: "smoke_1".into(),
        source_key: "hongniu".into(),
        title: "冒烟测试作品".into(),
        poster: None,
        created_at: 1700000000,
    };
    let t = Instant::now();
    let fav_ok = app.add_favorite(&fav).is_ok()
        && app.is_favorite("smoke_1", "hongniu").unwrap_or(false)
        && app.list_favorites().map(|v| !v.is_empty()).unwrap_or(false)
        && app.remove_favorite("smoke_1", "hongniu").is_ok();
    checks.push(Check::new(
        "收藏 增/查/删",
        if fav_ok { Status::Pass } else { Status::Fail },
        "收藏写入→判断→列表→删除全链路",
        t.elapsed().as_millis(),
    ));

    // ── 10. 播放记录 增/查/删 ────────────────────────────────
    let rec = PlayRecord {
        media_id: "smoke_1".into(),
        source_key: "hongniu".into(),
        title: "冒烟测试作品".into(),
        poster: None,
        episode_label: "第1集".into(),
        position_ms: 120000,
        duration_ms: 2700000,
        updated_at: 1700000000,
    };
    let t = Instant::now();
    let rec_ok = app.save_play_record(&rec).is_ok()
        && app.get_play_record("smoke_1", "hongniu").ok().flatten().is_some()
        && app.list_play_records(10).map(|v| !v.is_empty()).unwrap_or(false)
        && app.delete_play_record("smoke_1", "hongniu").is_ok();
    checks.push(Check::new(
        "播放记录 增/查/删",
        if rec_ok { Status::Pass } else { Status::Fail },
        "记录写入→读取→列表→删除全链路",
        t.elapsed().as_millis(),
    ));

    // ── 11. 设置读写 ─────────────────────────────────────────
    let t = Instant::now();
    let set_ok = app.set_setting("smoke_key", "smoke_val").is_ok()
        && app.get_setting("smoke_key").ok().flatten().as_deref() == Some("smoke_val");
    checks.push(Check::new(
        "设置读写",
        if set_ok { Status::Pass } else { Status::Fail },
        "set→get 一致性",
        t.elapsed().as_millis(),
    ));

    // ── 12. 缓存统计与清理 ───────────────────────────────────
    let t = Instant::now();
    let stat = app.cache_stat().ok();
    let clear_ok = app.cache_clear().is_ok();
    let stat_desc = stat.map(|s| format!("{} 项 / {} 字节 / TTL {}min", s.entries, s.bytes, s.ttl_minutes))
        .unwrap_or_else(|| "无统计".into());
    checks.push(Check::new(
        "缓存统计/清理",
        if clear_ok { Status::Pass } else { Status::Fail },
        stat_desc,
        t.elapsed().as_millis(),
    ));

    // ── 13. 源健康快照 ───────────────────────────────────────
    let health = app.registry.health_snapshot();
    let healthy = health.iter().filter(|h| h.score >= 50.0 && !h.circuit_open).count();
    checks.push(Check::new(
        "源健康快照",
        if healthy > 0 { Status::Pass } else { Status::Warn },
        format!("{}/{} 源健康(≥50分且未熔断)", healthy, health.len()),
        0,
    ));

    // ══════════════ 汇总报告 ══════════════
    println!("\n══════════════════════════════════════════════════════════════");
    println!(" 测试结果汇总");
    println!("══════════════════════════════════════════════════════════════");
    let mut pass = 0; let mut warn = 0; let mut fail = 0;
    for c in &checks {
        let tag = match c.status {
            Status::Pass => { pass += 1; "✓ PASS" }
            Status::Warn => { warn += 1; "! WARN" }
            Status::Fail => { fail += 1; "✗ FAIL" }
        };
        println!("{:<8} {:<20} {:>6}ms  {}", tag, c.name, c.ms, c.detail);
    }
    println!("──────────────────────────────────────────────────────────────");
    println!(" 合计: {} 项 | ✓{} 通过  !{} 警告  ✗{} 失败", checks.len(), pass, warn, fail);
    println!("══════════════════════════════════════════════════════════════");

    if fail > 0 {
        std::process::exit(1);
    }
    Ok(())
}

fn truncate(s: &str, max: usize) -> String {
    let chars: Vec<char> = s.chars().collect();
    if chars.len() <= max { s.to_string() } else { format!("{}…", chars[..max - 1].iter().collect::<String>()) }
}
