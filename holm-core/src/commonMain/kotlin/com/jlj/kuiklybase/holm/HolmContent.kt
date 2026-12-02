package com.jlj.kuiklybase.holm

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: 岛上「画什么」交付物（ADR 0016）；Surface 只挂 Content，不并列 fragmentShader。
 */
sealed interface HolmContent

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: 片元内容；renderer-gl=Shadertoy 正文；renderer-wgpu=WGSL 片元段。
 */
class HolmShaderContent(
    val source: String,
    val vertexSource: String = "",
    val warpAmount: Float = HolmSurfaceAttr.DEFAULT_WARP_AMOUNT,
    val scrollSpeed: Float = HolmSurfaceAttr.DEFAULT_SCROLL_SPEED,
) : HolmContent

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: 最小 glTF 英雄模型内容；真相机；可选轨道手势（ADR 0016）。
 */
class HolmModelContent private constructor(
    val assetPath: String?,
    val fileUri: String?,
    val bytes: ByteArray?,
    val albedoOverrideUri: String?,
    val solidColorRgba: FloatArray?,
    lights: List<HolmModelLight>,
    orbitEnabled: Boolean,
    yaw: Float,
    pitch: Float,
) : HolmContent {
    private var _orbitEnabled: Boolean = orbitEnabled
    private var _yaw: Float = yaw
    private var _pitch: Float = pitch
    private var _lights: List<HolmModelLight> = lights.take(MAX_LIGHTS)
    /** null = 用 glb materials[0]；非 null = 业务热覆盖（ADR 0021）。 */
    private var _metallicOverride: Float? = null
    private var _roughnessOverride: Float? = null

    val orbitEnabled: Boolean get() = _orbitEnabled
    val yaw: Float get() = _yaw
    val pitch: Float get() = _pitch
    val lights: List<HolmModelLight> get() = _lights
    val metallicOverride: Float? get() = _metallicOverride
    val roughnessOverride: Float? get() = _roughnessOverride

    fun setOrbitEnabled(enabled: Boolean) {
        _orbitEnabled = enabled
    }

    fun setYaw(value: Float) {
        _yaw = value
    }

    fun setPitch(value: Float) {
        _pitch = value
    }

    /** 热更新灯光；不触发 glTF 重载。空列表 = unlit。 */
    fun setLights(value: List<HolmModelLight>) {
        _lights = value.take(MAX_LIGHTS)
    }

    /** 热覆盖 metallic；不重载 glTF。传 null 恢复用文件值。 */
    fun setMetallic(value: Float?) {
        _metallicOverride = value?.coerceIn(0f, 1f)
    }

    /** 热覆盖 roughness；不重载 glTF。传 null 恢复用文件值。 */
    fun setRoughness(value: Float?) {
        _roughnessOverride = value?.coerceIn(0f, 1f)
    }

    companion object {
        const val MAX_LIGHTS: Int = 8

        fun fromAssets(
            path: String,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
        ): HolmModelContent = HolmModelContent(
            assetPath = path,
            fileUri = null,
            bytes = null,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights.take(MAX_LIGHTS),
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
        )

        fun fromFileUri(
            uri: String,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
        ): HolmModelContent = HolmModelContent(
            assetPath = null,
            fileUri = uri,
            bytes = null,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights.take(MAX_LIGHTS),
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
        )

        fun fromBytes(
            data: ByteArray,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
        ): HolmModelContent = HolmModelContent(
            assetPath = null,
            fileUri = null,
            bytes = data,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights.take(MAX_LIGHTS),
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
        )
    }
}

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: Model 方向光（业务可选；不配则 unlit）。
 */
data class HolmModelLight(
    val directionX: Float,
    val directionY: Float,
    val directionZ: Float,
    val colorR: Float = 1f,
    val colorG: Float = 1f,
    val colorB: Float = 1f,
    val intensity: Float = 1f,
)
