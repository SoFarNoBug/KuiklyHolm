package com.jlj.kuiklybase.holm

import com.jlj.kuiklybase.holm.gltf.GltfImage

/**
 * @CreateDate: 2026/12/03
 * @Author: jlj
 * @Description: Model Present 策略 SoT（ADR 0022）— mode / 贴图 residency / mesh pending；四端共用，禁止再复制 if 链。
 */
internal object HolmModelPresentRules {
    enum class BaseColorAction {
        /** 调用 setBaseColorRgba */
        Upload,
        /** GPU 已有正确贴图，保持 */
        KeepResident,
        /** 无图可驻留时 clear；solid/wire 有图时勿 clear */
        ClearIfNoImage,
        /** 无操作 */
        None,
    }

    fun modeFromInt(mode: Int): HolmModelDisplayMode =
        when (mode) {
            1 -> HolmModelDisplayMode.SOLID
            2 -> HolmModelDisplayMode.WIREFRAME
            else -> HolmModelDisplayMode.TEXTURED
        }

    fun wantTexture(mode: HolmModelDisplayMode, img: GltfImage?): Boolean =
        mode == HolmModelDisplayMode.TEXTURED && img != null

    fun wantTexture(modeInt: Int, img: GltfImage?): Boolean =
        wantTexture(modeFromInt(modeInt), img)

    fun frameLit(mode: HolmModelDisplayMode, lit: Boolean): Boolean =
        lit && mode != HolmModelDisplayMode.WIREFRAME

    fun frameLit(modeInt: Int, lit: Boolean): Boolean =
        frameLit(modeFromInt(modeInt), lit)

    /**
     * 写入 [out]（长度≥4）；WIRE / SOLID / TEXTURED。
     * @return [out]
     */
    fun fillDrawColor(
        out: FloatArray,
        mode: HolmModelDisplayMode,
        packedColor: FloatArray?,
        solidColor: FloatArray?,
        intensity: Float = 1f,
    ): FloatArray {
        require(out.size >= 4)
        when (mode) {
            HolmModelDisplayMode.WIREFRAME -> {
                val w = HolmModelMeshUpload.WIRE_COLOR
                out[0] = w[0]
                out[1] = w[1]
                out[2] = w[2]
                out[3] = w[3]
            }
            HolmModelDisplayMode.SOLID -> {
                val s = solidColor?.takeIf { it.size >= 4 }
                    ?: HolmModelContent.DEFAULT_SOLID_COLOR
                out[0] = s[0] * intensity
                out[1] = s[1] * intensity
                out[2] = s[2] * intensity
                out[3] = s[3]
            }
            HolmModelDisplayMode.TEXTURED -> {
                val c = packedColor?.takeIf { it.size >= 4 }
                    ?: floatArrayOf(1f, 1f, 1f, 1f)
                out[0] = c[0] * intensity
                out[1] = c[1] * intensity
                out[2] = c[2] * intensity
                out[3] = c[3]
            }
        }
        return out
    }

    fun fillDrawColor(
        out: FloatArray,
        modeInt: Int,
        packedColor: FloatArray?,
        solidColor: FloatArray?,
        intensity: Float = 1f,
    ): FloatArray =
        fillDrawColor(
            out,
            modeFromInt(modeInt),
            packedColor,
            solidColor,
            intensity,
        )

    /** 仅「无图可驻留」才允许 clear；solid/wire 有图禁止 clear。 */
    fun shouldClearBaseColor(wantTex: Boolean, img: GltfImage?): Boolean =
        !wantTex && img == null

    fun texKey(img: GltfImage): Int =
        31 * img.width + 37 * img.height + img.rgba.size

    /**
     * @param texKeyIdentity 额外身份（Android `identityHashCode(rgba)` / JS `rgba.hashCode()`）；
     *   与 [texKey] 合成比较键。传 0 则只用宽高+size。
     */
    fun baseColorAction(
        wantTex: Boolean,
        img: GltfImage?,
        lastWantTex: Boolean,
        lastKey: Int,
        texKeyIdentity: Int = 0,
    ): BaseColorAction {
        if (wantTex && img != null) {
            val key = texKey(img) + 17 * texKeyIdentity
            val rising = !lastWantTex
            return if (rising || key != lastKey) BaseColorAction.Upload else BaseColorAction.KeepResident
        }
        return if (shouldClearBaseColor(wantTex, img)) {
            BaseColorAction.ClearIfNoImage
        } else {
            BaseColorAction.None
        }
    }

    /** Mesh 只取 pending；无则 null（禁止回落 currentPacked）。 */
    fun <T> takePendingOnly(pending: T?): T? = pending
}
