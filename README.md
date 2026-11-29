# MoonTV（Android）— 从零设计的实现

按"Rust 共享核心 + 平台原生播放器 + Jetpack Compose UI"架构实现的 Android 版影视聚合播放器。

## 架构

```
┌─────────────────────────────────────────┐
│  UI 层: Jetpack Compose                 │
│  搜索 / 详情 / 播放 / 下载 / 记录         │
└──────────────┬──────────────────────────┘
               │ UniFFI 生成的 Kotlin API
┌──────────────▼──────────────────────────┐
│  Rust Core (core/)                      │
│  parser   强类型解析，脏数据在此拦截      │
│  search   并发 fan-out + 去重 + 健康度    │
│  download m3u8 分片并发 + 断点续传        │
│  storage  SQLite 统一持久化             │
│  ffi      UniFFI 导出层                 │
└──────────────┬──────────────────────────┘
               │ PlaybackInfo { url, headers, backups }
┌──────────────▼──────────────────────────┐
│  播放器: Media3 (ExoPlayer) + HLS        │
└─────────────────────────────────────────┘
```

## UI/UX 设计系统：Lumen 流光影院

从零重新设计，**完全不使用原项目的视觉与资源**（原项目为蓝白亮色 + Tailwind + Lucide 图标 + ArtPlayer 默认 UI）。

- **设计语言**：月光穿透胶片。深靛夜幕打底，月光金为主强调，冷月蓝为辅。
- **品牌符号**：新月 + 星芒，自绘矢量（`ic_lumen_moon_logo.xml`），带缓慢公转的月相轨道。
- **配色**：夜幕 `#0B0E14`、层面 `#171C27`、月光金 `#E8C87A`、冷月蓝 `#7B9FE8`、放映光渐变金→橙。
- **静态资源**：5 个手绘 vector drawable（搜索/下载/播放/返回/品牌），统一 1.6px 描边，无任何第三方图标库。
- **自绘插画**：空状态「空放映厅」、无海报时的月相占位，全部用 Compose Canvas 绘制，无图片资源依赖。
- **动效系统**（自研，无 Lottie）：
  - `MoonPhaseLoading` — 月相盈亏 + 轨道公转加载动画
  - `ShimmerBar` — 金/蓝流光进度条
  - `Reveal` — 列表项错落浮现（每项延迟 40ms）
  - 搜索页顶部环境光晕、影院式沉浸详情头图渐变蒙层
- **排版**：标题紧凑有力（海报感），辅助文字宽字距（影院胶囊标签感）。

## 目录结构

```
MoonTV/
├── core/                     # Rust Core（可独立编译验证）
│   ├── src/
│   │   ├── model.rs          # 强类型数据契约
│   │   ├── parser.rs         # CMS V10 解析（容错脏数据）
│   │   ├── source.rs         # 源注册表 + 健康度熔断
│   │   ├── search.rs         # 并发搜索聚合 + 去重
│   │   ├── download.rs       # m3u8 下载引擎
│   │   ├── storage.rs        # SQLite 存储
│   │   ├── api.rs            # 统一门面
│   │   ├── ffi.rs            # UniFFI 导出
│   │   └── bin/cli.rs        # 命令行验证入口
│   └── uniffi.toml
├── android/                  # Android App
│   └── app/src/main/java/com/moontv/app/
│       ├── MainActivity.kt
│       ├── core/AppContainer.kt
│       └── ui/
│           ├── search/     # 影院式搜索（月相加载、错落结果卡）
│           ├── detail/     # 沉浸详情（渐变头图、线路切换、选集网格）
│           ├── player/     # Media3 播放页
│           ├── download/   # 流光进度下载管理
│           ├── navigation/ # 页面路由
│           └── theme/      # Lumen 设计系统（配色/字体/自绘组件/动效）
├── tools/
│   ├── build-rust.sh         # 一键编译 Rust → Android .so + Kotlin 绑定
│   └── mock_server.py        # 本地模拟 CMS V10 源站（验证用）
├── config.example.json       # 源配置示例
└── config.mock.json          # 指向本地 mock 源站的配置
```

## 一、先验证 Rust Core（不需要 Android SDK）

```bash
cd /workspace/MoonTV
cargo test -p moontv-core          # 单元测试：解析、去重、熔断、存储

# 启动 mock 源站（终端1）
python3 tools/mock_server.py

# 用 CLI 验证完整链路（终端2）
cargo run -p moontv-core --bin moontv-cli -- \
  --config config.mock.json \
  --db /tmp/moontv-demo/moontv.db \
  search 庆余年
```

