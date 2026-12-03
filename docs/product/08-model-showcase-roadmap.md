# 08 · Model 商品展示路线图（家具 / 玩具 / 3D 打印）

> 目标：**单品/少量 SKU 的 3D 展示岛 + 互动**。  
> 身份仍是 ADR 0007 底座；本路线是 `HolmModelContent` 能力加深，**不是**整屋编辑器 / 游戏引擎。  
> 与历史 [`06`](./06-implementation-roadmap.md)（特效/底座通面）并行；冲突以本篇 + `00` + ADR 0016–0021 为准。

## 0. 基线（已完成 · 2026-12-02）

| 项 | 状态 |
| --- | --- |
| `HolmModelContent` 四端 GL + wgpu | 0016 / 0018–0020 |
| Draco | 0017 |
| baseColor 贴图 + MR 因子 | 0021 验收 |
| orbit（yaw/pitch）+ `setYaw`/`setPitch` | 有 |
| unlit / ≤8 灯 lit | 有 |
| `solidColorRgba`、`setMetallic`/`setRoughness` | 有 |
| 资源：assets / `file://` / bytes；**无 http** | 锁定 |
| `albedoOverrideUri` | 接线见 ADR 0022（P0） |

## 1. 产品边界

**做**：家具详情、玩具详情、打印件预览；转看、换色/换皮、点选零件、热点、实体/线框/纯色。

**不做**：户型、整屋布置、AR 入户、物理、蒙皮骨骼全集、Filament、http 下载进库、开放世界。

业务负责：CDN→本地/bytes、SKU UI、尺寸标注叠层。

## 2. 阶段

### P0 · 展示可用（产品可立项）· **四端已验收 2026-12-03**（表 `#1–#4b`）

| ID | 交付 | 验收 | ADR |
| --- | --- | --- | --- |
| P0.1 | 接线 `albedoOverrideUri` / bytes 热换皮 | 四端：换皮不重载 mesh；失败 `MODEL_LOAD` | **0022** ✓ |
| P0.2 | 展示模式：`textured` / `solid` / `wireframe` | 热切不丢 orbit；PresentRules SoT | **0022** ✓ |
| P0.3 | 展厅灯预设（`HolmModelLightPresets`） | Demo 一键「展厅 / unlit」；切灯不重置视角 | **0022** ✓ |
| P0.4 | 资产约定文档 | guide：CDN→`fromBytes`/`fromFileUri`；推荐 glb；STL 先转 glb | 文档 ✓ |

**出口**：三类详情页主视觉可上线（仅 glb）。真机表：[`holm-model-p0-showcase.md`](../reviews/device-check-list/holm-model-p0-showcase.md)。

### P1 · 互动（点选 / 热点）

| ID | 交付 | 验收 | ADR |
| --- | --- | --- | --- |
| P1.1 | 屏幕点 → mesh/primitive id（picking） | 四端双轨；回调业务；与 orbit 手势不打架（短按 vs 拖） | **须 ADR** |
| P1.2 | 选中高亮（outline 或 tint） | 点选后可见反馈；可清选 | 随 P1.1 |
| P1.3 | 热点 / 锚点（节点名或业务坐标） | 点击热点 → 事件；可选相机缓动到目标 | **须 ADR** |
| P1.4 | 零件显隐 / 透明度 | 点选后 `setNodeVisible` 类 API | 可并入 P1.1 ADR |

**出口**：玩具拆件说明、家具材质分区、打印件区域标注可做。

### P2 · 多件 / 换装（搭配台轻量）

| ID | 交付 | 验收 | ADR |
| --- | --- | --- | --- |
| P2.1 | 同岛 N 实例（建议先 ≤5）+ 各自 transform | 多 SKU 同屏；各自可点选 | **须 ADR**（场景图边界） |
| P2.2 | per-mesh / per-material 换贴图 | 家具分区换皮；玩具换装 | 扩 IR + Present |
| P2.3 | 简单动画播放（clip 或关键帧） | 玩具开合；非物理；可暂停 | **须 ADR**；可后置 |

**出口**：搭配购轻量台；**仍非**整屋。

### P3 · 打印件格式（可选）

| ID | 交付 | 验收 | ADR |
| --- | --- | --- | --- |
| P3.1 | STL（或 OBJ）→ 与现 IR 对齐 | 无贴图纯色/线框可画；失败诚实 | **须 ADR**（另包或 `holm-gltf` 旁路） |
| P3.2 | 单位 / 包围盒回读 API | 业务画尺寸标注 | 小 API |

**默认建议**：业务离线/服务端转 glb，P3 可不做。

## 3. 依赖顺序

```text
P0.1 albedo  →  P0.2 展示模式  →  P0.3/P0.4
                    ↓
              P1.1 picking  →  P1.2/P1.3/P1.4
                    ↓
              P2.1 多实例  →  P2.2 分区换皮  →  (P2.3 动画)
                    ↓
              P3 仅当坚持原生 STL
```

禁止未做 P1 就开 P2 场景图。

## 4. 工程约束（硬）

1. 解析仍在 `holm-gltf`（或另解码包）；**kmp-wgpu 不懂 glTF**。  
2. GL + wgpu 双轨同契约；禁止 GLES 冒充 wgpu。  
3. 热路径禁止每帧重传整张贴图（0021）。  
4. 资源仍无 http。  
5. 每阶段四端验收表进 `docs/reviews/device-check-list/`。  
6. 能力变更先 ADR / 改 `00`，再编码。

## 5. Demo / 文档

| 阶段 | Demo | 文档 |
| --- | --- | --- |
| P0 | `holm_model`：换皮 + 线框/纯色 + 展厅灯 | guide + `holm_api` |
| P1 | 点选高亮 + 热点 toast/面板 | guide 互动节 |
| P2 | 2～3 件同屏 | 新 ADR + 本篇勾选 |
| P3 | STL 样本（若做） | 格式边界 |

## 6. 风险

| 风险 | 缓解 |
| --- | --- |
| 做成迷你引擎 | 本篇非目标；超 P2 另产品 |
| picking 四端不一致 | 同一射线伪代码；对拍表 |
| 多实例内存 | Caps 上限；默认 ≤5 |
| STL 膨胀解析层 | 优先业务转 glb |

## 7. 开放决策（开写前锁）

| ID | 问题 | 建议默认 |
| --- | --- | --- |
| Q1 | 线框用几何边还是 barycentric | barycentric（少改 mesh） |
| Q2 | picking 粒度：mesh vs primitive vs node | 先 mesh/node 名 |
| Q3 | 多实例是否新 Content 类型 | 先扩 `HolmModelContent`；炸了再 SceneContent |
| Q4 | STL 进仓否 | 默认否 |

---

**相关**：ADR 0016–0021 · [`04`](./04-scene-effects-3d.md) §4 · [`00`](./00-context-and-decisions.md) D15  
**上一总图**：[`06`](./06-implementation-roadmap.md)（底座/特效历史）
