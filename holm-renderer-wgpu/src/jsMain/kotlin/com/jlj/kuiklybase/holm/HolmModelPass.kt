package com.jlj.kuiklybase.holm

import com.jlj.kmp.wgpu.surface.ModelPass
import org.w3c.dom.HTMLCanvasElement

/**
 * @CreateDate: 2026/11/19
 * @Author: jlj
 * @Description: Holm 网格 Present 薄包（H5）；底层 [ModelPass]，非 FullscreenPass。
 */
class HolmModelPass private constructor(
    private val _pass: ModelPass,
) {
    val handle: dynamic get() = _pass.handle

    fun resize(width: Int, height: Int) {
        _pass.resize(width, height)
    }

    fun setMeshes(verts: FloatArray, indices: IntArray): Boolean =
        _pass.setMeshes(verts, indices)

    fun setFrame(mvp: FloatArray, color: FloatArray, lit: Boolean, lightDir: FloatArray) {
        _pass.setFrame(mvp, color, lit, lightDir)
    }

    fun setMaterial(metallic: Float, roughness: Float) {
        _pass.setMaterial(metallic, roughness)
    }

    fun setEye(eye: FloatArray) {
        _pass.setEye(eye)
    }

    fun setLights(dirs: FloatArray, colors: FloatArray, intensities: FloatArray) {
        _pass.setLights(dirs, colors, intensities)
    }

    fun setBaseColorRgba(rgba: ByteArray, width: Int, height: Int): Boolean =
        _pass.setBaseColorRgba(rgba, width, height)

    fun clearBaseColor() {
        _pass.clearBaseColor()
    }

    fun setDisplayMode(mode: Int) {
        _pass.setDisplayMode(mode)
    }

    fun setUseTexture(useTex: Boolean) {
        _pass.setUseTexture(useTex)
    }

    fun setPlaying(playing: Boolean) {
        _pass.setPlaying(playing)
    }

    fun tick(dtSecs: Float): Boolean = _pass.tick(dtSecs)

    fun backendId(): String = _pass.backendId()

    fun lastErrorCode(): String = _pass.lastErrorCode()

    fun lastErrorMessage(): String = _pass.lastErrorMessage()

    fun drainErrors(): List<Pair<String, String>> = _pass.drainErrors()

    fun destroy() {
        _pass.destroy()
    }

    companion object {
        fun create(
            canvas: HTMLCanvasElement,
            width: Int,
            height: Int,
            onSuccess: (HolmModelPass) -> Unit,
            onError: (String) -> Unit,
        ) {
            ModelPass.create(canvas, width, height, onSuccess = { pass ->
                onSuccess(HolmModelPass(pass))
            }, onError = onError)
        }
    }
}
