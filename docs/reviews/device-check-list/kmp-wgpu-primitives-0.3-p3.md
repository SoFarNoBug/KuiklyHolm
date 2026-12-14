# 真机可执行档 · kmp-wgpu-primitives-0.3-p3

- 关联报告：`review-kmp-wgpu-primitives-0.3-p3.md`
- 包名 / 入口：库冒烟 `TextureSampleSample` / `RenderPipelineSample` / `ComputePipelineSample`；Present 粗块既有 Demo（Fullscreen / Model）
- 前置条件：
  - 已装含本波 `libkmp_wgpu_native.so`（arm64）的 Android Debug
  - H5：已入库本波 ops v3 wasm + glue（`jsMain/resources/kmp-wgpu-native`）
  - 宿主能调到 `TextureSampleSample.runSync()`（Android）或 `runAsync`（H5）
  - iOS / Ohos：他机重编 xcframework / `.so` 后再跑 #6–#7（本波仅头文件 + Kotlin actual）
  - 不跑渠道发版

## 步骤

| # | 操作 | 类型 | 期望 |
|---|---|---|---|
| 1 | Android：`TextureSampleSample.runSync()` | assert | `Result.success`；中心像素近纯红；不 `UnsatisfiedLinkError` |
| 2 | Android：`TextureSampleSample.runFailureMissingBinding()` | assert | `Result.success`（缺 TEXTURE_BINDING 被拒） |
| 3 | Android：`TextureSampleSample.runFailureBadFormat()` | assert | `Result.success`（format=99 被拒） |
| 4 | Android：`RenderPipelineSample.runSync()` + `ComputePipelineSample.runSync()` | assert | 仍成功（ops v3 / 嵌套 BGL 未拆旧 Sample） |
| 5 | Android：Fullscreen / Model Present 进页 tick 数秒 | assert | 画面正常；无 native abort |
| 6 | H5：换本波 wasm 后 `TextureSampleSample.runAsync` | assert | onDone success；中心红断言过 |
| 7 | iOS：他机重编后链新库，跑 #1 等价同步冒烟 | assert | 链接过；采样断言过 |
| 8 | Ohos：他机重编后跑 #1 等价 | assert | 不缺 C 符号；断言过 |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 本轮勾选

| # | 结果 | 备注 |
|---|---|---|
| 1–5 | 未跑 | Android so 已入库；本机 Gradle/JBR 编译未闭环 |
| 6 | 未跑 | wasm/glue 已入库；联调未跑 |
| 7–8 | 未跑 | 他机重编 |

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| writeTexture + Sampler 离屏采样像素 | #1 #6 |
| 故意失败（缺 binding / 坏 format） | #2 #3 |
| ops v3 + 嵌套 BGL 未回归拆 P1/P2 | #4 |
| Present 粗块未因 v3 崩 | #5 |
| H5 产物与 Kotlin ABI 对齐 | #6 |
| iOS / Ohos 他机产物 | #7 #8 |
