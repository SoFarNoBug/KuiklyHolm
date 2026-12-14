# Review · kmp-wgpu-primitives-0.3-p3

- 结论：有条件通过（代码项已修；真机表未勾）
- 依据：ADR 0004 / roadmap P3；用户点名对照 [`coding-norms`](../skill-references/coding-norms/)（`lang_c` / `lang_kotlin` / `lang_rust`）；定级 `severity.md`；发现面卡 B / 卡 F
- 日期：2026-12-14
- 范围：`kmp-wgpu` 仓 `feat/wgpu-primitives-0.3-p3`；码农已按本报告收口可改项（wasm 重编入库等）。仍挂真机。

## P0

无。

## P1

### P1-plan-soft-drift 入库 wasm/glue 仍为 P2 ABI，与 Kotlin ops v3 / P3 符号脱节
- 处置：**已关** — `build-wasm.ps1` 重编；`jsMain/resources` + `npm` 已含 `writeTexture` / `createSampler` / 五参 `createTexture` / mip `createTextureView`

### P1-doc-drift sample README 缺 P3 冒烟；Rust 注释仍写 ops v2
- 处置：**已关** — `sample/README` 补 P3 节；`submit_ops` 注释改为 v3；CHANGELOG 写明本提交含 Android `.so` + wasm

### P1-device-verify 采样像素 / 故意失败 / Present / 多端产物须真机联调
- 缺口：代码审无法替代 GPU validation、中心红像素断言、缺 `TEXTURE_BINDING` 失败路径、以及 Present 粗块未因 ops v3 / BGL 改形回归失败。Android `.so` + wasm 已入库；iOS/Ohos 他机。
- 可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p3.md`](device-check-list/kmp-wgpu-primitives-0.3-p3.md)
- 处置：必修（放行条件）— **未关**；勾表或书面接受遗留

### P1-main-thread-io 同步 map/submit 仍可走 UI 线程
- 处置：**已关（文档）** — `TextureSampleSample` KDoc、`sample/README`、`guide` P3 表、`CHANGELOG` 硬标短同步 / 默认 `runAsync`（行为未改，属建议项）

## P2

### P2-failure-path-resource-leak `drawWithTextureUsage` 中途失败时 view/sampler/RT 未统一收尾
- 处置：**已关** — `cleanups` 逆序 `finally` 收尾

### P2-c-api-comment-sparse 新增 C 声明缺与既有 Metal/Ohos 同级 Doxygen
- 处置：**已关** — `include/kmp_wgpu_native.h` + ohpm 同步补 `@param` / 返回约定

## 规范候选观察

- [x] ops / C / wasm ABI 一变：须同单入库匹配的 `.so` **与** `kmp_wgpu_native.js`+`.wasm`，或 CHANGELOG 显式列出「本提交含哪些产物、缺哪些」｜2026-12-14｜自评：已达标（本波修复后）
- [x] P 里程碑同单须挂 `sample/README` 冒烟节（本波 P3 再次漏）｜2026-12-14｜自评：已达标（本波修复后）

## 真机

挂 `P1-device-verify`（**未关**）。可执行档：[`device-check-list/kmp-wgpu-primitives-0.3-p3.md`](device-check-list/kmp-wgpu-primitives-0.3-p3.md)。

## Plan 对齐

符合 ADR 0004 子集；Android `.so` + wasm + 四端 Kotlin actual 齐。软缺口：iOS/Ohos 他机；真机表未跑。

## 规范对照（本轮点名）

| SoT | 结论 |
|---|---|
| `lang_kotlin` | 本波新增 `Sampler`/`Texture`/`TextureView`/`RenderPipeline` 用 `_alive`；嵌套 BGL/`when` 分支合规。未改动的旧壳 `alive` 不回填。 |
| `lang_rust` | 新增 `unsafe` 有 Safety；可恢复路径走 `Result`。`submit_ops` 注释与 v3 漂移 → 上记 P1-doc-drift。 |
| `lang_c` | `#ifndef` 头保护、`stdint`、早退约定保持；仓内 `kmp_wgpu_*` snake ABI 不强制改 UpperCamel。注释稀疏 → P2。 |

## changelog

已见 `kmp-wgpu/CHANGELOG.md` Unreleased「0.3 P3」。请码农确认提交前仍在，并补产物清单句（审核员不代写）。

## 待补桶

无（本轮均落表现有桶）。
