package com.jlj.kuiklybase.holm.gltf

import cnames.structs.OH_DecodingOptions
import cnames.structs.OH_ImageSourceNative
import cnames.structs.OH_PixelmapNative
import cnames.structs.OH_Pixelmap_ImageInfo
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.UIntVar
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import ohos.image.IMAGE_SUCCESS_MIN
import ohos.image.Image_Size
import ohos.image.OH_DecodingOptions_Create
import ohos.image.OH_DecodingOptions_Release
import ohos.image.OH_DecodingOptions_SetDesiredSize
import ohos.image.OH_DecodingOptions_SetPixelFormat
import ohos.image.OH_ImageSourceNative_CreateFromData
import ohos.image.OH_ImageSourceNative_CreatePixelmap
import ohos.image.OH_ImageSourceNative_Release
import ohos.image.OH_PixelmapImageInfo_Create
import ohos.image.OH_PixelmapImageInfo_GetHeight
import ohos.image.OH_PixelmapImageInfo_GetWidth
import ohos.image.OH_PixelmapImageInfo_Release
import ohos.image.OH_PixelmapNative_GetArgbPixels
import ohos.image.OH_PixelmapNative_GetImageInfo
import ohos.image.OH_PixelmapNative_Release
import ohos.image.PIXEL_FORMAT_RGBA_8888_MIN

/** Ohos GLES 主线程拷贝上限；Tokyo 4096² 降到 2048²（≈16MB）。 */
private const val MAX_BASE_COLOR_EDGE = 2048u

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: Ohos 默认：PNG 走 common；JPEG 走 Image Kit CreateFromData。
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformDefaultGltfImageDecoder(): GltfImageDecoder =
    GltfImageDecoder { mimeType, bytes ->
        when (mimeType.lowercase()) {
            "image/png" -> GltfPngDecoder.decode(bytes)
            "image/jpeg", "image/jpg" -> decodeJpegViaImageSource(bytes)
            else -> throw GltfParseException("Unsupported image mime: $mimeType")
        }
    }

internal actual fun inflateZlib(zlibBytes: ByteArray): ByteArray =
    GltfZlibTinyInflate.inflateZlib(zlibBytes)

/**
 * Image Kit JPEG → RGBA；GetArgbPixels 为 A,R,G,B，再排成 GltfImage RGBA。
 */
@OptIn(ExperimentalForeignApi::class)
private fun decodeJpegViaImageSource(bytes: ByteArray): GltfImage {
    if (bytes.isEmpty()) {
        throw GltfParseException("JPEG bytes empty")
    }
    return memScoped {
        val sourcePtr = alloc<CPointerVar<OH_ImageSourceNative>>()
        val createRc = bytes.usePinned { pinned ->
            OH_ImageSourceNative_CreateFromData(
                pinned.addressOf(0).reinterpret(),
                bytes.size.toULong(),
                sourcePtr.ptr,
            )
        }
        if (createRc != IMAGE_SUCCESS_MIN || sourcePtr.value == null) {
            throw GltfParseException("OH_ImageSourceNative_CreateFromData failed rc=$createRc")
        }
        val source = sourcePtr.value!!
        try {
            val optPtr = alloc<CPointerVar<OH_DecodingOptions>>()
            if (OH_DecodingOptions_Create(optPtr.ptr) != IMAGE_SUCCESS_MIN || optPtr.value == null) {
                throw GltfParseException("OH_DecodingOptions_Create failed")
            }
            val options = optPtr.value!!
            try {
                OH_DecodingOptions_SetPixelFormat(options, PIXEL_FORMAT_RGBA_8888_MIN.toInt())
                val desired = alloc<Image_Size>()
                desired.width = MAX_BASE_COLOR_EDGE
                desired.height = MAX_BASE_COLOR_EDGE
                OH_DecodingOptions_SetDesiredSize(options, desired.ptr)
                val pmPtr = alloc<CPointerVar<OH_PixelmapNative>>()
                if (OH_ImageSourceNative_CreatePixelmap(source, options, pmPtr.ptr) != IMAGE_SUCCESS_MIN ||
                    pmPtr.value == null
                ) {
                    throw GltfParseException("OH_ImageSourceNative_CreatePixelmap failed")
                }
                val pixelmap = pmPtr.value!!
                try {
                    val pmInfoPtr = alloc<CPointerVar<OH_Pixelmap_ImageInfo>>()
                    if (OH_PixelmapImageInfo_Create(pmInfoPtr.ptr) != IMAGE_SUCCESS_MIN ||
                        pmInfoPtr.value == null
                    ) {
                        throw GltfParseException("OH_PixelmapImageInfo_Create failed")
                    }
                    val pmInfo = pmInfoPtr.value!!
                    try {
                        if (OH_PixelmapNative_GetImageInfo(pixelmap, pmInfo) != IMAGE_SUCCESS_MIN) {
                            throw GltfParseException("OH_PixelmapNative_GetImageInfo failed")
                        }
                        val wVar = alloc<UIntVar>()
                        val hVar = alloc<UIntVar>()
                        OH_PixelmapImageInfo_GetWidth(pmInfo, wVar.ptr)
                        OH_PixelmapImageInfo_GetHeight(pmInfo, hVar.ptr)
                        val outW = wVar.value.toInt().coerceAtLeast(1)
                        val outH = hVar.value.toInt().coerceAtLeast(1)
                        val sizeVar = alloc<ULongVar>()
                        sizeVar.value = (outW.toLong() * outH * 4L).toULong()
                        val argbBytes = UByteArray(outW * outH * 4)
                        val readRc = argbBytes.usePinned { pinned ->
                            OH_PixelmapNative_GetArgbPixels(
                                pixelmap,
                                pinned.addressOf(0).reinterpret(),
                                sizeVar.ptr,
                            )
                        }
                        if (readRc != IMAGE_SUCCESS_MIN) {
                            throw GltfParseException("GetArgbPixels failed rc=$readRc")
                        }
                        // GetArgbPixels：A,R,G,B → GltfImage RGBA
                        val rgba = ByteArray(outW * outH * 4)
                        var p = 0
                        var o = 0
                        repeat(outW * outH) {
                            val a = argbBytes[p].toByte()
                            rgba[o++] = argbBytes[p + 1].toByte()
                            rgba[o++] = argbBytes[p + 2].toByte()
                            rgba[o++] = argbBytes[p + 3].toByte()
                            rgba[o++] = a
                            p += 4
                        }
                        GltfImage(width = outW, height = outH, rgba = rgba)
                    } finally {
                        OH_PixelmapImageInfo_Release(pmInfo)
                    }
                } finally {
                    OH_PixelmapNative_Release(pixelmap)
                }
            } finally {
                OH_DecodingOptions_Release(options)
            }
        } finally {
            OH_ImageSourceNative_Release(source)
        }
    }
}
