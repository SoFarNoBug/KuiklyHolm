package com.jlj.kuiklybase.holm

import com.jlj.kuiklybase.holm.gltf.GltfDocument
import com.jlj.kuiklybase.holm.gltf.GltfImage
import com.jlj.kuiklybase.holm.gltf.GltfImageDecoders
import com.jlj.kuiklybase.holm.gltf.GltfParseException

/**
 * @CreateDate: 2026/12/03
 * @Author: jlj
 * @Description: Model 展示 mode / 换皮 → Packed（ADR 0022）；各端 Present 共用。
 */
internal object HolmModelAppearance {
    fun modeInt(mode: HolmModelDisplayMode): Int =
        when (mode) {
            HolmModelDisplayMode.TEXTURED -> 0
            HolmModelDisplayMode.SOLID -> 1
            HolmModelDisplayMode.WIREFRAME -> 2
        }

    fun pack(
        doc: GltfDocument,
        content: HolmModelContent,
        albedoOverrideImage: GltfImage? = null,
    ): HolmModelMeshUpload.Packed {
        val mode = content.displayMode
        val solidColor =
            if (mode == HolmModelDisplayMode.SOLID) {
                content.solidColorRgba ?: HolmModelContent.DEFAULT_SOLID_COLOR
            } else {
                null
            }
        return HolmModelMeshUpload.pack(
            doc = doc,
            colorOverride = solidColor,
            metallicOverride = content.metallicOverride,
            roughnessOverride = content.roughnessOverride,
            albedoOverride = if (mode == HolmModelDisplayMode.TEXTURED) albedoOverrideImage else null,
            mode = mode,
        )
    }

    fun decodeAlbedoBytes(bytes: ByteArray): GltfImage {
        val mime = sniffMime(bytes)
            ?: throw GltfParseException("albedo override: unsupported image (need PNG/JPEG)")
        return try {
            GltfImageDecoders.get().decode(mime, bytes)
        } catch (t: Throwable) {
            throw GltfParseException("albedo override decode failed: ${t.message}", t)
        }
    }

    private fun sniffMime(bytes: ByteArray): String? {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png"
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        return null
    }
}
