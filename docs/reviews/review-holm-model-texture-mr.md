# Review · holm-model-texture-mr

- 结论：有条件通过
- 依据：ADR 0021；码农按计划行事 M0–M6；changelog `docs/specs/holm-content-gltf/changelog.md`（2026-12-02）；`:holm-gltf` / `:KuiklyHolmCore` Android compile OK；Android `libkmp_wgpu_native.so` 已本机重编
- 日期：2026-12-02
- diff：`holm-gltf` 解码 SPI；`HolmModelMeshUpload` UV；Android GLES+wgpu；iOS/Ohos GLES UV+MR；H5 WebGL+Worker；`kmp-wgpu` ModelPass / C ABI / wasm 绑定

## P0

无。

## P1

### P1-plan-soft-drift iOS/Ohos GLES 贴图未上传；iOS GLES MR 热更未接线
- 证据：`KRHolmGlesModelHostView.m` 片元仅 `u_color`、无 `sampler2D`；`KRHolmSurface.m` 帧路径更新 lit/orbit，无按帧 `materialFactors`；对比 `holm_xc_plugin.cpp` 每帧 `modelFillMaterial`；changelog 已写「贴图上传后置」
- 影响：带 `baseColorTexture` 的 glb 在 iOS/Ohos GLES 呈 factor 素色（非 fail-loud）；Demo MR 滑杆在 iOS GLES 可能不热变（仅 snapshot 灌入时生效）。Android GLES/H5 WebGL / 各端 wgpu 主路径仍可达
- 处置：必修（可下单）— iOS/Ohos GLES 接 RGBA 上传 + 采样；iOS 帧路径对齐 Ohos `fill_material`；或 ADR/guide 明示「贴图验收仅 Android+H5 GLES / 四端 wgpu」

### P1-device-verify 贴图 + MR 四端双轨出画须真机/浏览器勾
- 证据：代码审无法证明真机贴图采样、8 灯累加观感、MR 滑杆、solid 杀贴图、解码失败 `MODEL_LOAD`、非 Android native 重编后 wgpu 轨
- 影响：放行条件；compile ≠ Present 闭环
- 处置：必修（勾表）— 可执行档 [`device-check-list/holm-model-texture-mr.md`](device-check-list/holm-model-texture-mr.md)

## P2

### P2-wgpu-basecolor-reupload-per-frame
- 证据：`KRHolmSurfaceView.kt`（android）`pushModelFrameToPass` ~729–733；js 同名 ~1930+：每帧 `setBaseColorRgba` / `clearBaseColor`
- 影响：每帧重建/写纹理，弱端掉帧；逻辑正确但热路径重
- 处置：建议 — 仅在 packed/贴图世代变化时上传

### P2-ohos-libs-header-stale
- 证据：`ohosApp/entry/libs/arm64-v8a/kmp_wgpu_native.h` 仍写 `pos3+nrm3` / `% 6`；`kmp-wgpu-native/include` 已改 stride 8 + material API
- 影响：易误导；Ohos 未重编 so 时 wgpu Model 会拒新 stride
- 处置：可选 — `build-ohos.sh` 同步头+so；与 changelog「须重编」一致

## 规范候选观察

- Model Present 热路径禁止每帧重传整张 baseColor RGBA；须按 mesh/贴图世代 dirty 再 `setBaseColor*`｜可抄码农 android 池
- ADR 宣称「GLES 四端同契约」时，未接线贴图的端须 fail-loud 或文档收窄验收面，禁止素色冒充贴图成功｜可抄码农 android/ios/ohos 池

## 真机

缺口：Android GLES/wgpu 贴图与 MR 滑杆；solid 杀贴图；解码失败；H5 WebGL/Worker；iOS/Ohos（含 native 重编后 wgpu）；进出页稳定。  
可执行档：[`device-check-list/holm-model-texture-mr.md`](device-check-list/holm-model-texture-mr.md)。

## changelog

已见码农 append（holm-content-gltf）。审核员不代写。

## 待补桶

无。
