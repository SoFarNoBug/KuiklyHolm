# Review · holm-model-texture-mr-r2

- 结论：有条件通过
- 依据：对照 [`review-holm-model-texture-mr.md`](review-holm-model-texture-mr.md)；码农审查回执行 P1/P2（changelog `holm-content-gltf` 2026-12-02 审查回执行段）；卡 F DualTrack/Holm 桥轻扫
- 日期：2026-12-02
- diff：Android/H5 dirty baseColor；iOS GLES `sampler2D`+MR 帧热更；Ohos GLES `SetBaseColor` + `peek/copy_base_color`

## 对照上轮

| 桶 ID | 状态 |
|---|---|
| P1-plan-soft-drift（iOS/Ohos GLES 贴图未上传；iOS MR 热更） | **已关** — iOS host `u_useTex`/`u_baseMap` + `holm_setBaseColor*`；`KRHolmSurface` 帧路径 `materialFactors`；Ohos `HolmXcModelGlSetBaseColor` + Pull 灌贴图 |
| P1-device-verify | **未关** — 四端双轨贴图/MR 仍须真机/浏览器勾表 |
| P2-wgpu-basecolor-reupload-per-frame | **已关** — Android/H5 `pushModelFrameToPass` dirty key |
| P2-ohos-libs-header-stale | **未关** — `entry/libs/.../kmp_wgpu_native.h` 仍 `pos3+nrm3` / `% 6` |

## P0

无。

## P1

### P1-device-verify 贴图 + MR 四端双轨出画须真机/浏览器勾
- 证据：代码已接线；compile ≠ 贴图采样/MR 观感/进出稳定/未重编 wgpu 行为
- 影响：放行条件
- 处置：必修（勾表）— 可执行档 [`device-check-list/holm-model-texture-mr.md`](device-check-list/holm-model-texture-mr.md)

## P2

### P2-ohos-libs-header-stale
- 证据：`ohosApp/entry/libs/arm64-v8a/kmp_wgpu_native.h` 仍写 `pos3+nrm3` / `% 6`
- 影响：误导；未重编 so 时 wgpu Model 拒新 stride
- 处置：**未关**（可选）— `build-ohos.sh` 同步头+so

### P2-ios-gles-basecolor-bytewise-copy
- 证据：`KRHolmSurface.m` consume 路径对 `KotlinByteArray` 逐字节 `getIndex` 再 `glTexImage2D`
- 影响：大贴图灌 mesh 时主线程短暂尖刺；非每帧
- 处置：建议 — 后续可走 bulk copy / NSData 一次拷

## 规范候选观察

- （复审确认）Model Present 热路径 dirty 再 `setBaseColor*`：Android/H5 已落地｜可抄码农 android 池
- （复审确认）GLES 四端贴图接线：iOS/Ohos 本波已齐；真机未勾前不作「观感通过」｜可抄码农 ios/ohos 池

## 真机

缺口：同基线 — Android GLES/wgpu 贴图+MR；solid（Demo 无 solid UI 时记「无入口」或 API 自测）；fail-loud；H5；iOS/Ohos GLES 贴图+MR；native 重编后 wgpu；进出稳定。  
Ohos GLES 另须 **重编 shared.so**（新 `@CName` peek/copy_base_color），否则 dlsym 空指针跳过贴图。  
可执行档：[`device-check-list/holm-model-texture-mr.md`](device-check-list/holm-model-texture-mr.md)。

## changelog

已见码农审查回执行 append（holm-content-gltf）。审核员不代写。

## 待补桶

无。
