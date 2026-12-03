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
 * @Description: 最小 glTF 英雄模型内容；真相机；可选轨道手势（ADR 0016 / 0021 / 0022）。
 */
class HolmModelContent private constructor(
    val assetPath: String?,
    val fileUri: String?,
    val bytes: ByteArray?,
    albedoOverrideUri: String?,
    solidColorRgba: FloatArray?,
    lights: List<HolmModelLight>,
    orbitEnabled: Boolean,
    yaw: Float,
    pitch: Float,
    displayMode: HolmModelDisplayMode,
) : HolmContent {
    private var _orbitEnabled: Boolean = orbitEnabled
    private var _yaw: Float = yaw
    private var _pitch: Float = pitch
    private var _lights: List<HolmModelLight> = lights.take(MAX_LIGHTS)
    /** null = 用 glb materials[0]；非 null = 业务热覆盖（ADR 0021）。 */
    private var _metallicOverride: Float? = null
    private var _roughnessOverride: Float? = null
    private var _displayMode: HolmModelDisplayMode = displayMode
    private var _solidColorRgba: FloatArray? =
        solidColorRgba?.takeIf { it.size >= 4 }?.copyOf(4)
    private var _albedoOverrideUri: String? = albedoOverrideUri?.takeIf { it.isNotBlank() }
    private var _albedoOverrideBytes: ByteArray? = null
    private var _albedoGeneration: Int = if (_albedoOverrideUri != null) 1 else 0

    val orbitEnabled: Boolean get() = _orbitEnabled
    val yaw: Float get() = _yaw
    val pitch: Float get() = _pitch
    val lights: List<HolmModelLight> get() = _lights
    val metallicOverride: Float? get() = _metallicOverride
    val roughnessOverride: Float? get() = _roughnessOverride
    val displayMode: HolmModelDisplayMode get() = _displayMode
    /** 当前 solid 色；mode=solid 时 Present 使用。 */
    val solidColorRgba: FloatArray? get() = _solidColorRgba
    val albedoOverrideUri: String? get() = _albedoOverrideUri
    val albedoOverrideBytes: ByteArray? get() = _albedoOverrideBytes
    /** 换皮世代；Present dirty 用。 */
    val albedoGeneration: Int get() = _albedoGeneration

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

    /** 热切展示模式；不重载 mesh / 不丢 orbit（ADR 0022）。 */
    fun setDisplayMode(mode: HolmModelDisplayMode) {
        _displayMode = mode
    }

    /** solid 模式颜色；null 用默认灰。不自动改 mode。 */
    fun setSolidColor(rgba: FloatArray?) {
        _solidColorRgba = rgba?.takeIf { it.size >= 4 }?.copyOf(4)
    }

    /**
     * 热换皮 URI（assets / file://）；null 清除 URI 侧 override。
     * 仅 textured 生效；失败由 Present 报 MODEL_LOAD。
     */
    fun setAlbedoOverrideUri(uri: String?) {
        _albedoOverrideUri = uri?.takeIf { it.isNotBlank() }
        _albedoOverrideBytes = null
        _albedoGeneration += 1
    }

    /**
     * 热换皮 PNG/JPEG bytes；null 清除 bytes 侧（若无 URI 则恢复 glb 贴图）。
     */
    fun setAlbedoOverrideBytes(data: ByteArray?) {
        _albedoOverrideBytes = data?.takeIf { it.isNotEmpty() }?.copyOf()
        if (_albedoOverrideBytes != null) {
            _albedoOverrideUri = null
        }
        _albedoGeneration += 1
    }

    companion object {
        const val MAX_LIGHTS: Int = 8
        val DEFAULT_SOLID_COLOR: FloatArray = floatArrayOf(0.72f, 0.72f, 0.74f, 1f)

        fun fromAssets(
            path: String,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
            displayMode: HolmModelDisplayMode? = null,
        ): HolmModelContent = create(
            assetPath = path,
            fileUri = null,
            bytes = null,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights,
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
            displayMode = displayMode,
        )

        fun fromFileUri(
            uri: String,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
            displayMode: HolmModelDisplayMode? = null,
        ): HolmModelContent = create(
            assetPath = null,
            fileUri = uri,
            bytes = null,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights,
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
            displayMode = displayMode,
        )

        fun fromBytes(
            data: ByteArray,
            albedoOverrideUri: String? = null,
            solidColorRgba: FloatArray? = null,
            lights: List<HolmModelLight> = emptyList(),
            orbitEnabled: Boolean = true,
            yaw: Float = 0f,
            pitch: Float = 0f,
            displayMode: HolmModelDisplayMode? = null,
        ): HolmModelContent = create(
            assetPath = null,
            fileUri = null,
            bytes = data,
            albedoOverrideUri = albedoOverrideUri,
            solidColorRgba = solidColorRgba,
            lights = lights,
            orbitEnabled = orbitEnabled,
            yaw = yaw,
            pitch = pitch,
            displayMode = displayMode,
        )

        private fun create(
            assetPath: String?,
            fileUri: String?,
            bytes: ByteArray?,
            albedoOverrideUri: String?,
            solidColorRgba: FloatArray?,
            lights: List<HolmModelLight>,
            orbitEnabled: Boolean,
            yaw: Float,
            pitch: Float,
            displayMode: HolmModelDisplayMode?,
        ): HolmModelContent {
            val solid = solidColorRgba?.takeIf { it.size >= 4 }?.copyOf(4)
            val mode = displayMode
                ?: if (solid != null) HolmModelDisplayMode.SOLID else HolmModelDisplayMode.TEXTURED
            return HolmModelContent(
                assetPath = assetPath,
                fileUri = fileUri,
                bytes = bytes,
                albedoOverrideUri = albedoOverrideUri,
                solidColorRgba = solid,
                lights = lights.take(MAX_LIGHTS),
                orbitEnabled = orbitEnabled,
                yaw = yaw,
                pitch = pitch,
                displayMode = mode,
            )
        }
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
