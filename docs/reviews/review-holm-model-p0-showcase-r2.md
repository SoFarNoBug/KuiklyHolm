# Review · holm-model-p0-showcase-r2

- 结论：有条件通过
- 依据：对照 [`review-holm-model-p0-showcase.md`](review-holm-model-p0-showcase.md)；码农 r1 整改 changelog `docs/specs/holm-model-p0-showcase/changelog.md`（2026-12-03 · r1 审查整改）；卡 F DualTrack/Holm 桥 + 卡 B 可达性轻扫
- 日期：2026-12-03
- diff：四端 albedo decode+pack；Android Attr/generation→`reloadAlbedo`；H5 `resolveAlbedo`；Demo mode 就地热切；Ohos libs 头+so 重编同步

## 对照上轮

| 桶 ID | 状态 |
|---|---|
| P1-plan-soft-drift（热换皮四端未齐；Android `reloadAlbedo` 无调用） | **已关** — Android Attr/`beginModelPresent` generation；iOS/Ohos `loadAlbedoOverride`+pack；H5 首帧/热更 `resolveAlbedo` |
| P1-device-verify | **未关** — 展示模式/线框/hold/禁 amber 仍须四端双轨真机勾 |
| P2-ohos-libs-header-stale | **已关** — `entry/libs` 头 `% 11` + `set_display_mode`；so 含 `kmp_wgpu_model_set_display_mode` |
| P2-demo-mode-full-reparse | **已关** — `HolmModelPager` `remember` 去掉 `displayMode`；就地 `setDisplayMode`/`setSolidColor` |
| P2-h5-first-pack-ignores-albedo | **已关** — `onModelDocumentReady` → `resolveAlbedo` 再 `commitModelAppearance` |

## P0

无。

## P1

### P1-device-verify 展示模式 / 线框 / hold / 禁 amber 须四端双轨真机勾
- 证据：代码已接线；compile ≠ bary 描边观感、hold 是否真停帧、wgpu native 重编后行为
- 影响：放行条件
- 处置：必修（勾表）— 可执行档 [`device-check-list/holm-model-p0-showcase.md`](device-check-list/holm-model-p0-showcase.md)

## P2

无。

## 规范候选观察

- （复审确认）ADR 0022 热换皮：各端 Present 不得对 `Appearance.pack` 永久传 `null`；世代变更须重 decode｜2026-12-03｜自评：已达标（本报告关 P1-plan-soft-drift）｜可抄码农 android/ios/ohos 池

## 真机

缺口：mode 三态热切与 orbit；线框 unlit 浅灰边；换资产 hold/无 amber；gl↔wgpu；展厅灯；可选 albedo；坏图 MODEL_LOAD；iOS wgpu 仍须重编 xcframework（Ohos 本轮已同步 so）。  
可执行档：[`device-check-list/holm-model-p0-showcase.md`](device-check-list/holm-model-p0-showcase.md)。

## changelog

已见码农 r1 整改 append。审核员不代写。

## 待补桶

无。
