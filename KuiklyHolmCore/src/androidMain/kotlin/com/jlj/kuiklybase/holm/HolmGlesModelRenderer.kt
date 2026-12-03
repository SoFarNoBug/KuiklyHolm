package com.jlj.kuiklybase.holm

import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.jlj.kuiklybase.holm.gltf.GltfDocument
import com.jlj.kuiklybase.holm.gltf.GltfImage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * @CreateDate: 2026/11/18
 * @Author: jlj
 * @Description: Android GLES Model Present：贴图/MR/展示模式/线框（ADR 0021/0022）。
 */
internal class HolmGlesModelRenderer : GLSurfaceView.Renderer {
    private var _program: Int = 0
    private var _uMvp: Int = -1
    private var _uColor: Int = -1
    private var _uLit: Int = -1
    private var _uUseTex: Int = -1
    private var _uMode: Int = -1
    private var _uMetallic: Int = -1
    private var _uRoughness: Int = -1
    private var _uLightCount: Int = -1
    private var _uLightDirs: Int = -1
    private var _uLightColors: Int = -1
    private var _uLightIntensity: Int = -1
    private var _uEyePos: Int = -1
    private var _uBaseMap: Int = -1
    private var _aPos: Int = -1
    private var _aNrm: Int = -1
    private var _aUv: Int = -1
    private var _aBary: Int = -1

    private var _width: Int = 1
    private var _height: Int = 1
    private var _yaw: Float = 0.4f
    private var _pitch: Float = 0.3f
    private var _orbitEnabled: Boolean = true
    private var _color: FloatArray = HolmModelContent.DEFAULT_SOLID_COLOR.copyOf(4)
    private var _lights: List<HolmModelLight> = emptyList()
    private var _metallic: Float = 1f
    private var _roughness: Float = 1f
    private var _useTex: Boolean = false
    private var _mode: HolmModelDisplayMode = HolmModelDisplayMode.TEXTURED
    private var _texId: Int = 0
    private var _gpuMeshes: List<GpuMesh> = emptyList()
    private var _center: FloatArray = floatArrayOf(0f, 0f, 0f)
    private var _radius: Float = 1f
    private var _ready: Boolean = false
    private var _holdFrame: Boolean = false
    private var _pendingPacked: HolmModelMeshUpload.Packed? = null
    private var _fpsWindowNs: Long = 0L
    private var _frameCount: Int = 0

    var onReady: (() -> Unit)? = null
    var onError: ((String, String) -> Unit)? = null
    var onPerf: ((Float, Float) -> Unit)? = null
    var lightsProvider: (() -> List<HolmModelLight>)? = null
    var metallicProvider: (() -> Float?)? = null
    var roughnessProvider: (() -> Float?)? = null
    var modeProvider: (() -> HolmModelDisplayMode)? = null
    /** 返回 null = 保持 packed 色；SOLID 时返回 solid rgba。 */
    var colorProvider: (() -> FloatArray?)? = null

    fun setOrbit(yaw: Float, pitch: Float, enabled: Boolean) {
        _yaw = yaw
        _pitch = pitch.coerceIn(-1.2f, 1.2f)
        _orbitEnabled = enabled
    }

    fun nudgeOrbit(dx: Float, dy: Float) {
        if (!_orbitEnabled) return
        _yaw += dx * 0.01f
        _pitch = (_pitch + dy * 0.01f).coerceIn(-1.2f, 1.2f)
    }

    fun setAppearance(color: FloatArray, lights: List<HolmModelLight>) {
        _color = color.copyOf(4)
        _lights = lights
    }

    fun setDisplayMode(mode: HolmModelDisplayMode) {
        _mode = mode
    }

    fun setMaterialFactors(metallic: Float, roughness: Float) {
        _metallic = metallic.coerceIn(0f, 1f)
        _roughness = roughness.coerceIn(0f, 1f)
    }

