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

## UI/UX 设计系统：Lumen 2.0「石墨 + 余烬」

从零重新设计，**完全不使用原项目的视觉与资源**（原项目为蓝白亮色 + Tailwind + Lucide 图标 + ArtPlayer 默认 UI）。

- **设计语言**：一个强调色 + 三级中性色。全 App 只有「余烬橙」一种彩色，只出现在可操作项、进度、评分、选中态；
  其余交给 `bg / surface / raised` 三级层次与 1px 极淡分割线，避免上一版金色铺满造成的廉价感。
- **品牌符号**：新月 + 星芒，自绘自适应图标（新月用两段圆弧相减的路径，不依赖背景遮挡）。
- **配色（夜间）**：背景 `#0A0B0D`、卡片 `#131418`、次级块 `#1B1C21`、分割线 `#24252B`、强调 `#F08A5D`；
  **日间**：背景 `#FAF9F6`、卡片纯白、次级块 `#F2F0EB`、强调 `#C25526`。两套共用同一套语义令牌。
- **字体**：中文界面收紧字距（0–0.4sp），靠字重分层，标题不再「散架」。
- **卡片**：2:3 海报、12dp 圆角、无外框，只靠图片与留白分层；评分角标固定在右上角。
- **静态资源**：10+ 个手绘 vector drawable，统一描边，无任何第三方图标库。
- **自绘插画**：空状态「空放映厅」、无海报时的占位，全部用 Compose Canvas 绘制。
- **动效系统**（自研，无 Lottie）：统一节奏 120/240/380ms，页面转场（Tab 淡入、二级页右滑）、
  卡片按压 0.97 缩放、控制层淡入淡出、骨架屏呼吸，全部走同一条减速曲线。
- **触感**：Tab 切换、设置项选择接入系统轻触反馈（小米 X 轴线性马达手感明显），可在设置里关闭。
- **播放器**：完全自绘控制层，底部一条控制栏（进度 / 倍速 / 选集 / 播放设置 / 横屏），
  设置面板全中文，片头片尾按影片单独记忆，不再使用 Media3 默认控制器与悬浮按钮。

## 目录结构

