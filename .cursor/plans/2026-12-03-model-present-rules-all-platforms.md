# Plan · Model Present 规则四端一次对齐（断根）

> 目标：切 mode / 切资产 / 贴图 residency **不再四端各修各的**。  
> 验收：Android / H5 / Ohos / iOS · gl + wgpu · 贴图↔纯色↔线框 ↔ 换模，行为一致。  
> 依据：ADR 0022；现状摸底见会话探索。

## 问题（为何反复修）

1. **pack SoT 已共享**（`HolmModelAppearance` / `HolmModelMeshUpload`），但 **Present 策略未共享**：`wantTex`、禁 clear、升沿灌图、mesh 取 pending 还是 currentPacked。
2. 各端漂移：
   - Ohos/iOS **wgpu** `upload`：`consumeSnapshot ?: currentPacked` → 换模 parse 未完时灌旧 mesh 并抬 `modelMeshUploaded` → **永远画旧模**。
   - iOS wgpu / 部分 GLES：solid/wire 仍 `clearBaseColor`。
   - Ohos GLES peek 绑 `packed.useTexture` 而非 live mode。
3. 修一端的 residency 时，常放大另一端的 upload 时序问题。

## 决策

| # | 决策 |
|---|---|
| D1 | 新增 **`HolmModelPresentRules`**（`modelPresentMain`），作为 Present **唯一策略 SoT**；`Appearance`/`MeshUpload` 仍管 pack/数学。 |
| D2 | **Mesh 接管**：Prefer **PendingOnly**（仅 `consumeSnapshot`）。无 pending → upload 返回 false，**不**回落 `currentPacked`。Hold-last = GPU 仍画上一帧，等新 pending。 |
| D3 | **贴图**：`wantTex = mode==TEXTURED && img!=null`；solid/wire **禁止**因 mode 清 GPU 贴图；仅「无任何图可驻留」才 clear。升沿 / texKey 变才 `setBaseColor`。 |
| D4 | **色**：SOLID 读 `Content.solidColorRgba`（或 DEFAULT）；WIRE → `WIRE_COLOR`；TEXTURED → packed 色。不依赖「上次 pack 的 mode」。 |
| D5 | 四端 **wgpu + GLES** 调用方一律改调 Rules；禁止再复制 if 链。Ohos C++ 仍持 `modelMeshUploaded`，但 **仅 upload==1 才置 true**；有 pending 则持续尝试。 |
| D6 | **非目标本单**：fwidth 线宽、MSAA 再调、抽 kmp-wgpu API；文档只 append changelog + 真机表勾选说明。 |

## 共享 API（落盘形状）

`KuiklyHolmCore/src/modelPresentMain/.../HolmModelPresentRules.kt`：

- `wantTexture(mode, img)`
- `drawColor(mode, packedColor, solidColor)` / `frameLit(mode, lit)`
- `shouldClearBaseColor(wantTex, img)` → 仅 `!wantTex && img==null`
- `baseColorAction(wantTex, img, lastWantTex, lastKey)` → Upload | Keep | None
- `takePendingMesh(pending)` — **无 current 回落**（或显式 `MeshTakePolicy.PendingOnly` 为唯一默认）

## 改动面（按端）

### 0. Shared
- [ADD] `HolmModelPresentRules.kt`
- [MODIFY] 若需：ADR 0022 Consequences 补一句「Present 策略 SoT = PresentRules」

### 1. Ohos（当前用户痛点）
- [MODIFY] `HolmWgpuOhosBridge.uploadModelMeshes`：只 `consumeSnapshot`；禁 clear；tex 走 Rules
- [MODIFY] `HolmWgpuOhosBridge.presentModelFrame`：已部分对齐 → 全部改调 Rules
- [MODIFY] `holm_xc_plugin.cpp`：`upload==1` 才 `modelMeshUploaded=true`；TryComplete 同理；可选：有 peek pending 则无视旧 flag 再试
- [MODIFY] GLES `peekBaseColor` / Apply：useTex 用 live mode（`wantTexture`），勿清驻留贴图

### 2. iOS
- [MODIFY] `HolmWgpuIosBridge.uploadModelMeshes`：PendingOnly + 禁 clear；对齐 Ohos
- [MODIFY] `HolmWgpuIosBridge.presentModelFrame`：每帧 wantTex / rising-edge / drawColor（对齐 Android）
- [MODIFY] GLES host 清贴图路径：solid/wire 不 clear

### 3. Android
- [MODIFY] `KRHolmSurfaceView.pushModelFrameToPass` / hot path：改为调 Rules（行为应已接近 SoT，收敛重复）
- [MODIFY] GLES：确认采样绑 mode 而非 packed.useTexture（已大体如此则只换调用）

### 4. H5
- [MODIFY] `KRHolmSurfaceView.pushModelFrameToPass` / `commitModelAppearance`：调 Rules；补 rising-edge（与 Android 一致）
- WebGL：禁因 mode clear（若仍有）

### 5. 文档 / 验收
- [MODIFY] `docs/specs/holm-model-p0-showcase/changelog.md`
- [MODIFY] `docs/guide.md` 避坑一行；H5/Ohos runbook 指向 PresentRules
- [MODIFY] `docs/reviews/device-check-list/holm-model-p0-showcase.md` 增「四端 mode×换模」勾选

## 实现顺序

1. Shared `HolmModelPresentRules` + 单元可测的纯函数（无平台 API）
2. Ohos wgpu upload/pending + C++ flag（先消「切模型旧模」）
3. iOS wgpu 对齐（同构 bug）
4. Android / H5 收敛到 Rules（防再漂移）
5. Ohos/iOS GLES 清贴图 / wantTex
6. 四端装包冒烟清单交给用户勾

## 验收（人工）

每端 ×（gl + wgpu）：

1. 贴图 → 纯色 → 线框 → 贴图，连续多次，无「卡住/白模」
2. 换资产（Flamingo→Duck→Tokyo…）：上一帧可停，**新模到齐后必须换成新模**，不得永久旧模
3. 换模过程中切 mode：新模就绪后 mode 正确
4. gl↔wgpu 切轨后贴图仍在（既有 residency 不回退）

## 风险

- PendingOnly 下首帧若误在 ready 前 upload，可能短暂无 mesh；须保证 handoff 置 pending 与 `isReady` 同序（现状 attach 成功即有 pending）。
- 四端同改 diff 大：按上面顺序提交/自测，避免一次不可回滚。

## 确认后执行

用户回复 **「执行」/「按计划执行」/ 1** 后开工；编码走 ohos+android+ios skills（多端）+ 确认闸已放行。

## 执行状态（2026-12-03）

- Shared + Android/H5/Ohos/iOS 代码已落；Android+JS+OhosArm64+iOSArm64 编译过；Ohos HAP 装真机。
- 验收：真机表 #2/#4/#4b 待用户勾。
