# 真机可执行档 · kmp-draco-decoder-parity-0.3

- 关联报告：`review-kmp-draco-decoder-parity-0.3.md` · r2 · r3
- 包名 / 入口：`DracoDecodeInstrumentedTest` 或 Demo `Draco.decode` / `Draco.decodePointCloud`
- 前置条件：
  - Android so 已重编（r2）；Ohos so 已重编（r3，含 `kmp_draco_decode_with_options`）
  - **仍须关 r3 P0**：Mac `./build-ios.sh` 后再跑 #7
  - 夹具：`tokyo_prim0.drc` + `tiny_pc.drc`
  - 不跑渠道发版

## 步骤

| # | 操作 | 类型 | 期望 |
|---|---|---|---|
| 1 | 装含新 so 的 Debug，跑 `tokyoPrim0_decode_hasPositions` | assert | 不 `UnsatisfiedLinkError`；`numPoints>0`；POSITION float 非空 |
| 2 | 同进程 `Draco.decodePointCloud(tokyoBytes)` | assert | 抛 `DracoDecodeException` |
| 3 | `Draco.decodePointCloud(tiny_pc.drc)` | assert | `numPoints==3`；POSITION 9 floats |
| 4 | `Draco.decode(tiny_pc.drc)` | assert | 抛 `DracoDecodeException` |
| 5 | Tokyo + `DecodeOptions(skip POSITION)` | assert | `values` 空；`rawValues` 长度 = `numPoints*3`（或显式失败） |
| 6 | 空 `ByteArray` `decode` | assert | `DracoDecodeException` |
| 7 | iOS：链 **新** xcframework 后 `Draco.decode(tokyo)` | assert | 链接过；`numPoints>0` |
| 8 | Ohos：新 so 后 `Draco.decode` / `decodePointCloud` | assert | 不缺 C 符号；种类喂反抛错 |

类型合法值：`tap` `assert` `scroll` `input` `wait` `screenshot` `track_logcat` `navigate`

## 本轮勾选（r3）

| # | 结果 | 备注 |
|---|---|---|
| 1–6 | 未跑 | Android so 已入库 |
| 7 | 未跑 | iOS `.a` 仍无 ABI 2（P0） |
| 8 | 未跑 | Ohos so 已入库，未装 HAP |

## 覆盖对照

| 审查缺口 | 本表步骤 |
|---|---|
| JNI 新签名 | #1 |
| 种类喂反 | #2 #4 |
| 点云 | #3 |
| skip | #5 |
| 空缓冲 | #6 |
| iOS ABI 2 | #7 |
| Ohos ABI 2 | #8 |
