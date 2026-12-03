# changelog · holm-model-p0-showcase

## 2026-12-03 · 四端验收通过（#1–#4b）

- [NOTE] 用户确认 Android / iOS / H5 / Ohos 双轨 #1–#4b 通过；真机表已勾；ADR 0022 → Accepted（四端已验收）；08 P0 出口关闭
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：验收收口｜待批 0（已达标 0）

## 2026-12-03 · iOS wgpu MODEL_MESH（PendingOnly double-consume）

- [FIX] 壳先 consume + upload 再 PendingOnly consume → 必失败刷 `MODEL_MESH`；改为 upload 独占 consume（对齐 Ohos）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：iOS wgpu 灌网｜待批 0（已达标 0）

## 2026-12-03 · iOS displayMode 热切（gl+wgpu）

- [FIX] iOS 壳无 `modelDisplayMode` NVI：同 contentId 不重 attach，GLES 也不每帧同步 → 贴图/纯色/线框无效
- [FIX] `KRHolmSurface.m`：`setCss_modelDisplayMode`/`modelSolidColor` + GLES 每帧 sync（Android/Ohos 已有对等）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：iOS 壳热切漏接｜待批 0（已达标 0）

## 2026-12-03 · PresentRules 四端断根（mode / 换模 / residency）

- [ADD] `HolmModelPresentRules`（modelPresentMain）：wantTex / drawColor / 禁 clear / 升沿灌图 / **PendingOnly** mesh
- [FIX] Ohos/iOS wgpu：`upload` 禁 `currentPacked` 回落；C++ `upload==1` 才抬 `modelMeshUploaded`
- [FIX] Ohos/iOS GLES：有图常驻、勿因 solid/wire clear；peek 跨 mode 回图
- [FIX] Android/H5 `pushModelFrameToPass` 收敛调 Rules（含 H5 rising-edge）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：四端 Present SoT｜待批 0（已达标 0）

## 2026-12-03 · Ohos wgpu 贴图/纯色/线框有时不刷新

- [FIX] 根因：`uploadModelMeshes` 在 solid/wire 调 `clearBaseColor`；contentId 未再推时切回 textured GPU 已是白 1×1；且 frame 色绑旧 packed
- [FIX] `HolmWgpuOhosBridge`：灌 mesh 有图则常驻、禁 clear；每帧 `wantTexture` + SOLID 读 `Content.solidColor` + 升沿重灌
- [FIX] `HolmOhosModelBridge.baseColorImage` 跨 mode 回落 doc/换皮缓存
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：鸿蒙 wgpu 热切速修｜待批 0（已达标 0）

## 2026-12-03 · Ohos 装包（含 MSAA so）

- [NOTE] 重编 `kmp-wgpu` Ohos `libkmp_wgpu_native.so`（4x MSAA）→ 同步 `ohosApp/entry/libs`；`ohos_build.sh` + `runOhosApp.sh` → 真机 `FMR0223927006189` 已 install/start `com.jlj.kuiklyholm.demo`
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：鸿蒙冒烟装包｜待批 0（已达标 0）

## 2026-12-03 · 坑沉淀 → H5 runbook / guide

- [NOTE] 本轮踩坑写入 [`kuikly-dev-h5/runbook.md`](../kuikly-dev-h5/runbook.md) Model 节 + [`guide.md`](../../guide.md) 接入避坑（residency / 热切 / wasm / MSAA / 8080 -102）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：文档沉淀｜待批 0（已达标 0）

## 2026-12-03 · wgpu ModelPass 4x MSAA

- [FIX] `kmp-wgpu` `ModelSessionCore`：`sample_count=4`（格式支持则）MSAA color + depth，resolve 到 swapchain；对齐 H5 WebGL `antialias:true`，线框 discard 边更干净
- [FIX] 重编 wasm 同步 `h5App/.../kmp-wgpu-native` + `kmp-wgpu/npm`
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：H5 线框清晰度试验｜待批 0（已达标 0）

## 2026-12-03 · H5 贴图/纯色/线框热切无效

- [FIX] `HolmContentRegistry.register`：同实例返回同一 contentId（禁每次 viewUpdate 换 id）
- [FIX] `HolmSurface`：Model 先 bridge（含 displayMode）后 contentId；`modelAppearanceNonce` + appearanceTick 订 observeReads
- [FIX] Demo 传 `modelAppearanceNonce = displayMode`；js Present displayMode 必热切；`colorProvider` 仅 SOLID
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：H5 热切速修｜待批 0（已达标 0）

