package com.jlj.kuiklybase.holm

/**
 * @CreateDate: 2026/12/03
 * @Author: jlj
 * @Description: Model 外观唯一真相（ADR 0022）。
 */
enum class HolmModelDisplayMode {
    TEXTURED,
    SOLID,
    WIREFRAME,
    ;

    companion object {
        fun fromWire(raw: String): HolmModelDisplayMode =
            when (raw.trim().lowercase()) {
                "solid" -> SOLID
                "wireframe", "wire" -> WIREFRAME
                else -> TEXTURED
            }

        fun toWire(mode: HolmModelDisplayMode): String =
            when (mode) {
                TEXTURED -> "textured"
                SOLID -> "solid"
                WIREFRAME -> "wireframe"
            }
    }
}
