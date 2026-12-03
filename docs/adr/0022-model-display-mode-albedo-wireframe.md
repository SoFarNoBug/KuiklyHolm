# ADR 0022: Model 展示模式 + 热换皮 + 线框 + 加载停帧

- Status: Accepted（**四端已验收 2026-12-03** · 表 `#1–#4b`）
- Date: 2026-12-03
- Branch: `feat/holm-model-p0-showcase`（Holm）+ `feat/model-pass-p0-display-mode`（kmp-wgpu）
- 验收表：[`docs/reviews/device-check-list/holm-model-p0-showcase.md`](../reviews/device-check-list/holm-model-p0-showcase.md)

## Context

ADR 0021 已四端验收 baseColor 贴图与 MR 因子，但商品展示仍缺：热换皮、`textured`/`solid`/`wireframe` 热切、展厅灯预设、加载期黄橙占位闪一下。产品路线见 [`08-model-showcase-roadmap`](../product/08-model-showcase-roadmap.md) P0。身份仍是最小 glTF 英雄岛，不是场景图/Filament。

## Decision

1. **外观权威**：`HolmModelDisplayMode` = `textured` | `solid` | `wireframe`。互斥；Present 只认 mode。
2. **构造期 `solidColorRgba`**：保留；非 null → 首帧 `mode=solid` + 该色；另提供 `setDisplayMode` / `setSolidColor` 热切。
3. **热换皮**：`setAlbedoOverrideUri` + `setAlbedoOverrideBytes`；构造期 `albedoOverrideUri` 作首帧等价。仅 `mode=textured` 时生效；`null` 清除 override 恢复 glb 内贴图。解码复用 `GltfImageDecoder`（PNG/JPEG）。**不重载 mesh**；失败 `MODEL_LOAD`，禁止静默素色冒充换皮成功。无 http。
4. **线框**：barycentric 片元描边；**打包时**写入顶点属性；热切只拨 mode。强制 **unlit**；边色/线宽库内常量（浅灰边，ADR 不暴露业务旋钮）。
5. **展厅灯**：`HolmModelLightPresets.gallery` / `unlit` 为纯 `List<HolmModelLight>` 工厂；业务 `setLights`；**无**新 Surface Attr。
6. **加载占位**：禁止黄橙假色占位。同轨换模 → **停上一帧**；首进或切轨无旧帧 → **清屏**；新 mesh（+ 若 textured 则贴图）就绪后再出画。
7. **双轨**：GLES 四端 + `kmp-wgpu` ModelPass 同契约；ModelPass 升版本（含 displayMode / barycentric）；禁止 GLES 冒充 wgpu。
8. **非目标**：picking、多实例、分区换皮、STL、http、线框业务旋钮。

## Considered Options

- solid / wireframe 独立布尔组合 → 拒绝（二义；与 08 三态验收不符）
- CPU 抽边 `GL_LINES` → 拒绝（双几何、热切重）
- 仅 GLES 做线框 → 拒绝（破坏双轨同契约）
- 加载中保留黄橙占位 → 拒绝（商品详情假色闪）

## Consequences

- 改：`HolmModelContent` / NVI、`HolmModelMeshUpload` stride、四端 GLES、kmp-wgpu ModelPass、Demo `holm_model`、guide / 00 D15–D16、CONTEXT。
- **Present 策略 SoT**：`HolmModelPresentRules`（wantTex / 禁 clear / 升沿灌图 / mesh PendingOnly）；各端 Bridge 禁止再复制 if 链。
- 顶点内存略增（barycentric）；换皮峰值仍受贴图 RGBA 约束。
- 验收表：`docs/reviews/device-check-list/holm-model-p0-showcase.md`。

## Relates

- ADR 0016 / 0021；产品 [`08`](../product/08-model-showcase-roadmap.md)
