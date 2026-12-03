package com.jlj.kuiklybase.holm

/**
 * @CreateDate: 2026/12/03
 * @Author: jlj
 * @Description: 展厅灯纯数据预设；业务 setLights 应用（ADR 0022；无新 Attr）。
 */
object HolmModelLightPresets {
    /** 空列表 = unlit。 */
    fun unlit(): List<HolmModelLight> = emptyList()

    /**
     * 两盏方向光：主光 + 辅填，偏展厅。
     * 方向为「光射向」向量（与现有 HolmModelLight 契约一致）。
     */
    fun gallery(): List<HolmModelLight> =
        listOf(
            HolmModelLight(
                directionX = 0.35f,
                directionY = -0.85f,
                directionZ = -0.4f,
                colorR = 1f,
                colorG = 0.98f,
                colorB = 0.95f,
                intensity = 1.15f,
            ),
            HolmModelLight(
                directionX = -0.55f,
                directionY = -0.35f,
                directionZ = 0.75f,
                colorR = 0.55f,
                colorG = 0.65f,
                colorB = 0.9f,
                intensity = 0.45f,
            ),
        )
}
