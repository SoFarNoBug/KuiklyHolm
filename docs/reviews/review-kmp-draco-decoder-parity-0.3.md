# Review · kmp-draco-decoder-parity-0.3

- 结论：打回
- 依据：Plan「kmp-draco decoder 半边对齐（0.3.0）」；规范全文 [`lang_rust.md`](../skill-references/coding-norms/base/lang_rust.md)（用户点名）；定级 `severity.md`
- 日期：2026-12-14
- 范围：`kmp-draco-native` Rust（`decode.rs` / `c_api.rs` / `android_jni.rs` / `wasm_exports.rs`）+ 入库 `jniLibs` / 头文件。Kotlin 脸仅作 JNI 契约对照。不含渠道上架。

## P0

### P0-crash JNI 脸与入库 `.so` 签名不一致
- 证据：
  - `kmp-draco/src/androidMain/kotlin/com/jlj/kmp/draco/DracoPlatform.android.kt:38-41` — `nativeDecode(ByteArray, Int)` + 新增 `nativeDecodePointCloud`
  - `kmp-draco-native/src/android_jni.rs:186-191` — `Java_…_nativeDecode` 现为 `(bytes, skip_attr_mask)`
  - `kmp-draco/src/androidMain/jniLibs/arm64-v8a/libkmp_draco_native.so` mtime **2026-12-13 23:25**（本波 Rust 改在其后，未重编入库）
- 影响：Android 加载库后 `Draco.decode` 走 JNI 必 `UnsatisfiedLinkError`（旧 so 只有单参 `nativeDecode`）。主路径可达。
- 处置：必修 — 同单 `build-android` 把 ABI 2 so 写回 `jniLibs`；instrumented Tokyo + 点云各跑一次。

## P1

### P1-plan-soft-drift 四端 native 产物未随 ABI 2 重编
- 证据：入库 Android `.so` 仍旧；`dist/wasm` 仅同步了 glue.js，wasm 本体未随 `wasm_exports` 重编；iOS xcframework / Ohos `.so` 本波无新构建记录。Plan 切片 2–3 要求 C/JNI/wasm 对齐 ABI 2。
- 影响：`cargo test --lib` 与 `:kmp-draco:testDebugUnitTest` 绿，但装机/H5/iOS/Ohos 仍吃旧 native。
- 处置：必修 — 四脚本重编后再宣称 0.3 本地可用；渠道仍可另单。

### P1-unlisted skip 路径吞掉 `read_values` 失败
- 证据：`kmp-draco-native/src/decode.rs:201-247` — `read_raw_i32s` 对各整数类型 `unwrap_or_default()`；失败则 `values` 与 `raw_values` 皆空，decode 仍 `Ok`。
- 影响：`DecodeOptions` skip 主语义（整数 + transform）可静默交出空缓冲；不是必崩，但是新路径功能假成功。`lang_rust` §6 / C-QUESTION-MARK：库路径应用 `Result`/`?`，勿把失败抹成空。
- 处置：必修 — skip 且读失败应 `Err(DecodeError)`，不要 `unwrap_or_default`。
- 待补桶建议：`P1-result-swallowed`（库路径把 `Result` 抹成空集合当成功）

### P1-device-verify 点云 / skip / ABI 2 装机未证
- 缺口：代码审无法替代「重编 so 后 JNI 能解 Tokyo、能解 tiny_pc、种类喂反抛错、skip POSITION 有 raw」。单元测不加载 `.so`。
- 可执行档：[`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)
- 处置：必修（放行条件）— 先关 P0 再跑表。

## P2

### P2-unsafe-lifetime `decode_slice` 伪 `'static`
- 证据：`kmp-draco-native/src/c_api.rs:51-56` — `from_raw_parts` 标成 `&'static [u8]`，缓冲实为调用方、仅本次 decode 有效。`lang_rust` §5：禁止用假生命周期把非 `'static` 说成 `'static`（后续若缓存该 slice 即 UB）。
- 处置：建议 — 改成在 `catch_unwind` 闭包内带真实生命周期，或立刻 `to_vec()`。

### P2-unsafe-no-safety FFI `unsafe` 块无调用方不变量注释
- 证据：`c_api.rs:44-47` `copy_cstr`；`51-56` `decode_slice`；`68-72` `with_mesh_attr`；`android_jni.rs:193` `JByteArray::from_raw`。`lang_rust` 判据：`unsafe fn` 无 Safety 为 FAIL；此处是安全 fn 内的 `unsafe` 块，同等应写清「指针非空 / 长度有效 / mesh 未 free」。
- 处置：建议 — 每块上方 1～3 行不变量；公开 `extern "C"` 在头文件写清 free 前指针有效。

### P2-c-metadata `Cargo.toml` 缺 `repository`
- 证据：`kmp-draco-native/Cargo.toml:1-8` 有 description/license，无 `repository`（C-METADATA）。
- 处置：可选。

### P2-int-truncation skip 路径 `i64`/`u64`/`u32` as `i32`
- 证据：`decode.rs:228-245`
- 处置：可选 — 文档标明截断，或 skip 只保证 32-bit 整数。

### P2-fmt-clippy-unverified 本机无 rustfmt/clippy
- 证据：toolchain 未装 `rustfmt`/`clippy`，未跑 `cargo fmt --check`。`lang_rust` §1 以 rustfmt 为准。
- 处置：建议 — CI/本机装组件后再扫。

## 规范候选观察

- [ ] Kotlin `external` / JNI 符号签名一变，必须同单重编并提交对应 `.so`/wasm/xcframework；禁止新脸配旧产物｜2026-12-14｜自评：未达标（本单 P0-crash）
- [ ] FFI 缓冲不得标成 `&'static`；`from_raw_parts` 生命周期须等于调用方指针｜2026-12-14｜自评：未达标（P2-unsafe-lifetime）
- [ ] skip/raw 等可选解码路径禁止 `unwrap_or_default` 把 `Result` 变成空成功｜2026-12-14｜自评：未达标（P1-unlisted）

## 真机

挂 `P1-device-verify`。可执行档：[`device-check-list/kmp-draco-decoder-parity-0.3.md`](device-check-list/kmp-draco-decoder-parity-0.3.md)。**先关 P0（重编 so）再跑。**

## Plan 对齐

点云入口、`DecodeOptions`、metadata、`draco-core` 2.6、ADR 0003 文档面已落到源码。硬缺口：入库 native 未跟 ABI 2；skip 失败被吞。渠道不上架符合 Plan 非目标。

## changelog

kmp-draco 根 `CHANGELOG.md` 已有 0.3.0 开发中条目（审核员不代写）。请码农确认与实现同步。

## 待补桶

- `P1-result-swallowed`：库路径把 `Result` 抹成空集合且仍返回成功（本单 skip `read_raw_i32s`）。
