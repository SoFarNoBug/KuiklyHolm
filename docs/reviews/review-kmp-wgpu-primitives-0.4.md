# Review · kmp-wgpu-primitives-0.4

- 结论：有条件通过
- 依据：ADR 0005 / Plan「0.4 P3 B2T」；定级 `severity.md`；发现面卡 B（主路径接线）/ 卡 F（ops ABI 产物）
- 日期：2026-12-14
- 范围：`kmp-wgpu` 仓 `feat/wgpu-primitives-0.4`（相对 `8384db5` / P3 tip 的未提交改动）

## P0

无。

## P1

### P1-device-verify B→T 主路径像素 / 故意失败 / ops v4 回归 / Present / 多端产物须真机联调
- 证据：`TextureSampleSample` 主路径改 writeBuffer→`copyBufferToTexture`；`runFailureMissingCopyDst` 依赖 native submit 对缺 `COPY_DST` 的 validation（代码无法证是否软失败 vs abort）；Android `.so` + wasm 已入库，iOS/Ohos 他机
- 缺口：中心红断言、坏 `bytesPerRow` encode 失败、缺 `COPY_DST` 是否 `Result` 失败而非进程崩、P1/P2 Sample 与 Present 粗块在 ops v4 下是否仍绿
- 可执行档：[`device-check-list/kmp-wgpu-primitives-0.4.md`](device-check-list/kmp-wgpu-primitives-0.4.md)
- 处置：必修（放行条件）— **未关**

## P2

### P2-context-historical CONTEXT 仍写「P3=v3；0.4 升 v4」双句
- 证据：`CONTEXT.md` CommandEncoder 条；实现已 **仅发 v4**
- 影响：读者可能误以为仓内仍双认 v3；行为以代码/ADR 0005 为准
- 处置：**已关** — 收束为「当前 ops version=4 唯一；v3 及更早已废」

## 规范候选观察

- [x] ops / wasm / `.so` 同单入库（本波 Android `.so` + `jsMain`/`npm` wasm 均已改）｜2026-12-14｜自评：已达标（0.4）
- [x] P 里程碑同单挂 `sample/README` 冒烟（本波已改 0.4 节）｜2026-12-14｜自评：已达标（0.4）

## 真机

挂 `P1-device-verify`（**未关**）。可执行档：[`device-check-list/kmp-wgpu-primitives-0.4.md`](device-check-list/kmp-wgpu-primitives-0.4.md)。

## Plan 对齐

符合 ADR 0005 / Plan：仅 `copyBufferToTexture`、ops v4、无 Queue 捷径、Sample 主路径 B→T + `runWriteTexturePath` + 两失败项、Android+wasm 重编、无 Present。软缺口：真机未跑；iOS/Ohos 他机。

## changelog

已见 `kmp-wgpu/CHANGELOG.md` Unreleased「0.4 P3 收齐」。请码农确认提交前仍在（审核员不代写）。

## 待补桶

无。
