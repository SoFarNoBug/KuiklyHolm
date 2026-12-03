# Review · holm-model-p0-showcase

- 结论：有条件通过
- 依据：ADR 0022 + 产品 `08` P0；码农 changelog `docs/specs/holm-model-p0-showcase/changelog.md`；卡 F DualTrack/Holm 桥 + 卡 B 可达性轻扫
- 日期：2026-12-03
- diff：`feat/holm-model-p0-showcase`（Holm）+ `feat/model-pass-p0-display-mode`（kmp-wgpu 源）；四端 GLES mode/bary/hold；NVI displayMode；Demo 模式/展厅芯片

## P0

无。

## P1

### P1-plan-soft-drift 热换皮（albedo override）四端未齐；Android 热更入口未接线
- 证据：
  - iOS/Ohos `HolmModelAppearance.pack(doc, content, null)` 固定第三参 null（`HolmIosModelBridge.kt` / `HolmOhosModelBridge.kt` attach 路径）
  - H5 `onModelDocumentReady` 同为 `pack(..., null)`；URI 换皮无 fetch
  - Android `HolmAndroidModelPresenter.reloadAlbedo` **无调用方**；`_lastAlbedoGeneration` 只写不比
- 影响：ADR 0022「热换皮 URI+bytes、仅 textured、失败 MODEL_LOAD」在 Demo 可选步外，API 主路径 iOS/Ohos/H5 首帧与 Android 热更均未闭环；非主路径崩溃
- 处置：必修（码农）— 各端 Present 加载/世代变更须 decode override 再 pack；Android 在 generation 变化时调 `reloadAlbedo`（或等价）

### P1-device-verify 展示模式 / 线框 / hold / 禁 amber 须四端双轨真机勾
- 证据：compile ≠ bary 描边观感、hold 是否真停帧、wgpu 未重编 so/xcframework/wasm 时 stride=11/`setDisplayMode` 行为
- 影响：放行条件
- 处置：必修（勾表）— 可执行档 [`device-check-list/holm-model-p0-showcase.md`](device-check-list/holm-model-p0-showcase.md)

## P2

### P2-ohos-libs-header-stale
- 证据：`ohosApp/entry/libs/arm64-v8a/kmp_wgpu_native.h` 仍写 `pos3+nrm3+uv2` / `% 8`，**无** `kmp_wgpu_model_set_display_mode`
- 影响：未 `build-ohos.sh` 同步时 Ohos wgpu 拒新 stride / 无线框；误导
- 处置：建议 — 与 kmp-wgpu `0.2.0` 产物同单同步头+so（沿 texture-mr-r2）

### P2-demo-mode-full-reparse
- 证据：`HolmModelPager` `remember(..., displayMode, ...)` 重建 `HolmModelContent` → 新 contentId → 整模 parse
- 影响：切模式时 Tokyo 等大资产卡顿；非正确性
- 处置：可选 — 同资产就地 `setDisplayMode` + 重 pack，勿换 contentId

### P2-h5-first-pack-ignores-albedo
- 证据：`KRHolmSurfaceView.onModelDocumentReady` 恒 `Appearance.pack(doc, content, null)`
- 影响：构造期/bridge 已带 albedo bytes/uri 时首帧仍用 glb 贴图
- 处置：建议 — 与热更路径共用 decode+pack

## 规范候选观察

- [ ] ADR 0022 热换皮：各端 Present 不得对 `Appearance.pack` 永久传 `null` override；世代变更须触发重 decode｜2026-12-03｜自评：未达标（本报告 P1-plan-soft-drift）｜可抄码农 android/ios/ohos 池

## 真机

缺口：mode 三态热切与 orbit；线框 unlit 浅灰边；换资产 hold/无 amber；gl↔wgpu；展厅灯；可选 albedo；坏图 MODEL_LOAD；Ohos/iOS wgpu 须重编 native。  
可执行档：[`device-check-list/holm-model-p0-showcase.md`](device-check-list/holm-model-p0-showcase.md)。

## changelog

已见码农 append（`holm-model-p0-showcase`）。审核员不代写。

## 待补桶

无。
