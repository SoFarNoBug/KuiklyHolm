# 真机可执行档 · kmp-wgpu-primitives-0.5

- 关联报告：`review-kmp-wgpu-primitives-0.5.md`
- 包名 / 入口：库冒烟 `FinePresentSample`；Present 粗块 `FullscreenPass`；回归 `TextureSampleSample` / `RenderPipelineSample`
- 前置条件：
  - 已装含本波 `libkmp_wgpu_native.so`（arm64，含 Session Fine Present ABI）的 Android Debug
  - H5：已入库本波 wasm + glue（`jsMain/resources/kmp-wgpu-native`，含 `getCurrentTexture` / `present` / `submitOps`）
  - 宿主能拿到活 `GpuSurface`（`AndroidSurfaces.create` / `JsSurfaces.create`）并调 `FinePresentSample.run(gpu)`
  - iOS / Ohos：他机重编 xcframework / `.so`（`include`/`ohpm` 头已含新符号；`dist/ios` 旧头勿当真源）后再跑
  - 不跑渠道发版

## 步骤

| # | 操作 | 类型 | 期望 |
|---|---|---|---|
| 1 | Android：新建 Fullscreen `GpuSurface`，`FinePresentSample.run(gpu)` | assert | `Result.success`；屏上见蓝清屏一帧；不 `UnsatisfiedLinkError` / native abort |
| 2 | 接 #1：同 Session 再 `FullscreenPass.tick`（未 reset） | assert | tick 返回 false / 失败；进程不崩（互斥） |
| 3 | 接 #2：`resetDriveMode()` 后再 `tick` | assert | tick 成功（可切换） |
| 4 | 接 #3：同 Session 再 `getCurrentTexture`（未 reset） | assert | 失败（Sugar 锁）；进程不崩 |
| 5 | 接 #4：`resetDriveMode()` 后再 Fine 一帧 | assert | 成功；可再 Fine |
| 6 | Android：独立新 Session 只跑 Fullscreen 糖数秒 | assert | 回归绿；无 abort |
| 7 | Android：`TextureSampleSample.runSync()` + `RenderPipelineSample.runSync()` | assert | 离屏细 API 未回归 |
| 8 | H5：换本波 wasm 后跑 FinePresentSample 或四步+reset | assert | 清屏/成功；含 `resetDriveMode` glue |
| 9 | iOS：他机重编后链新库，跑 #1–5 等价 | assert | 链接过；互斥+reset 同 Android |
| 10 | Ohos：他机重编后跑 #1–5 等价 | assert | 不缺 C 符号；互斥+reset 同 |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 本轮勾选

| # | 结果 | 备注 |
|---|---|---|
| 1–7 | 未跑 | Android so 入库后勾 |
| 8 | 未跑 | wasm/glue 入库后勾 |
| 9–10 | 未跑 | 他机重编 |

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| Fine Present 清屏上屏 | #1 #8 |
| Fine 后 tick 互斥 | #2 |
| reset 后可切糖 | #3 |
| Sugar 后 Fine 互斥 + reset 再 Fine | #4 #5 |
| Fullscreen 单独 Session 回归 | #6 |
| 离屏细 API 未因 Present ABI 回归 | #7 |
| H5 产物与 Kotlin ABI | #8 |
| iOS / Ohos 他机产物 | #9 #10 |
