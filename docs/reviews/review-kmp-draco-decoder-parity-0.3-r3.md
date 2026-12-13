# Review · kmp-draco-decoder-parity-0.3 · r3

- 结论：打回
- 依据：上轮 [`review-kmp-draco-decoder-parity-0.3-r2.md`](review-kmp-draco-decoder-parity-0.3-r2.md)；Plan decoder 半边；[`lang_rust.md`](../skill-references/coding-norms/base/lang_rust.md)；`severity.md`
- 日期：2026-12-14
- 范围：同基线；对照整改：Ohos `aarch64-unknown-linux-ohos` 重编入库。Windows 无 Xcode，iOS 未重编。开卡：卡 B。

## 对照上轮

| 桶 ID | 状态 | 说明 |
|---|---|---|
| P0-crash（Android JNI） | 已关（r2） | 不变 |
| P0-crash（Ohos 缺 ABI 2） | 已关 | `dist/ohos` + `ohpm/src/main` so 2026-12-14 01:41；dynsym 含 `kmp_draco_decode_with_options` 与 `kmp_draco_decode_point_cloud*` |
| P0-crash（iOS 缺 ABI 2） | 未关 | `ios-arm64/libkmp_draco_native.a` 仍 2026-12-13 23:25；无 `*_with_options` / `decode_point_cloud`。本机 `cargo --target aarch64-apple-ios`：`xcrun`/`cc` 不存在 |
| P1-device-verify | 未关 | Android/Ohos 产物代码侧已新，装机未勾 |
| P1-unlisted skip / 其余 P2 | 已关（r2） | 不变 |

## P0

### P0-crash iOS 入库 `.a` 仍无 ABI 2 符号
- 证据：
  - `NativeDracoDecode.kt:66` / `:101` → `kmp_draco_decode_with_options` / `kmp_draco_decode_point_cloud_with_options`
  - `dist/ios/.../ios-arm64/libkmp_draco_native.a` 无上述符号，仅旧 `kmp_draco_decode`
- 影响：iosArm64 链接或缺符号崩溃。头文件已是 ABI 2。
- 处置：必修 — **在 Mac** 跑 `kmp-draco-native/build-ios.sh`，提交新 xcframework 后再复审。Windows 无法关此项。

## P1

### P1-device-verify（未关）
- 证据：单元测不加载 so；真机表未勾
- 影响：Android/Ohos 二进制已新，装机仍是放行条件
- 处置：必修 → [`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)
- 代码审不了：#1–#6 Android；#7 iOS（P0 未关勿宣称通过）；#8 Ohos 新 so 装 HAP

## P2

无。

## 规范候选观察

无新增。上轮「新脸配旧产物」对 **iOS** 仍未达标。不重复入池。

## 真机

有 `P1-device-verify`。可执行档：[`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)。**先关 iOS P0 再勾 #7。**

## Plan 对齐

Ohos 本地 ABI 2 已齐。iOS 入库产物仍与 nativeMain 契约矛盾。渠道不上架符合非目标。

## changelog

`CHANGELOG.md` 0.3.0 已记 Android/wasm/Ohos 重编及 iOS 须 Mac。审核员不代写。

## 待补桶

- `P1-result-swallowed`：上轮建议，非本轮开放项。
