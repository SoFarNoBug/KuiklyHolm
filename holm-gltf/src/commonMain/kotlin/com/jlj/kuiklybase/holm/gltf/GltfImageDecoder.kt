package com.jlj.kuiklybase.holm.gltf

import kotlin.concurrent.Volatile

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: 压缩贴图 → RGBA（ADR 0021）；业务可 GltfImageDecoders.setDefault 替换。
 */
fun interface GltfImageDecoder {
    /**
     * @param mimeType 如 `image/png` / `image/jpeg`
     * @throws GltfParseException 不支持或解码失败
     */
    fun decode(mimeType: String, bytes: ByteArray): GltfImage
}

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: 全局默认解码器槽；未 set 则用平台 Default。
 */
object GltfImageDecoders {
    @Volatile
    private var _override: GltfImageDecoder? = null

    fun setDefault(decoder: GltfImageDecoder?) {
        _override = decoder
    }

    fun get(): GltfImageDecoder = _override ?: platformDefaultGltfImageDecoder()
}

internal expect fun platformDefaultGltfImageDecoder(): GltfImageDecoder