```
MoonTV/
├── core/                     # Rust Core（可独立编译验证）
│   ├── src/
│   │   ├── model.rs          # 强类型数据契约
│   │   ├── parser.rs         # CMS V10 解析（容错脏数据）
│   │   ├── source.rs         # 源注册表 + 健康度熔断
│   │   ├── search.rs         # 并发搜索聚合 + 去重 + 分类映射
│   │   ├── douban.rs         # 豆瓣榜单抓取（首页推荐）
│   │   ├── hls.rs            # m3u8 分片分析（片头广告识别）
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
| 分类发现 | ✅ 完成 | 分类名 → 各源 type_id 映射，跨源聚合；传中文名当 type_id 的旧 bug 已修 |
| 豆瓣首页 | ✅ 完成 | 热门电影/剧集/综艺/动漫四榜单，串行限速抓取，点击回落到聚合搜索 |
| 本地缓存 | ✅ 完成 | SQLite `response_cache`：发现页 10 分钟、分类表 1 天、豆瓣可配置（默认 60 分钟），失败退回过期缓存 |
| 健康度调度 | ✅ 完成 | 成功率评分、连续失败 3 次熔断 5 分钟、全熔断兜底 |
| SQLite 存储 | ✅ 完成 | 记录/收藏/设置/源配置/下载任务/响应缓存统一持久化 |
| 下载引擎 | ✅ 完成 | m3u8 分片解析、并发 6 路、断点续传、进度回调 |
| UniFFI 桥接 | ✅ 完成 | Kotlin 可直接调用 `MoonTvClient` 全部方法 |
| CLI 验证 | ✅ 完成 | 命令行端到端验证核心逻辑 |
| Android UI | ✅ 完成 | 底部导航 5 页（首页/分类/搜索/片库/设置）+ 详情/播放/下载，Media3 |
| 首页推荐 | ✅ 完成 | 豆瓣榜单多排 + 继续观看 + 搜索入口 + 手动刷新 |
| 分类浏览 | ✅ 重做 | 参照原版：电影/剧集/综艺/动漫四个栏目 + 榜单二级筛选 + 无限滚动；数据走豆瓣榜单，带海报评分年份 |
| 收藏与历史 | ✅ 完成 | 片库默认进入「观看历史」，可看到每部剧进度、单条删除、一键清空 |
| 下载管理 | ✅ 完成 | 状态筛选、开始/取消/删除、进度与流量详情、独立入口可返回 |
| 设置中心 | ✅ 完成 | 主题三态、解码、倍速、自动横屏/下一集、跳广告、缓存时长与清理、源启停与健康度、下载并发/线程 |
| 播放器 | ✅ 重做 | 自绘进度条（整条可拖、无死区、缓冲进度、拖动时间气泡）、中央大按钮、双击水波纹、缓冲态、沉浸式、手势、倍速、选集、全中文播放设置 |
| 智能跳广告 | ✅ 重做 | Rust 解析 m3u8：CUE-OUT/CUE-IN 标记 → 断点 → 极短切片聚簇三级识别，只跳真实边界并缓存 6 小时；识别不到不乱跳 |
| 跨源换源 | ✅ 新增 | 详情页聚合搜索同名片源，一键切到其他源的详情继续看 |
| 小米适配 | ✅ 完成 | edge-to-edge、导航栏透明且关闭系统对比度遮罩、挖孔 shortEdges、播放页隐藏手势小横条、退出恢复亮度 |
| 明暗主题 | ✅ 完成 | 跟随系统/浅色/深色三态，全页面跟随（含搜索页），状态栏联动 |
| 应用图标 | ✅ 完成 | 自绘自适应图标（月牙+星芒+胶片） |
| CI 打包 | ✅ 完成 | Actions 全自动签名正式包，tag 触发自动发布 Release |

## 已知限制

- 豆瓣榜单是第三方非公开接口，可能限流；已做串行限速 + 过期缓存兜底
- 聚合源的可用性由源站决定，搜索页空结果里有「源站诊断」，能直接看到每个源的耗时与错误原文
- 「智能跳过广告」依赖 m3u8 中的拼接信号（标记/断点/切片节奏）；直链 mp4 或无信号的源无法识别，此时不会跳，避免误切正片
- 下载引擎支持标准 m3u8（含 master playlist），暂不支持 AES-128 加密分片
- 播放地址的防盗链处理通过自动提取源站域名作 Referer，个别特殊源可能需手动配置


## 六、视频源配置

首次启动自动写入 10 个聚合源（5 启用 + 5 备用），无需手动导入：

| 源 | 状态 | 源 | 状态 |
|---|---|---|---|
| 红牛资源 / 暴风资源(apibfzy) / 360资源 | 启用 | 非凡影视(api.ffzyapi) / 淘片资源 | 启用 |
| 非凡资源(cj) / 量子资源 / iQiyi资源 | 备用 | 暴风备用(bfzyapi) / 电影天堂 | 备用 |

> 2026-12-11 实测：原配置里 8 个启用源有 5 个已失效（超时/连不上），
> 已换成实测可用的 5 个源并重新排序，失效源降为默认关闭的备用。
> 内置源表带版本号（`sources_schema_version`），**老用户升级 APK 后会自动刷新源表**，
> 不用手动清数据；用户自己添加的自定义源会被保留。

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
  - v0.3.0（首页/分类/片库/设置/播放器增强/双主题/新图标）：见 Releases
  - v0.4.0（豆瓣首页推荐 + 本地缓存 + 分类修正 + 播放历史 + 设置扩充 + 播放器重做）：见 Releases
  - v0.5.0（小米 14 Pro 适配 + 沉浸式 + 播放手势 + 真·广告识别 + 跨源换源 + Lumen 2.0 视觉重做）：见 Releases
  - v0.6.1（移除会员平台跳转，回归纯应用内闭环）：见 Releases
  - v0.7.0（搜索容错 + 源站诊断 + 豆瓣图床防盗链修复 + 分类页重做 + 播放器进度条重做）：见 Releases
  - v0.7.2（搜索秒开·失效源刷新·HLS片头识别修复·去重合并同年份重复·慢源降权）：见 Releases
- 每次构建：Actions 对应 run 的 artifact「MoonTV-Lumen-APK」

**发布新版本**：
```bash
git tag v0.5.0 && git push origin v0.5.0
```
（UniFFI Kotlin 绑定已提交在 `android/app/src/main/java/com/moontv/core/`，
仅当 Rust FFI 接口变更时才需重新生成。）

> 四个签名 Secret 已配置到仓库（KEYSTORE_BASE64 / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD），
> tag 触发即可全自动签名发布，无需手动注入参数。已用无参数构建验证签名链路通过。
