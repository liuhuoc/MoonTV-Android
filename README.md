# MoonTV（Android）— 从零设计的实现

按"Rust 共享核心 + 平台原生播放器 + Jetpack Compose UI"架构实现的 Android 版影视聚合播放器。

## 架构

```
┌─────────────────────────────────────────┐
│  UI 层: Jetpack Compose                 │
│  首页 / 分类 / 搜索 / 片库 / 设置 / 播放   │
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
| 发现页 | ✅ 完成 | `discover(category,page)` 按分类分页聚合 + `categories()` 分类列表 |
| 健康度调度 | ✅ 完成 | 成功率评分、连续失败 3 次熔断 5 分钟、全熔断兜底 |
| SQLite 存储 | ✅ 完成 | 记录/收藏/设置/源配置/下载任务统一持久化 |
| 下载引擎 | ✅ 完成 | m3u8 分片解析、并发 6 路、断点续传、进度回调 |
| UniFFI 桥接 | ✅ 完成 | Kotlin 可直接调用 `MoonTvClient` 全部方法 |
| CLI 验证 | ✅ 完成 | 命令行端到端验证核心逻辑 |
| Android UI | ✅ 完成 | 底部导航 5 页（首页推荐/分类/搜索/片库/设置）+ 详情/播放/下载，Media3 |
| 首页推荐 | ✅ 完成 | 焦点轮播图 + 分类快捷入口 + 多排分类推荐流 |
| 分类浏览 | ✅ 完成 | 分类切换 + 分页加载 + 海报网格 |
| 收藏与历史 | ✅ 完成 | 收藏/观看历史 Tab、删除、观看进度条、清空 |
| 下载管理 | ✅ 完成 | 状态筛选、开始/取消/删除、进度与流量详情 |
| 设置中心 | ✅ 完成 | 视频源开关、解码方式、片头片尾跳过、智能跳广告、倍速、自动横屏 |
| 播放器增强 | ✅ 完成 | 横竖屏切换、片头片尾自动跳过、智能跳广告、硬软解切换、倍速、进度续播、选集、备用线路自动切换 |
| 明暗主题 | ✅ 完成 | 日/夜双主题全局切换，持久化，状态栏联动 |
| 应用图标 | ✅ 完成 | 自绘自适应图标（月牙+星芒+胶片），废弃系统默认星形图标 |
| CI 打包 | ✅ 完成 | Actions 全自动签名正式包，tag 触发自动发布 Release |

## 已知限制

- 下载引擎支持标准 m3u8（含 master playlist），暂不支持 AES-128 加密分片
- 播放地址的防盗链处理通过自动提取源站域名作 Referer，个别特殊源可能需手动配置
- Android 层代码未在沙箱中编译（无 SDK），首次本地构建可能需要微调 Compose/UniFFI 版本


## 六、视频源配置

首次启动自动写入原 MoonTV 项目的 10 个真实源（8 启用 + 2 备用），无需手动导入：

| 源 | 状态 | 源 | 状态 |
|---|---|---|---|
| 红牛资源 / 非凡资源 / 360资源 | 启用 | 电影天堂 / 暴风资源 / 非凡影视 | 启用 |
| 淘片资源 / iQiyi资源 | 启用 | 量子资源 / 非凡备用 | 备用（设置页可启用） |

源配置存 SQLite，可在设置页开关，健康度调度自动降权/熔断失效源。
配置文件模板见 `config.example.json`（CLI 用 `--config` 加载）。

## 七、包体积优化

正式包较最初的 42MB 大幅瘦身，措施：

| 措施 | 收益 |
|---|---|
| 只保留 arm64-v8a ABI（覆盖 99% 在用设备） | .so 体积砍掉 2/3 |
| Rust release profile：`opt-level=z` + fat LTO + panic=abort + strip | 单个 .so 从 132MB(debug) → 5.2MB |
| tokio 按需启用 feature，移除 full | 减少 Rust 依赖体积 |
| 移除未使用的 `material-icons-extended` 与 `media3-session` | 去掉数千无用图标资源 |
| Gradle `minifyEnabled` + `shrinkResources` + 中文资源过滤 | dex 与 resources 进一步收缩 |
| JNA/UniFFI  proguard keep 规则 | 保证混淆后 native 绑定仍可用 |

## 八、正式签名与 GitHub Actions

`.github/workflows/build-apk.yml`：推送 main/master 或 `v*` tag 自动构建**正式签名 Release APK**（R8 混淆 + 资源收缩）。

**签名密钥**：SHA-256 RSA 2048，有效期至 2054 年。密钥以 `KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` /
`KEY_ALIAS` / `KEY_PASSWORD` 四个 Actions Secrets 管理。手动触发时也可用同名 workflow inputs 临时注入。

**下载 APK**：
- 稳定版：https://github.com/liuhuoc/MoonTV-Android/releases
  - v0.1.0（旧 debug 包）：https://github.com/liuhuoc/MoonTV-Android/releases/download/v0.1.0/MoonTV-Lumen-debug.apk
  - v0.2.0（正式签名包·首版）：https://github.com/liuhuoc/MoonTV-Android/releases/tag/v0.2.0
  - v0.3.0（功能大版本：首页/分类/片库/设置/播放器增强/双主题/新图标）：见 Releases
- 每次构建：Actions 对应 run 的 artifact「MoonTV-Lumen-APK」

**发布新版本**：
```bash
git tag v0.3.0 && git push origin v0.3.0
```
（UniFFI Kotlin 绑定已提交在 `android/app/src/main/java/com/moontv/core/`，
仅当 Rust FFI 接口变更时才需重新生成。）

> 四个签名 Secret 已配置到仓库（KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD），
> tag 触发即可全自动签名发布，无需手动注入参数。已用无参数构建验证签名链路通过。
