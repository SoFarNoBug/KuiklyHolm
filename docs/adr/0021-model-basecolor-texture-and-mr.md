# ADR 0021: Model baseColor 贴图 + metallic/roughness 因子（可替换解码器）

- Status: Accepted
- Date: 2026-12-02
- Branch: `feat/holm-model-content-android`

## Context

ADR 0016 最小 glTF 已四端真画，但 Present 仅单色 `u_color` + 可选 Lambert，顶点无 UV；`GltfDocument.baseColorImage` 恒 null。带贴图的英雄 glb 观感成素色壳。需要在「仍是最小 glTF、非 Filament」约束下补 baseColor 贴图与 metallic/roughness 因子，并保持解析层展开、Present 只吃 IR（与 ADR 0017 Draco 同构）。

## Decision

1. **验收**：整文件一份材质（`materials[0]`）；baseColor **贴图** + metallic/roughness **因子**；**不做** MR/normal/occlusion/emissive 贴图、不做 per-primitive 多材质。
2. **解码**：在可选模块 `holm-gltf`。`GltfImageDecoder` 将 mime+bytes → `GltfImage` RGBA；默认用各端系统解码（仅 PNG/JPEG）；`GltfImageDecoders.setDefault` 可替换；**不**进 `HolmProviders`。
3. **失败**：有 baseColorTexture 引用但 mime 不支持 / 解码失败 / 网格无可用 UV → **fail-loud**（`GltfParseException` / `MODEL_LOAD`），禁止静默素色冒充贴图成功。
4. **业务覆盖**：显式 `solidColorRgba` → 整模单色、**不用贴图**；`setMetallic` / `setRoughness` 热覆盖（不重载 glTF）；`albedoOverrideUri` **本波不接线**（文档标未实现）。
5. **光照**：`lights` 空 = unlit（贴图×factor 或 solid，**忽略** MR）；lit 时最多 **8 盏累加**；BRDF **靠近 glTF metallic-roughness**（四端同一伪代码，见 guide）。
6. **Present**：顶点 stride 含 UV；GLES 四端 + `kmp-wgpu` ModelPass 同契约；ModelPass 仍不懂 glTF/PNG。

## Considered Options

- Present 侧解压缩图 → 拒绝（四端×双轨泄漏 codec；破坏「解析一次」）
- 解码进 `HolmProviders` → 拒绝（属 glb→IR，应留在 `holm-gltf`）
- 完整离线 PBR / Filament → 拒绝（ADR 0016 O3）

## Consequences

- 须改：`holm-gltf` IR/SPI、`HolmModelContent`、MeshUpload、四端 GLES、kmp-wgpu ModelPass、Demo/guide。
- 包体：引 `holm-gltf` 的宿主多出贴图像素峰值内存；Shader-only 宿主仍可不引。

## Relates

- ADR 0016 / 0017 / 0018 / 0019 / 0020