## 2026-12-03 · H5 wgpu 旧 wasm stride8 拒收

- [FIX] 重编并同步 `kmp_wgpu_native` wasm（`%11` / pos+nrm+uv+bary）到 `h5App/.../kmp-wgpu-native`；旧包仍报 `pos3+nrm3+uv2`
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：H5 资产同步｜待批 0（已达标 0）

## 2026-12-03 · H5 同款 Pass residency 缓存

- [FIX] js `KRHolmSurfaceView`：`destroyModelWgpu` / 新建 Pass / 切 executor 调用 `invalidateModelTexResidency()`；灌图失败不抬 key（对齐 Android）
- [FIX] 补 `import GltfImage`（JS 编译）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：跨端对齐速修｜待批 0（已达标 0）

## 2026-12-03 · gl↔wgpu 切回 wgpu 纯色（residency 缓存）

- [FIX] 根因：`postCreateModelSession` 二次建 Pass（切轨 + `surfaceCreated`）时 `_modelBaseColorUploadKey`/`_modelLastWantTex` 仍命中上个 Pass → 跳过 `setBaseColorRgba`，新 Pass 白 1×1 被 mode=0 采样成纯色
- [FIX] `destroyRuntimeSessionOnRenderThread` / 新建 Pass 前 `invalidateModelTexResidency()`；灌图失败不抬升沿旗
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：真机缺陷速修｜待批 0（已达标 0）

## 2026-12-03 · wgpu mode 热切贴图丢失

- [FIX] wgpu 贴图→纯色/线框→贴图发白：solid/wire 勿 `clearBaseColor`；每帧 `setUseTexture(wantTex)`；`set_display_mode(≠0)` 关采样；Packed 跨 mode 保留 `baseColorImage`；JNI `nativeSetModelUseTexture` + clear 补 `#[no_mangle]`
- [FIX] 真机仍发白：`setEye` 传 4 元写入 `eye_pos.w`（use_tex）；切回 textured 升沿强制 `setBaseColorRgba`
- [FIX] WGSL：`mode==textured` 直接 `textureSample`，不依赖 `eye_pos.w`；已重装 A50
- [FIX] gl↔wgpu 切轨丢贴图：切轨后 `applyModelPacked` 重灌；GLES 贴图常驻+按 mode 采样；`colorProvider` 仅 SOLID 覆盖；`clearGpu` 不吞 `_pendingPacked`
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：真机缺陷速修｜待批 0（已达标 0）

## 2026-12-03 · r1 审查整改（除真机）

- [FIX] 热换皮闭环：Android `reloadAlbedo` + Attr/generation；iOS/Ohos `loadAlbedoOverride` 再 `Appearance.pack`；H5 首帧/热更 `resolveAlbedo`（bytes+URI fetch）
- [FIX] Demo 切 `displayMode` 就地 `setDisplayMode`/`setSolidColor`，`remember` 不再含 mode（避免整模重 parse）
- [FIX] Ohos `entry/libs` 同步 kmp-wgpu 头（stride %11 + `set_display_mode`）与重编 `libkmp_wgpu_native.so`；kmp-wgpu `MODEL_WGSL` 缺分号修复
- 真机验证表：仍见 `docs/reviews/device-check-list/holm-model-p0-showcase.md`（本轮不勾）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：审查整改｜待批 0（已达标 0）

## 2026-12-03

- [FEAT] ADR 0022：`HolmModelDisplayMode` textured/solid/wireframe；热换皮 URI+bytes；barycentric 线框；加载停帧禁黄橙；`HolmModelLightPresets`
- [FEAT] MeshUpload stride=11（pos+nrm+uv+bary）；Android GLES/wgpu Present 接线；Demo `holm_model` 模式/展厅芯片
- [FEAT] H5 WebGL + NVI `modelDisplayMode`/`albedo*` 热更；iOS/Ohos GLES stride=44 + `u_mode`/`a_bary`；桥 `Appearance.pack` + hold-last-frame；wgpu 四端 `setDisplayMode`
- [FEAT] Ohos `@CName holm_ohos_model_display_mode` → GLES `HolmXcModelGlSetDisplayMode`
- [FEAT] 依赖 kmp-wgpu / surface **0.2.0**（ModelPass `setDisplayMode`）
- 真机验证表：`docs/reviews/device-check-list/holm-model-p0-showcase.md`（审核员填勾）
- 治理收尾：门禁 跳过｜三问 否/否/否｜理由：纯业务 Present 接线｜待批 0（已达标 0）
