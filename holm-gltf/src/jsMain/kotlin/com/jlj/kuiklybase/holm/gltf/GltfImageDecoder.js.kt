package com.jlj.kuiklybase.holm.gltf

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: H5 默认 sync：仅 PNG。JPEG 由 HolmJsModelPresenter createImageBitmap 注入 decoder。
 */
internal actual fun platformDefaultGltfImageDecoder(): GltfImageDecoder =
    GltfImageDecoder { mimeType, bytes ->
        when (mimeType.lowercase()) {
            "image/png" -> GltfPngDecoder.decode(bytes)
            "image/jpeg", "image/jpg" ->
                throw GltfParseException(
                    "H5 sync decoder has no JPEG; Presenter must inject createImageBitmap decode",
                )
            else -> throw GltfParseException("Unsupported image mime: $mimeType")
        }
    }

internal actual fun inflateZlib(zlibBytes: ByteArray): ByteArray =
    GltfZlibTinyInflate.inflateZlib(zlibBytes)
