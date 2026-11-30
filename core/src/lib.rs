//! MoonTV Core —— 影视聚合应用的共享核心
//!
//! 强类型解析 / 并发搜索聚合 / 源健康度调度 / 下载引擎 / SQLite 存储。
//! 编译产物通过 UniFFI 暴露给 Android (Kotlin)，同一套逻辑也可编译到 CLI。

pub mod api;
pub mod douban;
pub mod hls;
pub mod ffi;
pub mod download;
pub mod model;
pub mod parser;
pub mod search;
pub mod source;
pub mod storage;

uniffi::setup_scaffolding!();
