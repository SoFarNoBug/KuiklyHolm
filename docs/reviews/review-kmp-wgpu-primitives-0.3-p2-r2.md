# Review · kmp-wgpu-primitives-0.3-p2-r2

- 结论：有条件通过
- 依据：上轮 [`review-kmp-wgpu-primitives-0.3-p2.md`](review-kmp-wgpu-primitives-0.3-p2.md)；整改 diff（`textureCopyBytesPerRow` / README·sample·guide / `_alive` / native 256 校验）；定级 `severity.md`
- 日期：2026-12-14
- 范围：复审上轮开放项；抽检修复落点。未新开业务深潜。真机表仍未勾。

## 对照上轮

| 桶 ID | 状态 | 说明 |
|---|---|---|
| P1-doc-drift | **已关** | README「P2 有」+ Sample；`sample/README` / `guide` 有 Render 节与 bytesPerRow |
| P1-main-thread-io | **已关** | Sample/README/guide 硬标短同步；未新增长同步热路径 |
| P1-device-verify | **未关** | 表步骤仍「未跑」；代码审无法替代 GPU/Present |
| P2-bytes-per-row-default | **已关** | 默认 `textureCopyBytesPerRow`；Kotlin+native 校验；Sample stride |
| P2-vertex-step-mode-ignored | **已关** | KDoc / guide / CONTEXT / Rust 注释写死 P2 仅 Vertex |
| P2-kotlin-private-alive-prefix | **已关** | `Texture`/`TextureView`/`RenderPipeline` → `_alive` |

## P0

无。

## P1

### P1-device-verify（未关）离屏三角 + Present 回归仍须真机
- 缺口：同基线 — 中心像素、ops v2 下 Present、iOS/Ohos 他机产物。
- 可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p2.md`](device-check-list/kmp-wgpu-primitives-0.3-p2.md)（复审沿用基线表）
- 处置：必修（放行条件）— 勾表或书面接受遗留

## P2

无。

## 规范候选观察

- [x] WebGPU `copyTextureToBuffer` 默认须 256 对齐｜2026-12-14｜自评：**已达标**（r2；`textureCopyBytesPerRow` + native 校验）
- [x] P 里程碑交付后 README/sample 须改「有」并挂 Sample｜2026-12-14｜自评：**已达标**（r2）

## 真机

挂 `P1-device-verify`。可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p2.md`](device-check-list/kmp-wgpu-primitives-0.3-p2.md)。

## Plan 对齐

整改未越界；ADR 0003 口径与实现/文档一致。

## changelog

`kmp-wgpu/CHANGELOG.md` 已含 FIX/NOTE 行。请码农确认提交前仍在。

## 待补桶

无（上轮建议 `P1-wgpu-copy-align` 本波已用默认 pad + 校验落地，不必再补桶）。