CLI 会打印：各源耗时与成败、聚合去重后的结果、源健康状态。
这就验证了"解析 → 并发聚合 → 去重 → 健康度回写"的完整闭环。

## 二、构建 Android App（需要 Android Studio / SDK）

当前沙箱环境没有 Android SDK，Android 部分需在本地完成：

```bash
# 一次性准备
cargo install cargo-ndk
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android

# 一键编译 Rust 库 + 生成 Kotlin 绑定
./tools/build-rust.sh

# 用 Android Studio 打开 android/ 目录，同步 Gradle 后运行
```

`build-rust.sh` 会：
1. 用 `cargo ndk` 编译出三个 ABI 的 `libmoontv_core.so`
2. 放到 `android/app/src/main/jniLibs/`
3. 用 `uniffi-bindgen` 生成 `com.moontv.core.*` Kotlin 绑定到 `app/src/main/java/`

## 三、接入真实视频源

把 `config.example.json` 中的示例地址替换为真实的 CMS V10 API，然后在设置里加载；
或直接在 Rust Core 层调用 `apply_sources()`。配置格式：

```json
[
  {
    "key": "源唯一标识",
    "name": "显示名称",
    "api": "https://xxx/api.php/provide/vod",
    "enabled": true,
    "priority": 10
  }
]
```

## 当前实现状态

| 模块 | 状态 | 说明 |
|---|---|---|
| 数据模型 | ✅ 完成 | 所有类型带 UniFFI derive，可直接生成 Kotlin |
| CMS V10 解析 | ✅ 完成 | 容错数字/字符串混用、HTML 标签、坏条目、裸数组响应 |
| 搜索聚合 | ✅ 完成 | tokio 并发 fan-out、标题归一化去重、多源合并 |
| 健康度调度 | ✅ 完成 | 成功率评分、连续失败 3 次熔断 5 分钟、全熔断兜底 |
| SQLite 存储 | ✅ 完成 | 记录/收藏/设置/源配置/下载任务统一持久化 |
| 下载引擎 | ✅ 完成 | m3u8 分片解析、并发 6 路、断点续传、进度回调 |
| UniFFI 桥接 | ✅ 完成 | Kotlin 可直接调用 `MoonTvClient` 全部方法 |
| CLI 验证 | ✅ 完成 | 命令行端到端验证核心逻辑 |
| Android UI | ✅ 代码完成 | Lumen 全新设计系统 + Compose 四个页面 + Media3，需本地 SDK 编译 |
| UI/UX 重新设计 | ✅ 完成 | 全新 Lumen 视觉系统、5 个自绘矢量图标、自绘插画、4 套自研动效，未使用原项目任何设计资源 |
| 真机运行 | ⏳ 待验证 | 沙箱无 Android SDK，需本地 Android Studio 构建 |

## 已知限制

- 下载引擎支持标准 m3u8（含 master playlist），暂不支持 AES-128 加密分片
- 播放地址的防盗链处理通过自动提取源站域名作 Referer，个别特殊源可能需手动配置
- Android 层代码未在沙箱中编译（无 SDK），首次本地构建可能需要微调 Compose/UniFFI 版本


## 六、GitHub Actions 自动构建 APK

仓库已配置 `.github/workflows/build-apk.yml`，推送代码到 main/master 会自动：
1. 安装 Android SDK/NDK + Rust Android targets
2. 编译 Rust Core 为 arm64/armv7/x86_64 三个 ABI 的 `.so`
3. Gradle 打包生成 Debug APK
4. 上传为 Actions artifact（保留 30 天）

**下载 APK**：
- 稳定版：Releases 页面 https://github.com/liuhuoc/MoonTV-Android/releases
  - v0.1.0 直接下载：https://github.com/liuhuoc/MoonTV-Android/releases/download/v0.1.0/MoonTV-Lumen-debug.apk
- 每次构建：Actions 页面对应 run 的 artifact「MoonTV-Lumen-APK」

**发布新版本**：打一个 `v*` 格式的 tag 并推送，会自动构建并发布到 Release：
```bash
git tag v0.2.0 && git push origin v0.2.0
```
（UniFFI Kotlin 绑定已提交在 `android/app/src/main/java/com/moontv/core/`，
仅当 Rust FFI 接口变更时才需重新生成。）
