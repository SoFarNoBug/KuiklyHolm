package com.jlj.kuiklybase.holm.gltf

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: H5 默认：PNG 走 common；JPEG 走 Worker/自定义解码器。
 */
internal actual fun platformDefaultGltfImageDecoder(): GltfImageDecoder =
    GltfImageDecoder { mimeType, bytes ->
        when (mimeType.lowercase()) {
            "image/png" -> GltfPngDecoder.decode(bytes)
            "image/jpeg", "image/jpg" ->
                throw GltfParseException(
                    "H5 default decoder has no sync JPEG; set GltfImageDecoders or use Worker",
                )
            else -> throw GltfParseException("Unsupported image mime: $mimeType")
        }
    }

internal actual fun inflateZlib(zlibBytes: ByteArray): ByteArray =
    GltfZlibTinyInflate.inflateZlib(zlibBytes)
