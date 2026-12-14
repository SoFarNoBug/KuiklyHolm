# 真机可执行档 · kmp-wgpu-primitives-0.4

- 关联报告：`review-kmp-wgpu-primitives-0.4.md`
- 包名 / 入口：库冒烟 `TextureSampleSample` / `RenderPipelineSample` / `ComputePipelineSample`；Present 粗块既有 Demo（Fullscreen / Model）
- 前置条件：
  - 已装含本波 `libkmp_wgpu_native.so`（arm64，ops **v4**）的 Android Debug
  - H5：已入库本波 ops v4 wasm + glue（`jsMain/resources/kmp-wgpu-native`）
  - 宿主能调到 `TextureSampleSample.runSync()`（Android）或 `runAsync`（H5）
  - iOS / Ohos：他机重编 xcframework / `.so` 后再跑对应步骤
  - 不跑渠道发版

## 步骤

| # | 操作 | 类型 | 期望 |
|---|---|---|---|
| 1 | Android：`TextureSampleSample.runSync()` | assert | `Result.success`；中心近纯红（主路径 B→T）；不 `UnsatisfiedLinkError` |
| 2 | Android：`TextureSampleSample.runWriteTexturePath()` | assert | `Result.success`（host `writeTexture` 回归） |
| 3 | Android：`runFailureBadBytesPerRow()` | assert | `Result.success`（encode 期拒非 256 对齐） |
| 4 | Android：`runFailureMissingCopyDst()` | assert | `Result.success`（缺 COPY_DST 被拒）；**进程不崩** |
| 5 | Android：`runFailureMissingBinding()` + `runFailureBadFormat()` | assert | 仍为 `Result.success`（故意失败被拒） |
| 6 | Android：`RenderPipelineSample.runSync()` + `ComputePipelineSample.runSync()` | assert | 仍成功（ops v4 未拆旧 Sample） |
| 7 | Android：Fullscreen / Model Present 进页 tick 数秒 | assert | 画面正常；无 native abort |
| 8 | H5：换本波 wasm 后 `TextureSampleSample.runAsync` | assert | onDone success；中心红断言过 |
| 9 | iOS：他机重编后链新库，跑 #1 等价 | assert | 链接过；采样断言过 |
| 10 | Ohos：他机重编后跑 #1 等价 | assert | 不缺 C 符号；断言过 |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 本轮勾选

| # | 结果 | 备注 |
|---|---|---|
| 1–7 | 未跑 | Android so 已入库；本机 Gradle Android+JS 编译通过 |
| 8 | 未跑 | wasm/glue 已入库；联调未跑 |
| 9–10 | 未跑 | 他机重编 |

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| B→T 主路径像素断言 | #1 #8 |
| writeTexture 次入口回归 | #2 |
| 坏 bytesPerRow / 缺 COPY_DST（含是否崩进程） | #3 #4 |
| 既有故意失败未回归 | #5 |
| ops v4 未拆 P1/P2 Sample | #6 |
| Present 粗块未因 v4 崩 | #7 |
| H5 产物与 Kotlin ABI 对齐 | #8 |
| iOS / Ohos 他机产物 | #9 #10 |
