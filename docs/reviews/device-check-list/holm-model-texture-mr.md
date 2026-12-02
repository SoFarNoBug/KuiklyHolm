# 真机/浏览器可执行档 · holm-model-texture-mr

- 关联报告：[`docs/reviews/review-holm-model-texture-mr-r2.md`](../review-holm-model-texture-mr-r2.md)（基线 r1）
- 包名 / 入口：`com.jlj.kuiklyholmui` · Home →「Model / glTF」(`holm_model`)；H5 `?page_name=holm_model`
- 前置条件：
  - Android arm64：`:androidApp:installDebug`；本波已重编的 `libkmp_wgpu_native.so`（含 UV/MR/贴图 JNI）
  - 资产：带 `baseColorTexture` 的 glb（如 Flamingo）+ 无贴图对照；Demo MR 滑杆可见
  - iOS：GLES 贴图+MR 热更已接线；wgpu 须重编 `KmpWgpuNative.xcframework`
  - Ohos：须重编 **shared.so**（含 `holm_ohos_model_peek/copy_base_color`）+ 壳；wgpu 另 `build-ohos.sh` 同步 `entry/libs` 头+so
  - H5：`8080` + 静态 models / kmp-*-native；Worker 可用
  - #3 solid：Demo 当前无 solid 开关 → 记「无入口」或临时 API 自测，勿空勾

## 结果

- 机型 / 浏览器：Android + iOS + H5 + Ohos（用户四端验收）
- 日期：2026-12-02
- 结论：**通过**（用户确认：Tokyo 加载、贴图/MR、orbit pitch、Ohos 无 AppFreeze、H5 JPEG/Worker + wgpu 帧率/色域）

## 步骤

| # | 操作 | 类型 | 期望 | 结果 |
|---|---|---|---|---|
| 1 | Android 冷启 → `holm_model`，默认 `renderer-gl`，选带贴图资产 | navigate | 可见贴图（非纯 factor 素色）；`backend≈gles2-model`；fps>0 | |
| 2 | 拖 metallic / roughness 滑杆 | tap | lit 下高光/金属感变化；unlit 忽略 MR | |
| 3 | 开 solidColor（或 Demo 等价） | tap | 整模单色、**无**贴图；关 solid 恢复贴图路径 | |
| 4 | 单指拖岛 | tap | orbit 正常；视角不因调灯/MR 重置 | |
| 5 | 切 `renderer-wgpu` | tap | 仍见贴图+MR；`backend=wgpu-m0*`（非 gles）；可拖 | |
| 6 | gl↔wgpu ≥2 次 | tap | 每次出画且贴图仍在 | |
| 7 | （负向）损坏/不支持图 mime 的 glb 或去 UV | assert | `MODEL_LOAD` / 诚实错误；**不**素色冒充成功 | |
| 8 | 进出页 2 次 | navigate | 稳定；再进仍可贴图 | |
| 9 | H5 WebGL：带贴图资产 + MR 滑杆 | assert | `webgl-model` 贴图+MR；Worker 有纹理时回退主线程 decode 仍成功 | |
| 10 | H5 切 wgpu（有 WebGPU） | tap | 贴图或诚实 BLOCKED；无 WebGL 冒充 | |
| 11 | iOS GLES：带贴图资产 + MR 滑杆 | assert | 贴图可见；MR 滑杆热变；不崩 | |
| 12 | iOS/Ohos wgpu（native 已重编） | assert | 贴图+MR；未重编则诚实失败/BLOCKED | |
| 13 | Ohos GLES：带贴图资产 + MR 滑杆 | assert | 贴图可见；MR 随 `fill_material` 热变 | |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| Android GLES 贴图 + MR | #1–#4 |
| solid 杀贴图 | #3 |
| Android wgpu 对拍 | #5–#6 |
| fail-loud | #7 |
| 进出稳定 | #8 |
| H5 WebGL/Worker / wgpu | #9–#10 |
| iOS/Ohos 软漂移验收 | #11–#13 |
