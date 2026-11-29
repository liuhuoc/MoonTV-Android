//! MoonTV Core 命令行验证入口
//!
//! 用来在写 UI 之前验证核心逻辑：解析、聚合、去重、健康度、存储。

use std::path::PathBuf;

use anyhow::Result;
use clap::{Parser, Subcommand};
use moontv_core::api::MoonTV;
use moontv_core::download::PrintListener;

#[derive(Parser)]
#[command(name = "moontv-cli", about = "MoonTV Core 验证工具")]
struct Cli {
    /// 源配置文件（JSON 数组，格式见 config.example.json）
    #[arg(long, default_value = "config.example.json")]
    config: PathBuf,

    /// SQLite 数据库路径
    #[arg(long, default_value = "/tmp/moontv-cli/moontv.db")]
    db: PathBuf,

    #[command(subcommand)]
    command: Commands,
}

#[derive(Subcommand)]
enum Commands {
    /// 搜索并聚合所有源
    Search {
        keyword: String,
        /// 单源超时秒数
        #[arg(long, default_value = "10")]
        timeout: u64,
    },
    /// 查看作品详情与播放线路
    Detail { site: String, id: String },
    /// 列出已配置源及其健康状态
    Sources,
    /// 查看播放记录
    Records {
        #[arg(short, long, default_value = "10")]
        limit: u32,
    },
    /// 查看收藏
    Favorites,
    /// 下载 m3u8 到本地（验证下载引擎）
    Download {
        url: String,
        #[arg(default_value = "测试视频")]
        title: String,
    },
}

#[tokio::main]
async fn main() -> Result<()> {
    let cli = Cli::parse();
    let download_dir = cli.db.parent().unwrap().join("downloads");
    let app = MoonTV::new(&cli.db, &download_dir)?;

    if cli.config.exists() {
        let n = app.load_sources_from_json(&cli.config)?;
        println!("✓ 已从 {} 加载 {} 个源\n", cli.config.display(), n);
    } else {
        println!("! 配置文件 {} 不存在，使用库中已保存的源\n", cli.config.display());
    }

    match cli.command {
        Commands::Sources => {
            println!("{:<12} {:<16} {:>6} {:>8} {:>8} {}",
                "KEY", "名称", "分数", "成功", "失败", "状态");
            println!("{}", "-".repeat(70));
            for s in app.registry.health_snapshot() {
                println!("{:<12} {:<16} {:>6.0} {:>8} {:>8} {}",
                    s.key, s.name, s.score, s.success, s.failures,
                    if s.circuit_open { "熔断中" } else { "正常" });
            }
        }
        Commands::Search { keyword, timeout } => {
            println!("🔍 搜索「{}」(单源超时 {}s)...\n", keyword, timeout);
            let outcome = app.search.search(&keyword).await;
            println!("耗时 {}ms，聚合 {} 条，来自 {} 个源\n",
                outcome.elapsed_ms, outcome.items.len(), outcome.sources.len());

            println!("{:<4} {:<32} {:<8} {:<16} {:<14} {}",
                "#", "标题", "年份", "备注", "来源", "其他源");
            println!("{}", "-".repeat(100));
            for (i, item) in outcome.items.iter().enumerate().take(30) {
                println!("{:<4} {:<32} {:<8} {:<16} {:<14} {}",
                    i + 1,
                    truncate(&item.title, 30),
                    item.year.as_deref().unwrap_or("-"),
                    truncate(item.remarks.as_deref().unwrap_or("-"), 14),
                    truncate(&item.source_name, 12),
                    item.also_on.join(","),
                );
            }

            println!("\n各源状态:");
            for s in &outcome.sources {
                match s.success {
                    true => println!("  ✓ {:<14} {} 条 ({}ms)", s.source_name, s.item_count, s.elapsed_ms),
                    false => println!("  ✗ {:<14} {} ({}ms)", s.source_name,
                        s.error.as_deref().unwrap_or("未知错误"), s.elapsed_ms),
                }
            }
        }
        Commands::Detail { site, id } => {
            println!("📄 获取详情 site={} id={}...\n", site, id);
            let detail = app.get_detail(&site, &id).await?;
            println!("标题: {}", detail.title);
            println!("年份: {}", detail.year.as_deref().unwrap_or("-"));
            println!("简介: {}", detail.description.as_deref().unwrap_or("-"));
            println!("线路数: {}", detail.play_lines.len());
            for (li, line) in detail.play_lines.iter().enumerate() {
                println!("\n  [{}] {} — {} 集", li, line.name, line.episodes.len());
                for (ei, ep) in line.episodes.iter().take(5).enumerate() {
                    println!("    {}. {}  {}", ei, ep.label, ep.url);
                }
                if line.episodes.len() > 5 {
                    println!("    ... 还有 {} 集", line.episodes.len() - 5);
                }
            }
            if let Some(playback) = app.resolve_playback(&detail, 0, 0).ok() {
                println!("\n▶️  第1集播放描述:");
                println!("  URL: {}", playback.url);
                println!("  Headers: {:?}", playback.headers);
                println!("  备用线路: {} 个", playback.backups.len());
            }
        }
        Commands::Records { limit } => {
            let records = app.list_play_records(limit)?;
            if records.is_empty() {
                println!("（暂无播放记录）");
            }
            for r in records {
                println!("{} | {} | {} | {:.1}% | {}",
                    r.title, r.episode_label, r.source_key,
                    if r.duration_ms > 0 {
                        r.position_ms as f64 / r.duration_ms as f64 * 100.0
                    } else { 0.0 },
                    chrono::DateTime::from_timestamp(r.updated_at, 0)
                        .map(|t| t.format("%m-%d %H:%M").to_string())
                        .unwrap_or_default());
            }
        }
        Commands::Favorites => {
            let favorites = app.list_favorites()?;
            if favorites.is_empty() {
                println!("（暂无收藏）");
            }
            for f in favorites {
                println!("{} | {}", f.title, f.source_key);
            }
        }
        Commands::Download { url, title } => {
            println!("⬇️  下载测试: {}\n", title);
            let listener = Box::new(PrintListener);
            app.download.set_listener(listener).await;
            let id = app.download.create_task(&title, "第1集", &url)?;
            match app.download.start_task(&id).await {
                Ok(path) => println!("\n✓ 下载完成: {}", path.display()),
                Err(e) => println!("\n✗ 下载失败: {:#}", e),
            }
        }
    }
    Ok(())
}

fn truncate(s: &str, max: usize) -> String {
    let chars: Vec<char> = s.chars().collect();
    if chars.len() <= max {
        s.to_string()
    } else {
        format!("{}…", chars[..max - 1].iter().collect::<String>())
    }
}
