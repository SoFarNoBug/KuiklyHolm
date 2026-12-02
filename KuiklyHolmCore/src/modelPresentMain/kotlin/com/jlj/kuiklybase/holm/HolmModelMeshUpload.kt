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
 * @Description: glTF → 交错顶点(pos+nrm+uv)/索引 + orbit MVP（ADR 0021 含 UV）。
 */
internal object HolmModelMeshUpload {
    /** 每顶点 8 float：pos3 + nrm3 + uv2 */
    const val FLOATS_PER_VERT: Int = 8
    const val STRIDE_BYTES: Int = FLOATS_PER_VERT * 4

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
     * @param colorOverride 业务 solidColor；非 null 时盖掉贴图与 factor（ADR 0021）。
     * @param metallicOverride / roughnessOverride null=用文档值。
     */
    fun pack(
        doc: GltfDocument,
        colorOverride: FloatArray?,
        metallicOverride: Float? = null,
        roughnessOverride: Float? = null,
    ): Packed {
        var vertCount = 0
        var indexCount = 0
        for (m in doc.meshes) {
            vertCount += m.positions.size / 3
            indexCount += m.indices.size
        }
        val verts = FloatArray(vertCount * FLOATS_PER_VERT)
        val indices = IntArray(indexCount)
        var vo = 0
        var io = 0
        var base = 0
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (m in doc.meshes) {
            val vc = m.positions.size / 3
            for (i in 0 until vc) {
                val x = m.positions[i * 3]
                val y = m.positions[i * 3 + 1]
                val z = m.positions[i * 3 + 2]
                verts[vo++] = x
                verts[vo++] = y
                verts[vo++] = z
                verts[vo++] = m.normals.getOrElse(i * 3) { 0f }
                verts[vo++] = m.normals.getOrElse(i * 3 + 1) { 1f }
                verts[vo++] = m.normals.getOrElse(i * 3 + 2) { 0f }
                verts[vo++] = m.uvs.getOrElse(i * 2) { 0f }
                verts[vo++] = m.uvs.getOrElse(i * 2 + 1) { 0f }
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (z < minZ) minZ = z
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (z > maxZ) maxZ = z
            }
            for (idx in m.indices) {
                indices[io++] = idx + base
            }
            base += vc
        }
        val center = floatArrayOf(
            (minX + maxX) * 0.5f,
            (minY + maxY) * 0.5f,
            (minZ + maxZ) * 0.5f,
        )
        val radius = max(maxX - minX, max(maxY - minY, maxZ - minZ)).coerceAtLeast(0.001f) * 0.6f
        val factor = doc.baseColorFactor
        val solid = colorOverride != null && colorOverride.size >= 4
        val color = if (solid) {
            colorOverride!!.copyOf(4)
        } else {
            floatArrayOf(factor[0], factor[1], factor[2], factor.getOrElse(3) { 1f })
        }
        val image = if (solid) null else doc.baseColorImage
        return Packed(
            verts = verts,
            indices = indices,
            center = center,
            radius = radius,
            color = color,
            baseColorImage = image,
            metallic = (metallicOverride ?: doc.metallicFactor).coerceIn(0f, 1f),
            roughness = (roughnessOverride ?: doc.roughnessFactor).coerceIn(0f, 1f),
            useTexture = image != null,
        )
    }

    /** 兼容旧调用：无 MR 覆盖。 */
    fun pack(doc: GltfDocument, colorOverride: FloatArray?): Packed =
        pack(doc, colorOverride, null, null)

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
