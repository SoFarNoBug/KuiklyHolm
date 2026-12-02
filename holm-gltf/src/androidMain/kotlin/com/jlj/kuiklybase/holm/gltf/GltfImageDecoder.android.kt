package com.jlj.kuiklybase.holm.gltf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.util.zip.Inflater

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: Android 默认解码：BitmapFactory（PNG/JPEG）。
 */
internal actual fun platformDefaultGltfImageDecoder(): GltfImageDecoder =
    GltfImageDecoder { mimeType, bytes ->
        val normalized = mimeType.lowercase()
        if (normalized != "image/png" && normalized != "image/jpeg" && normalized != "image/jpg") {
            throw GltfParseException("Unsupported image mime: $mimeType")
        }
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            ?: throw GltfParseException("BitmapFactory failed for $mimeType")
        val w = bmp.width
        val h = bmp.height
        val argb = IntArray(w * h)
        bmp.getPixels(argb, 0, w, 0, 0, w, h)
        if (bmp.config != Bitmap.Config.ARGB_8888) {
            bmp.recycle()
        } else {
            bmp.recycle()
        }
        val rgba = ByteArray(w * h * 4)
        var o = 0
        for (px in argb) {
            rgba[o++] = ((px ushr 16) and 0xff).toByte()
            rgba[o++] = ((px ushr 8) and 0xff).toByte()
            rgba[o++] = (px and 0xff).toByte()
            rgba[o++] = ((px ushr 24) and 0xff).toByte()
        }
        GltfImage(width = w, height = h, rgba = rgba)
    }

internal actual fun inflateZlib(zlibBytes: ByteArray): ByteArray {
    val inflater = Inflater()
    inflater.setInput(zlibBytes)
    val out = ByteArrayOutputStream(zlibBytes.size * 2)
    val buf = ByteArray(8192)
    try {
        while (!inflater.finished()) {
            val n = inflater.inflate(buf)
            if (n == 0) {
                if (inflater.needsInput()) break
            } else {
                out.write(buf, 0, n)
            }
        }
    } catch (t: Throwable) {
        throw GltfParseException("zlib inflate failed: ${t.message}", t)
    } finally {
        inflater.end()
    }
    return out.toByteArray()
}
