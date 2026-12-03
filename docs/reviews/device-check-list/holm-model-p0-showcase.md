# 真机/浏览器可执行档 · holm-model-p0-showcase

- 关联报告：[`docs/reviews/review-holm-model-p0-showcase-r2.md`](../review-holm-model-p0-showcase-r2.md)（基线 [`review-holm-model-p0-showcase.md`](../review-holm-model-p0-showcase.md)）
- 包名 / 入口：`com.jlj.kuiklyholmui` · Home →「Model / glTF」(`holm_model`)；H5 `?page_name=holm_model`
- 前置条件：
  - 分支：Holm `feat/holm-model-p0-showcase`；kmp-wgpu `feat/model-pass-p0-display-mode`（`includeBuild` 或已发 Maven **0.2.0** 且 **native 已重编**）
  - Android arm64：`:androidApp:installDebug`；含 displayMode/bary 的 `libkmp_wgpu_native.so`
  - iOS：GLES 本波已接线；wgpu 须重编 `KmpWgpuNative.xcframework`（stride=44 + `set_display_mode`）
  - Ohos：重编 **shared.so**（含 `holm_ohos_model_display_mode`）+ 壳；wgpu `entry/libs` 头+so 已于 r2 同步（`% 11` + `set_display_mode`）；装包前仍须确认本机产物未回退
  - H5：`8080` + 静态 models / kmp-*-native（wasm 含 ModelPass displayMode）
  - 资产：Duck（PNG baseColor）+ Tokyo（大 Draco）至少其一

## 结果

- 机型 / 浏览器：Android · iPhone Duo Simulator · H5 · Ohos 真机
- 日期：2026-12-03
- 结论：**四端 #1–#4b 用户确认通过**（PresentRules mode/换模/residency；iOS 另含 MODEL_MESH PendingOnly 修复）。#5–#9 本波未强制勾。

## 步骤

| # | 操作 | 类型 | 期望 | Android gl | Android wgpu | iOS gl | iOS wgpu | H5 gl | H5 wgpu | Ohos gl | Ohos wgpu |
|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | 冷开 Duck/Flamingo，默认贴图模式 | navigate | 贴图可见；**无**黄橙闪；fps>0 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 2 | 同轨切另一资产（如 Tokyo） | tap | 停上一帧或短清屏后出新模；**不得永久旧模**；无 amber | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 3 | 切 gl↔wgpu ≥2 次 | tap | 重建后出画；无假色闪；orbit 可继续 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 4 | 模式：贴图→纯色→线框→贴图（连续多次） | tap | 热切无卡住/白模；orbit 不丢；线框 unlit 浅灰边 | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 4b | 换模过程中切 mode | tap | 新模就绪后 mode 正确（PresentRules） | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ | ✓ |
| 5 | 灯光：Unlit / Lit / 展厅 | tap | 切灯不重置视角；展厅两盏可辨 | | | | | | | | |
| 6 | MR 滑杆（贴图+Lit） | tap | 金属/粗糙热变 | | | | | | | | |
| 7 | （可选）albedo override assets/bytes | assert | 换皮不整模闪黑；失败 `MODEL_LOAD`（端未接线则记「未覆盖」） | | | | | | | | |
| 8 | 负向：坏 albedo / 缺资产 | assert | `onError MODEL_LOAD`；不崩 | | | | | | | | |
| 9 | 进出页 2 次 | navigate | 稳定；再进仍可贴图/切模式 | | | | | | | | |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| 禁 amber / hold 换资产 | #1–#2 |
| 双轨切轨 | #3 |
| displayMode 三态 + 线框 | #4 |
| 展厅灯 / MR | #5–#6 |
| albedo（软漂移验收） | #7–#8 |
| 进出稳定 | #9 |
| 未重编 native 的 wgpu | #3/#4 记诚实失败/BLOCKED，勿勾「通过」 |
