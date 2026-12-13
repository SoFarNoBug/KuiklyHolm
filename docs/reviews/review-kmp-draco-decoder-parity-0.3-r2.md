# Review · kmp-draco-decoder-parity-0.3 · r2

- 结论：打回
- 依据：上轮 [`review-kmp-draco-decoder-parity-0.3.md`](review-kmp-draco-decoder-parity-0.3.md)；Plan decoder 半边；[`lang_rust.md`](../skill-references/coding-norms/base/lang_rust.md)；`severity.md`
- 日期：2026-12-14
- 范围：同基线；对照整改：skip `Result`、FFI 生命周期、Android so / wasm 重编。不含渠道上架。开卡：卡 B（JNI/C ABI 接线）。

## 对照上轮

| 桶 ID | 状态 | 说明 |
|---|---|---|
| P0-crash（Android JNI vs 旧 so） | 已关 | `jniLibs/.../libkmp_draco_native.so` 2026-12-14 01:26；dynsym 含 `nativeDecode` + `nativeDecodePointCloud` |
| P1-plan-soft-drift（四端未重编） | 部分关 / 升 P0 | Android + wasm 已重编；iOS `.a` / Ohos `.so` 仍 2026-12-13 23:25，且**无** ABI 2 符号 → 升为下条 P0 |
| P1-unlisted（skip `unwrap_or_default`） | 已关 | `read_raw_i32s` → `Result`；读失败 / 非整数 / 超 i32 均 `Err`；Tokyo skip 单测有 raw |
| P1-device-verify | 未关 | 新 Android so 仍未装机勾表 |
| P2-unsafe-lifetime | 已关 | `decode_slice<'a>`，非 `'static` |
| P2-unsafe-no-safety | 已关 | `unsafe fn` 有 Safety；JNI `from_raw` 有不变量；头文件写明 getter 有效至 free |
| P2-c-metadata | 已关 | `Cargo.toml` `repository` |
| P2-int-truncation | 已关 | `i32::try_from`，溢出 `Err` |
| P2-fmt-clippy-unverified | 已关 | 本机 `cargo fmt` + `clippy --lib -D warnings` |
| P0-crash（iOS/Ohos 缺 ABI 2 符号） | 新开 | 见 P0 |

## P0

### P0-crash iOS/Ohos 入库 native 无 ABI 2 符号
- 证据：
  - `NativeDracoDecode.kt:66` / `:101` 只调 `kmp_draco_decode_with_options` / `kmp_draco_decode_point_cloud_with_options`
  - `dist/ios/.../ios-arm64/libkmp_draco_native.a` 与 `dist/ohos/arm64-v8a/libkmp_draco_native.so` mtime **2026-12-13 23:25**；字节内 **无** `kmp_draco_decode_with_options` / `kmp_draco_decode_point_cloud`，仅有旧 `kmp_draco_decode`
- 影响：iOS 链静态库 / Ohos 调 C ABI 时缺符号（链接失败或装载后崩）。与上轮 Android JNI 同类，Android 已关、这两端未关。头文件已是 ABI 2，二进制不是。
- 处置：必修 — Mac 跑 `build-ios.sh`、带 Ohos NDK 跑 `build-ohos.sh`，提交新 `.a`/`.so` 后再复审。

## P1

### P1-device-verify（未关）Android 点云 / skip / 新 JNI 未装机
- 证据：`cargo test --lib` 11 过，不加载 `jniLibs` so；instrumented / 真机表未勾
- 影响：Android P0 代码侧已关，装机仍是放行条件
- 处置：必修 → [`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)
- 代码审不了：#1 新 so 不解链；#2–#4 种类喂反与 tiny_pc；#5 skip raw；#6 空缓冲

## P2

无。

## 规范候选观察

无新增。上轮三条仍有效：iOS/Ohos 继续「新脸配旧产物」。不重复入池。

## 真机

有 `P1-device-verify`。可执行档：[`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)。**先关本轮 P0（重编 iOS/Ohos native）再跑 Android 表。**

## Plan 对齐

点云 / `DecodeOptions` / metadata / skip fail-loud / Android·wasm ABI 2 已齐。iOS/Ohos 入库产物仍是 0.2 脸，与 nativeMain 契约矛盾。渠道不上架仍符合非目标。

## changelog

kmp-draco 根 `CHANGELOG.md` 0.3.0 已含 skip/`'static` FIX。审核员不代写。

## 待补桶

- `P1-result-swallowed`（上轮建议，本轮 skip 已关）：库路径把 `Result` 抹成空成功 — 仍建议补表，非本轮开放项。
