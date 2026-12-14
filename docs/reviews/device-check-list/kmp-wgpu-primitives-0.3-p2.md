# 真机可执行档 · kmp-wgpu-primitives-0.3-p2

- 关联报告：`review-kmp-wgpu-primitives-0.3-p2.md` · r2
- 包名 / 入口：库冒烟 `RenderPipelineSample` / `ComputePipelineSample`；Present 粗块既有 Demo（Fullscreen / Model）
- 前置条件：
  - 已装含本波 `libkmp_wgpu_native.so`（arm64）的 Android Debug，或 H5 已换本波 wasm + glue
  - 宿主能调到 `RenderPipelineSample.runSync()`（Android）或 `runAsync`（H5）
  - iOS / Ohos：他机重编 xcframework / `.so` 后再跑 #5–#6（本波仅头文件同步）
  - 不跑渠道发版

## 步骤

| # | 操作 | 类型 | 期望 |
|---|---|---|---|
| 1 | Android：`RenderPipelineSample.runSync()` | assert | `Result.success`；不 `UnsatisfiedLinkError`；中心像素非纯黑 |
| 2 | Android：`RenderPipelineSample.runFailurePath()` | assert | `Result.success`（非法 format 被拒） |
| 3 | Android：`ComputePipelineSample.runSync()` | assert | 仍成功（ops v2 未拆 compute） |
| 4 | Android：既有 Fullscreen / Model Present 进页 tick 数秒 | assert | 画面正常；无 native abort |
| 5 | H5：`RenderPipelineSample.runAsync`（WebGPU 可用机） | assert | onDone success；中心像素断言过 |
| 6 | iOS：他机重编后链新库，跑 #1 等价同步冒烟 | assert | 链接过；三角断言过 |
| 7 | Ohos：他机重编后跑 #1 等价 | assert | 不缺 C 符号；断言过 |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 本轮勾选

| # | 结果 | 备注 |
|---|---|---|
| 1–4 | 未跑 | Android so 已入库；编译 `:kmp-wgpu:compileDebugKotlinAndroid` 绿 |
| 5 | 未跑 | wasm 已入库 |
| 6–7 | 未跑 | 他机重编 |

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| 离屏索引三角 + mapRead 像素 | #1 #5 |
| 非法 format 失败路径 | #2 |
| ops v2 未回归拆 compute | #3 |
| Present 粗块未因 v2 崩 | #4 |
| iOS / Ohos 他机产物 | #6 #7 |
