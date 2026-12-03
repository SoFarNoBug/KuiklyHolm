package com.jlj.kuiklybase.holm

import com.jlj.kuiklybase.holm.gltf.GltfDocument
import com.jlj.kuiklybase.holm.gltf.GltfImage
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: glTF → 交错顶点(pos+nrm+uv+bary)/索引 + orbit MVP（ADR 0021/0022）。
 */
internal object HolmModelMeshUpload {
    /** 每顶点 11 float：pos3 + nrm3 + uv2 + bary3（三角展开，ADR 0022）。 */
    const val FLOATS_PER_VERT: Int = 11
    const val STRIDE_BYTES: Int = FLOATS_PER_VERT * 4
    /** 线框边宽阈值阈值（与 GLES / ModelPass 同常量）。 */
    const val WIRE_EDGE_THRESH: Float = 0.02f
    val WIRE_COLOR: FloatArray = floatArrayOf(0.75f, 0.75f, 0.78f, 1f)

    data class Packed(
        val verts: FloatArray,
        val indices: IntArray,
        val center: FloatArray,
        val radius: Float,
        val color: FloatArray,
        val baseColorImage: GltfImage?,
        val metallic: Float,
        val roughness: Float,
        val useTexture: Boolean,
    )

    /**
     * @param colorOverride solid 色；mode=solid 或显式 solid 时用。
     * @param albedoOverride 热换皮图；优先于 doc.baseColorImage（仅 textured）。
     * @param mode 展示模式；决定 useTexture / color。
     */
    fun pack(
        doc: GltfDocument,
        colorOverride: FloatArray?,
        metallicOverride: Float? = null,
        roughnessOverride: Float? = null,
        albedoOverride: GltfImage? = null,
        mode: HolmModelDisplayMode = HolmModelDisplayMode.TEXTURED,
    ): Packed {
        var triCount = 0
        for (m in doc.meshes) {
            triCount += m.indices.size / 3
        }
        val vertCount = triCount * 3
        val verts = FloatArray(vertCount * FLOATS_PER_VERT)
        val indices = IntArray(vertCount)
        var vo = 0
        var io = 0
        var outBase = 0
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY

        fun emitCorner(
            m: com.jlj.kuiklybase.holm.gltf.GltfMesh,
            vi: Int,
            bx: Float,
            by: Float,
            bz: Float,
        ) {
            val x = m.positions[vi * 3]
            val y = m.positions[vi * 3 + 1]
            val z = m.positions[vi * 3 + 2]
            verts[vo++] = x
            verts[vo++] = y
            verts[vo++] = z
            verts[vo++] = m.normals.getOrElse(vi * 3) { 0f }
            verts[vo++] = m.normals.getOrElse(vi * 3 + 1) { 1f }
            verts[vo++] = m.normals.getOrElse(vi * 3 + 2) { 0f }
            verts[vo++] = m.uvs.getOrElse(vi * 2) { 0f }
            verts[vo++] = m.uvs.getOrElse(vi * 2 + 1) { 0f }
            verts[vo++] = bx
            verts[vo++] = by
            verts[vo++] = bz
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (z < minZ) minZ = z
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
            if (z > maxZ) maxZ = z
        }

        for (m in doc.meshes) {
            val ic = m.indices.size / 3
            for (t in 0 until ic) {
                val i0 = m.indices[t * 3]
                val i1 = m.indices[t * 3 + 1]
                val i2 = m.indices[t * 3 + 2]
                emitCorner(m, i0, 1f, 0f, 0f)
                emitCorner(m, i1, 0f, 1f, 0f)
                emitCorner(m, i2, 0f, 0f, 1f)
                indices[io++] = outBase
                indices[io++] = outBase + 1
                indices[io++] = outBase + 2
                outBase += 3
            }
        }
        if (vertCount == 0) {
            minX = 0f
            minY = 0f
            minZ = 0f
            maxX = 1f
            maxY = 1f
            maxZ = 1f
        }
        val center = floatArrayOf(
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f,
        )
        val radius = max(maxX - minX, max(maxY - minY, maxZ - minZ)).coerceAtLeast(0.001f) * 0.6f
        val factor = doc.baseColorFactor
        val solidMode = mode == HolmModelDisplayMode.SOLID
        val wireMode = mode == HolmModelDisplayMode.WIREFRAME
        val color = when {
            wireMode -> WIRE_COLOR.copyOf(4)
            solidMode && colorOverride != null && colorOverride.size >= 4 -> colorOverride.copyOf(4)
            solidMode -> HolmModelContent.DEFAULT_SOLID_COLOR.copyOf(4)
            colorOverride != null && colorOverride.size >= 4 -> colorOverride.copyOf(4)
            else -> floatArrayOf(factor[0], factor[1], factor[2], factor.getOrElse(3) { 1f })
        }
        // 保留 baseColorImage 跨 mode，便于 wgpu 热切不丢 GPU residency / 再开采样
        val image = albedoOverride ?: doc.baseColorImage
        return Packed(
            verts = verts,
            indices = indices,
            center = center,
            radius = radius,
            color = color,
            baseColorImage = image,
            metallic = (metallicOverride ?: doc.metallicFactor).coerceIn(0f, 1f),
            roughness = (roughnessOverride ?: doc.roughnessFactor).coerceIn(0f, 1f),
            useTexture = image != null && !solidMode && !wireMode,
        )
    }

