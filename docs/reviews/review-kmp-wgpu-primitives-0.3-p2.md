# Review · kmp-wgpu-primitives-0.3-p2

- 结论：有条件通过
- 依据：ADR 0003 / roadmap P2；用户点名对照 [`coding-norms`](../skill-references/coding-norms/)（`lang_kotlin` / `lang_rust` / `platform_wgpu`）；定级 `severity.md`；发现面卡 B / 卡 F
- 日期：2026-12-14
- 范围：`kmp-wgpu` 仓 `feat/wgpu-primitives-0.3-p2` 未提交 diff（Kotlin 细 API + native ops v2 + Android `.so`/wasm + 文档）。不含 iOS/Ohos 本机重编产物、不含 Present 粗块改接。

## P0

无。

## P1

### P1-doc-drift README / sample 仍写「P2+ 未交付」且缺冒烟入口
- 证据：
  - `kmp-wgpu/kmp-wgpu/README.md`「Texture / RenderPipeline | P2+（见 Roadmap）」与 ADR 0003 / CHANGELOG 已交付矛盾
  - `kmp-wgpu/sample/README.md` 有 P0/P1 冒烟，无 `RenderPipelineSample`
  - `docs/guide.md` 类型表已标 P2，但无对等的 Render 冒烟节 / `copyTextureToBuffer` 对齐说明
- 影响：接手会以为 Render 细 API 未落地；不知如何跑索引三角冒烟
- 处置：必修 — README 改「P2 有」+ 挂 Sample；`sample/README` / guide 补 P2 节（含 bytesPerRow 256）

### P1-device-verify 离屏三角像素 + Present 回归须真机/联调
- 缺口：代码审无法替代 GPU validation、中心像素断言、以及 Present（Fullscreen/Model）未因 ops v2 回归失败。Android `.so` + wasm 已重编入库；iOS/Ohos 他机产物未在本波验证。
- 可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p2.md`](device-check-list/kmp-wgpu-primitives-0.3-p2.md)
- 处置：必修（放行条件）— 勾表或书面接受遗留

### P1-main-thread-io 同步 map/submit 仍可走 Kuikly/UI 线程
- 证据：`RenderPipelineSample.runSync` → `mapRead` → native `pollster::block_on`（同 P1 Compute 路径）；`offscreen_fine_c` / JNI 同步 map
- 影响：64² 短样本可接受；公开 API 若放大 RT / 冷启动 adapter，主线程可卡顿
- 处置：建议 — 文档硬标「短同步」；Demo/宿主默认 `runAsync`

## P2

### P2-bytes-per-row-default `copyTextureToBuffer` 默认 `width*4` 未对齐 WebGPU 256
- 证据：`WgpuTypes.kt` `copyTextureToBuffer` 默认 `bytesPerRow = texture.width * 4`；native 原样下发；`platform_wgpu` / WebGPU 要求 `bytesPerRow` 为 256 倍数（宽非 64 的 RT 易 validation 失败）。Sample 用 64×64 碰巧合规。
- 处置：建议 — Kotlin 默认 pad 到 256，或创建时校验并 KDoc；staging 尺寸按 `bytesPerRow * height` 算；`assertCenterPixel` 须知 stride

### P2-vertex-step-mode-ignored 布局 blob 读 `_step` 后恒为 `Vertex`
- 证据：`compute_readback.rs` `create_render_pipeline` 读 step 后写死 `VertexStepMode::Vertex`
- 处置：可选 — P2 子集文档写死「仅 Vertex」；或接 Instance

### P2-kotlin-private-alive-prefix 新增 `alive` 未用 `_` 前缀
- 证据：`Texture` / `TextureView` / `RenderPipeline` 的 `private var alive`（`lang_kotlin` 私有成员 `_` 前缀）；同文件既有 `Buffer` 等同模式
- 处置：可选 — 本文件统一再改，或 L3 记「wgpu 壳沿用 alive 无下划线」

## 规范候选观察

- [ ] WebGPU `copyTextureToBuffer`：公开细 API 默认 `bytesPerRow` 须满足 256 对齐（或创建失败），禁止 `width*bytesPerPixel` 静默当默认｜2026-12-14｜自评：未达标（本单 P2-bytes-per-row-default + P1-doc-drift）
- [ ] P 里程碑交付后模块 README / sample README 须同单改「有」并挂 Sample，禁止长期停在「P2+ / 见 Roadmap」｜2026-12-14｜自评：未达标（本单 P1-doc-drift）

## 真机

挂 `P1-device-verify`。可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p2.md`](device-check-list/kmp-wgpu-primitives-0.3-p2.md)。

## Plan 对齐

符合 ADR 0003：离屏 RT、ops v2-only、双 format、Clear/Load、无 depth/Sampler/Present 改接；Android `.so` + wasm 已重编；四端 Kotlin 接线齐。软缺口：README/sample 文档滞后；iOS/Ohos native 他机重编未验（CHANGELOG 已 NOTE）。

## changelog

已见 `kmp-wgpu/CHANGELOG.md` Unreleased「0.3 P2」。请码农确认提交前仍在（审核员不代写）。

## 待补桶

- 建议 `P1-wgpu-copy-align`：细 API 包装 WebGPU 硬对齐约束（bytesPerRow 等）默认违规则应早失败或自动 pad（本轮用 P2 + doc-drift 承载）