    /** 仅换贴图，不重传 mesh。有图就常驻 GPU；是否采样由 draw 按 mode 决定。 */
    fun setBaseColorImage(image: GltfImage?) {
        if (_texId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(_texId), 0)
            _texId = 0
        }
        _useTex = false
        if (image != null) {
            _texId = uploadTexture(image)
            _useTex = _texId != 0
        }
    }

    fun uploadPacked(packed: HolmModelMeshUpload.Packed) {
        if (_program == 0) {
            _pendingPacked = packed
            return
        }
        _pendingPacked = null
        applyPacked(packed)
    }

    /** @deprecated 兼容旧调用；Prefer [uploadPacked]。 */
    fun upload(
        doc: GltfDocument,
        applyBaseColorFactor: Boolean = true,
        metallicOverride: Float? = null,
        roughnessOverride: Float? = null,
    ) {
        val solid = if (applyBaseColorFactor) null else _color
        val packed = HolmModelMeshUpload.pack(
            doc,
            solid,
            metallicOverride,
            roughnessOverride,
            null,
            if (solid != null) HolmModelDisplayMode.SOLID else HolmModelDisplayMode.TEXTURED,
        )
        uploadPacked(packed)
    }

    fun clearGpu() {
        // 保留 _pendingPacked：切轨 onResume/surface 重建时 clear 不得吞掉待灌 packed
        releaseGpu()
        _ready = false
        _holdFrame = false
    }

    /** 换资产前：保留当前 GPU 帧直到新 packed 就绪。 */
    fun beginHoldForReload() {
        if (_ready && _gpuMeshes.isNotEmpty()) {
            _holdFrame = true
        }
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.02f, 0.08f, 0.18f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        GLES20.glCullFace(GLES20.GL_BACK)
        GLES20.glFrontFace(GLES20.GL_CCW)
        _program = link(VERT, FRAG)
        _uMvp = GLES20.glGetUniformLocation(_program, "u_mvp")
        _uColor = GLES20.glGetUniformLocation(_program, "u_color")
        _uLit = GLES20.glGetUniformLocation(_program, "u_lit")
        _uUseTex = GLES20.glGetUniformLocation(_program, "u_useTex")
        _uMode = GLES20.glGetUniformLocation(_program, "u_mode")
        _uMetallic = GLES20.glGetUniformLocation(_program, "u_metallic")
        _uRoughness = GLES20.glGetUniformLocation(_program, "u_roughness")
        _uLightCount = GLES20.glGetUniformLocation(_program, "u_lightCount")
        _uLightDirs = GLES20.glGetUniformLocation(_program, "u_lightDirs")
        _uLightColors = GLES20.glGetUniformLocation(_program, "u_lightColors")
        _uLightIntensity = GLES20.glGetUniformLocation(_program, "u_lightIntensity")
        _uEyePos = GLES20.glGetUniformLocation(_program, "u_eyePos")
        _uBaseMap = GLES20.glGetUniformLocation(_program, "u_baseMap")
        _aPos = GLES20.glGetAttribLocation(_program, "a_pos")
        _aNrm = GLES20.glGetAttribLocation(_program, "a_nrm")
        _aUv = GLES20.glGetAttribLocation(_program, "a_uv")
        _aBary = GLES20.glGetAttribLocation(_program, "a_bary")
        val pending = _pendingPacked
        if (pending != null) {
            _pendingPacked = null
            applyPacked(pending)
        }
        onReady?.invoke()
    }

    private fun applyPacked(packed: HolmModelMeshUpload.Packed) {
        val keepHold = _holdFrame
        if (!keepHold) {
            releaseGpu()
        } else {
            // 先灌新 mesh，再丢旧缓冲
            val oldMeshes = _gpuMeshes
            val oldTex = _texId
            _gpuMeshes = emptyList()
            _texId = 0
            for (m in oldMeshes) {
                val bufs = intArrayOf(m.vbo, m.ibo)
                GLES20.glDeleteBuffers(2, bufs, 0)
            }
            if (oldTex != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(oldTex), 0)
            }
        }
        _color = packed.color.copyOf(4)
        _metallic = packed.metallic
        _roughness = packed.roughness
        _center = packed.center.copyOf(3)
        _radius = packed.radius
        // 有 baseColor 就上传常驻；采样看 mode（切轨/切 mode 勿因 useTexture=false 丢贴图）
        if (packed.baseColorImage != null) {
            _texId = uploadTexture(packed.baseColorImage)
            _useTex = _texId != 0
        } else {
            _useTex = false
        }
        _gpuMeshes = listOf(uploadInterleaved(packed.verts, packed.indices))
        _ready = true
        _holdFrame = false
    }

    private fun uploadTexture(image: GltfImage): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_REPEAT)
        val buf = ByteBuffer.allocateDirect(image.rgba.size).order(ByteOrder.nativeOrder())
        buf.put(image.rgba)
        buf.position(0)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            image.width,
            image.height,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            buf,
        )
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return id
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        _width = width.coerceAtLeast(1)
        _height = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, _width, _height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val nowNs = System.nanoTime()
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (!_ready || _program == 0 || _gpuMeshes.isEmpty()) {
            tickPerf(nowNs)
            return
        }
        lightsProvider?.let { _lights = it() }
        metallicProvider?.invoke()?.let { _metallic = it.coerceIn(0f, 1f) }
        roughnessProvider?.invoke()?.let { _roughness = it.coerceIn(0f, 1f) }
        modeProvider?.invoke()?.let { _mode = it }
        colorProvider?.invoke()?.let { c ->
            if (c != null && c.size >= 4) _color = c.copyOf(4)
        }

        GLES20.glUseProgram(_program)
        val mvp = FloatArray(16)
        val view = FloatArray(16)
        val proj = FloatArray(16)
        val eyeDist = _radius * 3.2f
        val cy = cos(_pitch.toDouble()).toFloat()
        val eyeX = _center[0] + eyeDist * cy * sin(_yaw.toDouble()).toFloat()
        val eyeY = _center[1] + eyeDist * sin(_pitch.toDouble()).toFloat()
        val eyeZ = _center[2] + eyeDist * cy * cos(_yaw.toDouble()).toFloat()
        Matrix.setLookAtM(view, 0, eyeX, eyeY, eyeZ, _center[0], _center[1], _center[2], 0f, 1f, 0f)
        val aspect = _width.toFloat() / _height.toFloat()
        val zNear = (eyeDist * 0.05f).coerceAtLeast(0.01f)
        val zFar = (eyeDist * 10f).coerceAtLeast(zNear * 100f)
        Matrix.perspectiveM(proj, 0, 45f, aspect, zNear, zFar)
        Matrix.multiplyMM(mvp, 0, proj, 0, view, 0)
        GLES20.glUniformMatrix4fv(_uMvp, 1, false, mvp, 0)
        val drawColor =
            if (_mode == HolmModelDisplayMode.WIREFRAME) HolmModelMeshUpload.WIRE_COLOR else _color
        GLES20.glUniform4f(_uColor, drawColor[0], drawColor[1], drawColor[2], drawColor[3])
        GLES20.glUniform3f(_uEyePos, eyeX, eyeY, eyeZ)
        GLES20.glUniform1f(_uMetallic, _metallic)
        GLES20.glUniform1f(_uRoughness, _roughness)
        val modeInt = when (_mode) {
            HolmModelDisplayMode.TEXTURED -> 0
            HolmModelDisplayMode.SOLID -> 1
            HolmModelDisplayMode.WIREFRAME -> 2
        }
        GLES20.glUniform1i(_uMode, modeInt)
        val wire = _mode == HolmModelDisplayMode.WIREFRAME
        val lit = if (wire || _lights.isEmpty()) 0 else 1
        // 常驻 _texId + mode=textured 即采样（勿绑 packed.useTexture 历史旗标）
        val useTex = !wire && _mode == HolmModelDisplayMode.TEXTURED && _texId != 0
        GLES20.glUniform1i(_uLit, lit)
        GLES20.glUniform1i(_uUseTex, if (useTex) 1 else 0)
        if (useTex) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, _texId)
            GLES20.glUniform1i(_uBaseMap, 0)
        }
        val count = if (wire) 0 else _lights.size.coerceAtMost(HolmModelContent.MAX_LIGHTS)
        GLES20.glUniform1i(_uLightCount, count)
        val dirs = FloatArray(HolmModelContent.MAX_LIGHTS * 3)
        val cols = FloatArray(HolmModelContent.MAX_LIGHTS * 3)
        val ints = FloatArray(HolmModelContent.MAX_LIGHTS)
        for (i in 0 until count) {
            val L = _lights[i]
            val len = sqrt(
                L.directionX * L.directionX + L.directionY * L.directionY + L.directionZ * L.directionZ,
            ).coerceAtLeast(1e-5f)
            dirs[i * 3] = L.directionX / len
            dirs[i * 3 + 1] = L.directionY / len
            dirs[i * 3 + 2] = L.directionZ / len
            cols[i * 3] = L.colorR
            cols[i * 3 + 1] = L.colorG
            cols[i * 3 + 2] = L.colorB
            ints[i] = L.intensity.coerceAtLeast(0f)
        }
        GLES20.glUniform3fv(_uLightDirs, HolmModelContent.MAX_LIGHTS, dirs, 0)
        GLES20.glUniform3fv(_uLightColors, HolmModelContent.MAX_LIGHTS, cols, 0)
        GLES20.glUniform1fv(_uLightIntensity, HolmModelContent.MAX_LIGHTS, ints, 0)

        val stride = HolmModelMeshUpload.STRIDE_BYTES
        for (mesh in _gpuMeshes) {
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, mesh.vbo)
            GLES20.glEnableVertexAttribArray(_aPos)
            GLES20.glVertexAttribPointer(_aPos, 3, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(_aNrm)
            GLES20.glVertexAttribPointer(_aNrm, 3, GLES20.GL_FLOAT, false, stride, 12)
            GLES20.glEnableVertexAttribArray(_aUv)
            GLES20.glVertexAttribPointer(_aUv, 2, GLES20.GL_FLOAT, false, stride, 24)
            if (_aBary >= 0) {
                GLES20.glEnableVertexAttribArray(_aBary)
                GLES20.glVertexAttribPointer(_aBary, 3, GLES20.GL_FLOAT, false, stride, 32)
            }
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, mesh.ibo)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, mesh.indexCount, GLES20.GL_UNSIGNED_INT, 0)
        }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        tickPerf(nowNs)
    }

    private fun tickPerf(nowNs: Long) {
        if (_fpsWindowNs == 0L) {
            _fpsWindowNs = nowNs
            _frameCount = 0
            return
        }
        _frameCount += 1
        val elapsed = nowNs - _fpsWindowNs
        if (elapsed >= 1_000_000_000L) {
            val fps = _frameCount * 1_000_000_000f / elapsed.toFloat()
            val frameMs = if (fps > 0.01f) 1000f / fps else 0f
            onPerf?.invoke(fps, frameMs)
            _fpsWindowNs = nowNs
            _frameCount = 0
        }
    }

    private fun uploadInterleaved(verts: FloatArray, indices: IntArray): GpuMesh {
        val vbo = IntArray(1)
        val ibo = IntArray(1)
        GLES20.glGenBuffers(1, vbo, 0)
        GLES20.glGenBuffers(1, ibo, 0)
        val vb: FloatBuffer = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(verts)
        vb.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo[0])
        GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, verts.size * 4, vb, GLES20.GL_STATIC_DRAW)
        val ib: IntBuffer = ByteBuffer.allocateDirect(indices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asIntBuffer()
            .put(indices)
        ib.position(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ibo[0])
        GLES20.glBufferData(
            GLES20.GL_ELEMENT_ARRAY_BUFFER,
            indices.size * 4,
            ib,
            GLES20.GL_STATIC_DRAW,
        )
        return GpuMesh(vbo[0], ibo[0], indices.size)
    }

    private fun releaseGpu() {
        for (m in _gpuMeshes) {
            val bufs = intArrayOf(m.vbo, m.ibo)
            GLES20.glDeleteBuffers(2, bufs, 0)
        }
        _gpuMeshes = emptyList()
        if (_texId != 0) {
            GLES20.glDeleteTextures(1, intArrayOf(_texId), 0)
            _texId = 0
        }
        _useTex = false
    }

    private fun link(vsSrc: String, fsSrc: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vsSrc)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fsSrc)
        val p = GLES20.glCreateProgram()
        GLES20.glAttachShader(p, vs)
        GLES20.glAttachShader(p, fs)
        GLES20.glLinkProgram(p)
        return p
    }

    private fun compile(type: Int, src: String): Int {
        val s = GLES20.glCreateShader(type)
        GLES20.glShaderSource(s, src)
        GLES20.glCompileShader(s)
        return s
    }

    private data class GpuMesh(val vbo: Int, val ibo: Int, val indexCount: Int)

    companion object {
        private const val VERT = """
            attribute vec3 a_pos;
            attribute vec3 a_nrm;
            attribute vec2 a_uv;
            attribute vec3 a_bary;
            uniform mat4 u_mvp;
            varying vec3 v_nrm;
            varying vec3 v_pos;
            varying vec2 v_uv;
            varying vec3 v_bary;
            void main() {
              v_nrm = a_nrm;
              v_pos = a_pos;
              v_uv = a_uv;
              v_bary = a_bary;
              gl_Position = u_mvp * vec4(a_pos, 1.0);
            }
        """
        private const val FRAG = """
            precision mediump float;
            varying vec3 v_nrm;
            varying vec3 v_pos;
            varying vec2 v_uv;
            varying vec3 v_bary;
            uniform vec4 u_color;
            uniform int u_lit;
            uniform int u_useTex;
            uniform int u_mode;
            uniform float u_metallic;
            uniform float u_roughness;
            uniform int u_lightCount;
            uniform vec3 u_lightDirs[8];
            uniform vec3 u_lightColors[8];
            uniform float u_lightIntensity[8];
            uniform vec3 u_eyePos;
            uniform sampler2D u_baseMap;

            vec3 fresnelSchlick(float cosTheta, vec3 F0) {
              return F0 + (1.0 - F0) * pow(1.0 - cosTheta, 5.0);
            }
            float distributionGGX(vec3 N, vec3 H, float roughness) {
              float a = roughness * roughness;
              float a2 = a * a;
              float NdotH = max(dot(N, H), 0.0);
              float NdotH2 = NdotH * NdotH;
              float denom = (NdotH2 * (a2 - 1.0) + 1.0);
              return a2 / (3.14159265 * denom * denom);
            }
            float geometrySchlickGGX(float NdotV, float roughness) {
              float r = roughness + 1.0;
              float k = (r * r) / 8.0;
              return NdotV / (NdotV * (1.0 - k) + k);
            }
            float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
              float NdotV = max(dot(N, V), 0.0);
              float NdotL = max(dot(N, L), 0.0);
              return geometrySchlickGGX(NdotV, roughness) * geometrySchlickGGX(NdotL, roughness);
            }

            void main() {
              if (u_mode == 2) {
                float e = min(min(v_bary.x, v_bary.y), v_bary.z);
                if (e > 0.02) discard;
                gl_FragColor = u_color;
                return;
              }
              vec4 base = u_color;
              if (u_useTex == 1) {
                base = texture2D(u_baseMap, v_uv) * u_color;
              }
              if (u_lit == 0) {
                gl_FragColor = base;
                return;
              }
              vec3 N = normalize(v_nrm);
              vec3 V = normalize(u_eyePos - v_pos);
              float metallic = clamp(u_metallic, 0.0, 1.0);
              float roughness = clamp(u_roughness, 0.04, 1.0);
              vec3 F0 = mix(vec3(0.04), base.rgb, metallic);
              vec3 accum = vec3(0.0);
              for (int i = 0; i < 8; i++) {
                if (i >= u_lightCount) break;
                vec3 L = normalize(-u_lightDirs[i]);
                vec3 H = normalize(V + L);
                float NdotL = max(dot(N, L), 0.0);
                vec3 radiance = u_lightColors[i] * u_lightIntensity[i];
                float NDF = distributionGGX(N, H, roughness);
                float G = geometrySmith(N, V, L, roughness);
                vec3 F = fresnelSchlick(max(dot(H, V), 0.0), F0);
                vec3 specular = (NDF * G * F) / max(4.0 * max(dot(N, V), 0.0) * NdotL, 0.001);
                vec3 kD = (vec3(1.0) - F) * (1.0 - metallic);
                accum += (kD * base.rgb / 3.14159265 + specular) * radiance * NdotL;
              }
              accum += base.rgb * 0.03;
              gl_FragColor = vec4(accum, base.a);
            }
        """
    }
}