    /** 兼容旧调用：无 MR / mode / albedo。 */
    fun pack(doc: GltfDocument, colorOverride: FloatArray?): Packed =
        pack(doc, colorOverride, null, null, null, HolmModelDisplayMode.TEXTURED)

    fun mvp(
        out: FloatArray,
        center: FloatArray,
        radius: Float,
        yaw: Float,
        pitch: Float,
        aspect: Float,
    ) {
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val eyeDist = radius * 3.2f
        val cy = cos(pitch.toDouble()).toFloat()
        val eyeX = center[0] + eyeDist * cy * sin(yaw.toDouble()).toFloat()
        val eyeY = center[1] + eyeDist * sin(pitch.toDouble()).toFloat()
        val eyeZ = center[2] + eyeDist * cy * cos(yaw.toDouble()).toFloat()
        setLookAtM(view, eyeX, eyeY, eyeZ, center[0], center[1], center[2], 0f, 1f, 0f)
        val zNear = (eyeDist * 0.05f).coerceAtLeast(0.01f)
        val zFar = (eyeDist * 10f).coerceAtLeast(zNear * 100f)
        perspectiveM(proj, 45f, aspect.coerceAtLeast(0.01f), zNear, zFar)
        multiplyMM(out, proj, view)
    }

    private fun setLookAtM(
        rm: FloatArray,
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        upX: Float,
        upY: Float,
        upZ: Float,
    ) {
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        val fl = kotlin.math.sqrt(fx * fx + fy * fy + fz * fz).coerceAtLeast(1e-6f)
        fx /= fl
        fy /= fl
        fz /= fl
        var sx = fy * upZ - fz * upY
        var sy = fz * upX - fx * upZ
        var sz = fx * upY - fy * upX
        val sl = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz).coerceAtLeast(1e-6f)
        sx /= sl
        sy /= sl
        sz /= sl
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx
        rm[0] = sx
        rm[1] = ux
        rm[2] = -fx
        rm[3] = 0f
        rm[4] = sy
        rm[5] = uy
        rm[6] = -fy
        rm[7] = 0f
        rm[8] = sz
        rm[9] = uz
        rm[10] = -fz
        rm[11] = 0f
        rm[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ)
        rm[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ)
        rm[14] = fx * eyeX + fy * eyeY + fz * eyeZ
        rm[15] = 1f
    }

    private fun perspectiveM(m: FloatArray, fovy: Float, aspect: Float, zNear: Float, zFar: Float) {
        val f = 1f / tan(fovy * (PI.toFloat() / 180f) / 2f)
        m[0] = f / aspect
        m[1] = 0f
        m[2] = 0f
        m[3] = 0f
        m[4] = 0f
        m[5] = f
        m[6] = 0f
        m[7] = 0f
        m[8] = 0f
        m[9] = 0f
        m[10] = (zFar + zNear) / (zNear - zFar)
        m[11] = -1f
        m[12] = 0f
        m[13] = 0f
        m[14] = (2f * zFar * zNear) / (zNear - zFar)
        m[15] = 0f
    }

    private fun multiplyMM(r: FloatArray, lhs: FloatArray, rhs: FloatArray) {
        for (c in 0..3) {
            for (row in 0..3) {
                r[c * 4 + row] =
                    lhs[row] * rhs[c * 4] +
                    lhs[4 + row] * rhs[c * 4 + 1] +
                    lhs[8 + row] * rhs[c * 4 + 2] +
                    lhs[12 + row] * rhs[c * 4 + 3]
            }
        }
    }
}
