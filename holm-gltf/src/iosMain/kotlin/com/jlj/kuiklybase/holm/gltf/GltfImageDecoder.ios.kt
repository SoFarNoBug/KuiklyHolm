package com.jlj.kuiklybase.holm.gltf

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageGetHeight
import platform.CoreGraphics.CGImageGetWidth
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.NSData
import platform.Foundation.create
import platform.UIKit.UIImage

/**
 * @CreateDate: 2026/12/02
 * @Author: jlj
 * @Description: iOS 默认解码：UIImage（PNG/JPEG）。
 */
@OptIn(ExperimentalForeignApi::class)
internal actual fun platformDefaultGltfImageDecoder(): GltfImageDecoder =
    GltfImageDecoder { mimeType, bytes ->
        val normalized = mimeType.lowercase()
        if (normalized != "image/png" && normalized != "image/jpeg" && normalized != "image/jpg") {
            throw GltfParseException("Unsupported image mime: $mimeType")
        }
        val data = bytes.usePinned { pinned ->
            NSData.create(bytes = pinned.addressOf(0), length = bytes.size.toULong())
        }
        val image = UIImage.imageWithData(data)
            ?: throw GltfParseException("UIImage decode failed for $mimeType")
        val cg = image.CGImage ?: throw GltfParseException("UIImage missing CGImage")
        val w = CGImageGetWidth(cg).toInt()
        val h = CGImageGetHeight(cg).toInt()
        if (w <= 0 || h <= 0) throw GltfParseException("UIImage bad size")
        val rgba = ByteArray(w * h * 4)
        val colorSpace = CGColorSpaceCreateDeviceRGB()
        val bitmapInfo =
            (kCGBitmapByteOrder32Big.toUInt() or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value)
        rgba.usePinned { pinned ->
            val ctx = CGBitmapContextCreate(
                data = pinned.addressOf(0),
                width = w.toULong(),
                height = h.toULong(),
                bitsPerComponent = 8u,
                bytesPerRow = (w * 4).toULong(),
                space = colorSpace,
                bitmapInfo = bitmapInfo,
            ) ?: throw GltfParseException("CGBitmapContextCreate failed")
            CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, w.toDouble(), h.toDouble()), cg)
            CGContextRelease(ctx)
        }
        GltfImage(width = w, height = h, rgba = rgba)
    }

internal actual fun inflateZlib(zlibBytes: ByteArray): ByteArray =
    GltfZlibTinyInflate.inflateZlib(zlibBytes)
