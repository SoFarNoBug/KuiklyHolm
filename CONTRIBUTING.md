# 开发者文档 · kuikly-holm

给**维护 / 共建本仓**的开发者。  
路人看根 [README.md](README.md)；接入工程看 [docs/guide.md](docs/guide.md)。

## 文档约定

| 读者 | 文件 |
|---|---|
| 路人 | 根 `README.md` |
| 接入 | `docs/guide.md`（含 `HolmSurface` API 全表 / `onPerf` 语义） |
| 开发者 / 维护 | 本文件 |

与 [kmp-wgpu](https://github.com/SoFarNoBug/kmp-wgpu) 三份文档分工对齐。

## 模块速览

```text
kuikly-holm/
├── holm-core / holm-renderer-* / holm-gltf  # 独立 Maven 坐标（同仓，不拆仓）
├── KuiklyHolmCore/   # umbrella 发布库
├── holmDemo/         # Demo 共享页
├── androidApp / iosApp / h5App / ohosApp
├── CONTEXT.md        # 术语与工程壳
├── README.md         # 路人
├── docs/guide.md     # 接入手册
└── docs/             # product / adr / specs / reviews …
```

## 术语与决策

| 文档 | 用途 |
|---|---|
| [CONTEXT.md](CONTEXT.md) | 领域术语与工程壳 |
| [docs/guide.md](docs/guide.md) | 接入 / API |
| [docs/product/00-context-and-decisions.md](docs/product/00-context-and-decisions.md) | 产品决策 SoT |
| [docs/adr/](docs/adr/) | 难逆转架构决策 |
| [docs/product/phases/](docs/product/phases/) | 阶段节奏（Stage 0 …） |
| [docs/context/file-map.md](docs/context/file-map.md) | 路径地图 |

## Demo 起服（最短）

建议 **JDK 17**（可用 `.tools/jdk-17.0.2`）。

### Android

```bash
./gradlew :androidApp:installDebug
adb shell am start -n com.jlj.kuiklyholmui/.KuiklyRenderActivity
```

完整约定与排障：**[docs/specs/kuikly-dev-android/runbook.md](docs/specs/kuikly-dev-android/runbook.md)**。

### H5（浏览器冒烟）

本仓用**精简 8083 静态服**提供业务包 `nativevue2.js`（**无** Kuikly 官方 whistle）。宿主 webpack 仍在 8080。

前置：JDK 17；`node` 在 PATH。若 `packLocalJsBundleDebug` 因 GitHub 拉 Yarn 超时：先跑 `node static_server/fetch-yarn-ivy.js`（腾讯镜像写入 `%USERPROFILE%\.gradle\caches\manual-yarn\ivy`；根 `build.gradle.kts` 已改用该地址）。

必留：`h5App/webpack.config.d/output.js`（IIFE，防 `h5App.js` UMD 覆盖 `window.com`）；`index.html` **不要**默认同步挂会超时的 libpag CDN。

```bash
# 终端 1：业务 JS 包 + 8083 静态服
./gradlew :holmDemo:packLocalJsBundleDebug
node static_server/serve/index.js

# 终端 2：样例图 + 宿主 webpack（持续跑）
./gradlew :h5App:copyAssetsToWebpackDevServer
./gradlew :h5App:jsBrowserDevelopmentRun
```

打开：`http://localhost:8080/?page_name=home` → Holm 入口。  
改 Demo 后重跑 `packLocalJsBundleDebug` 并重启 8083；改 `webpack.config.d` 后必须重启 webpack；改 `assets` 后重跑 `copyAssetsToWebpackDevServer`。  
改 `KuiklyHolmCore` jsMain 后须 `:h5App:compileDevelopmentExecutableKotlinJs`（或重启 `jsBrowserDevelopmentRun`）；改 **kmp-wgpu** ModelPass / wasm 后重跑 `kmp-wgpu-native/build-wasm.sh` 并同步 `h5App/.../kmp-wgpu-native/`。

| pageName | 角色 |
|---|---|
| `home` | 入口 |
| `holm_dualtrack` | 双轨片元（隧道 / IQ / 海洋…） |
| `holm_model` | 最小 glTF（四端；贴图/MR；Tokyo 等） |

完整拓扑与白屏排障以 runbook 为准：**[docs/specs/kuikly-dev-h5/runbook.md](docs/specs/kuikly-dev-h5/runbook.md)**。

### 其它端

| 端 | 入口 |
|---|---|
| Android 工程约定 | [docs/specs/kuikly-dev-android/](docs/specs/kuikly-dev-android/README.md) |
| 鸿蒙起服 / 排障 | [docs/specs/kuikly-dev-ohos/runbook.md](docs/specs/kuikly-dev-ohos/runbook.md) |
| iOS 起服 / 排障 | [docs/specs/kuikly-dev-ios/runbook.md](docs/specs/kuikly-dev-ios/runbook.md) |

## Model / kmp-wgpu 联调提示

- Model 贴图/MR：产品决策 **ADR 0021**；真机表 [`device-check-list/holm-model-texture-mr.md`](docs/reviews/device-check-list/holm-model-texture-mr.md)（2026-12-02 四端已关）。
- 改 `kmp-wgpu-native` ModelPass（色域 / UV / 贴图）后：**各端分别** `build-android.sh` / `build-ios.sh` / `build-ohos.sh` / `build-wasm.sh`，再拷入 Holm App / `h5App` resources（Gradle **不**编 Rust）。
- ModelPass 色域与 GLES 对齐：surface **优先非 sRGB** + baseColor `Rgba8Unorm`（见 kmp-wgpu CHANGELOG / guide）。

## 审查与真机表

- [docs/reviews/](docs/reviews/README.md)
- 真机勾选：`docs/reviews/device-check-list/`（Model 贴图表见上）

## 发布到 Maven Central / mavenLocal

**同仓**发独立坐标（**不**物理拆仓）。版本默认 `1.0.0-2.31.0`（`MAVEN_VERSION` 可覆盖）：

| 模块 | 坐标 |
|---|---|
| `:holm-core` | `io.github.sofarnobug:holm-core` |
| `:holm-renderer-gl` | `io.github.sofarnobug:holm-renderer-gl` |
| `:holm-renderer-wgpu` | `io.github.sofarnobug:holm-renderer-wgpu` |
| `:holm-gltf` | `io.github.sofarnobug:holm-gltf`（可选） |
| `:KuiklyHolmCore` | `io.github.sofarnobug:KuiklyHolmCore`（umbrella） |

```bash
./publish-maven.sh local                                          # mavenLocal 狗粮（免签）
CENTRAL_USERNAME=… CENTRAL_PASSWORD=… GPG_KEY_PASSWORD=… ./publish-maven.sh   # Central
```

发布面：主 settings（Android AAR + iOS/JS）；鸿蒙 KMP 变体另议。消费方 `mavenCentral()`（或 `mavenLocal()`）+ `implementation(...)`。凭证均走环境变量，**不要**写入仓库。

## 编码规范（AI / 人工）

技能与自检素材在 [docs/skill-references/](docs/skill-references/README.md)；Cursor skills 在 `.cursor/skills/`。
