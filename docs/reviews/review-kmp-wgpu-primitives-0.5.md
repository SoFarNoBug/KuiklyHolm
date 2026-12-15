# Review · kmp-wgpu-primitives-0.5

- 结论：有条件通过
- 依据：ADR 0006 / Plan「0.5 P4 Fine Present」；定级 `severity.md`；发现面卡 B（主路径接线）/ 卡 F（Session ABI · drive_mode）
- 日期：2026-12-15
- 范围：`kmp-wgpu` 仓 `feat/wgpu-primitives-0.5`（相对 `bd4d694` / 0.4 tip 的工作区改动）

## P0

无。

## P1

### P1-plan-soft-drift drive_mode 单向锁死 + Model 互斥未落
- 证据：已加 `reset_drive_mode` / `GpuSurface.resetDriveMode`；Sample 验往返；ADR/guide 收窄 Model 为分表
- 处置：**已关**

### P1-doc-drift GpuSurface KDoc 写 ModelPass 同 Session 互斥
- 证据：KDoc/guide/ADR 0006 已改为 Fullscreen 同 Session；Model 分表
- 处置：**已关**

### P1-device-verify 细 Present 上屏 / 互斥 / 糖回归 / 多端产物须真机联调
- 证据：`FinePresentSample` 依赖宿主注入的活 `GpuSurface`；清屏色与 tick 互斥失败仅库内逻辑；Android `.so` + wasm 已入库，iOS/Ohos 他机；`dist/ios/**/kmp_wgpu_native.h` 仍无新 Session 符号
- 缺口：真机是否出蓝清屏、Fine 后再 tick 是否失败且不 abort、先 tick 再 Fine 是否失败、Fullscreen 单独 Session 回归、H5 wasm 四步帧
- 可执行档：[`device-check-list/kmp-wgpu-primitives-0.5.md`](device-check-list/kmp-wgpu-primitives-0.5.md)
- 处置：必修（放行条件）— **未关**

## P2

### P2-present-mark-order `present` 先 `markPresented` 再调 native
- 处置：**已关** — native 成功后再 `markPresented`

### P2-api-widen `SurfaceDevice.platform` / `TextureView`·`CommandEncoder` 构造公开
- 处置：**已关** — `platform` 回 internal；工厂 `presentTextureView` / `presentCommandEncoder`；`SurfaceDevice` Present 方法封装

## 规范候选观察

- [x] Present Session `drive_mode` 互斥若宣称「可切换」，须有 stop/reset→Idle（或文档收窄为「同 Session 单向，切换须 recreate」）｜2026-12-15｜自评：已达标（kmp-wgpu-primitives-0.5 补丁）

## 真机

挂 `P1-device-verify`（**未关**）。可执行档：[`device-check-list/kmp-wgpu-primitives-0.5.md`](device-check-list/kmp-wgpu-primitives-0.5.md)。

## Plan 对齐

符合 ADR 0006 / Plan 主路径：Session 帧 API、ops v4 `submit_ops_on`、Kotlin `FineGpuOwner`、surface 公开面、`FinePresentSample`（清屏+互斥+reset 往返）、`reset_drive_mode`、Android+wasm 重编、configure 仍仅宽高、糖签名未改。Model 收窄为分表（文档/ADR）。剩余：真机未跑；iOS/Ohos 他机。

## changelog

已见 `kmp-wgpu/CHANGELOG.md` Unreleased「0.5 P4」。请码农确认提交前仍在（审核员不代写）。

## 待补桶

无。
