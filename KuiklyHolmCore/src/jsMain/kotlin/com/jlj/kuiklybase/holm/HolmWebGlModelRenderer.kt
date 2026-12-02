package com.jlj.kuiklybase.holm

import com.jlj.kuiklybase.holm.gltf.GltfImage
import org.khronos.webgl.Float32Array
import org.khronos.webgl.Uint32Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.WebGLBuffer
import org.khronos.webgl.WebGLProgram
import org.khronos.webgl.WebGLRenderingContext
import org.khronos.webgl.WebGLTexture
import org.khronos.webgl.WebGLUniformLocation
import org.w3c.dom.HTMLCanvasElement
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * @CreateDate: 2026/11/19
 * @Author: jlj
 * @Description: H5 WebGL1 网格 Present（ADR 0021：UV + baseColor 贴图 + MR；backend=webgl-model）。
 */
internal class HolmWebGlModelRenderer {
    private var _gl: WebGLRenderingContext? = null
    private var _program: WebGLProgram? = null
    private var _uMvp: WebGLUniformLocation? = null
    private var _uColor: WebGLUniformLocation? = null
    private var _uLightDirs: WebGLUniformLocation? = null
    private var _uLightColors: WebGLUniformLocation? = null
    private var _uLightIntensity: WebGLUniformLocation? = null
    private var _uLit: WebGLUniformLocation? = null
    private var _uLightCount: WebGLUniformLocation? = null
    private var _uMetallic: WebGLUniformLocation? = null
    private var _uRoughness: WebGLUniformLocation? = null
    private var _uEyePos: WebGLUniformLocation? = null
    private var _uUseTex: WebGLUniformLocation? = null
    private var _uBaseMap: WebGLUniformLocation? = null
    private var _aPos: Int = -1
    private var _aNrm: Int = -1
    private var _aUv: Int = -1
    private var _vbo: WebGLBuffer? = null
    private var _ibo: WebGLBuffer? = null
    private var _tex: WebGLTexture? = null
    private var _indexCount: Int = 0
    private var _width: Int = 1
    private var _height: Int = 1
    private var _yaw: Float = 0.4f
    private var _pitch: Float = 0.3f
    private var _orbitEnabled: Boolean = true
    private var _color: FloatArray = floatArrayOf(0.85f, 0.55f, 0.25f, 1f)
    private var _metallic: Float = 1f
    private var _roughness: Float = 1f
    private var _useTex: Boolean = false
    private var _lights: List<HolmModelLight> = emptyList()
    private var _center: FloatArray = floatArrayOf(0f, 0f, 0f)
    private var _radius: Float = 1f
    private var _ready: Boolean = false
    private var _pending: HolmModelMeshUpload.Packed? = null
    private var _rafId: Int = 0
    private var _playing: Boolean = true
    private var _perfWindowMs: Double = 0.0
    private var _frameCount: Int = 0
    private val _mvp = FloatArray(16)
    private var _mvpJs: Float32Array? = null
    private val _dirsScratch = FloatArray(HolmModelContent.MAX_LIGHTS * 3)
    private val _colsScratch = FloatArray(HolmModelContent.MAX_LIGHTS * 3)
    private val _intsScratch = FloatArray(HolmModelContent.MAX_LIGHTS)
    private var _dirsJs: Float32Array? = null
    private var _colsJs: Float32Array? = null
    private var _intsJs: Float32Array? = null

    var onReady: (() -> Unit)? = null
    var onError: ((String, String) -> Unit)? = null
    var onPerf: ((Float, Float) -> Unit)? = null
    var lightsProvider: (() -> List<HolmModelLight>)? = null
    var metallicProvider: (() -> Float?)? = null
    var roughnessProvider: (() -> Float?)? = null

    fun attach(canvas: HTMLCanvasElement, width: Int, height: Int): Boolean {
        destroyGl()
        val gl = obtainWebGl(canvas) ?: run {
            onError?.invoke("WEBGL_CONTEXT", "WebGL unavailable")
            return false
        }
        _gl = gl
        if (gl.getExtension("OES_element_index_uint") == null) {
            onError?.invoke("WEBGL_EXT", "OES_element_index_uint required")
            destroyGl()
            return false
        }
        gl.clearColor(0.02f, 0.08f, 0.18f, 1f)
        gl.enable(WebGLRenderingContext.DEPTH_TEST)
        gl.depthFunc(WebGLRenderingContext.LEQUAL)
        gl.depthMask(true)
        gl.enable(WebGLRenderingContext.CULL_FACE)
        gl.cullFace(WebGLRenderingContext.BACK)
        gl.frontFace(WebGLRenderingContext.CCW)
        val program = link(gl, VERT, FRAG) ?: run {
            onError?.invoke("WEBGL_SHADER", "link failed")
            destroyGl()
            return false
        }
        _program = program
        _uMvp = gl.getUniformLocation(program, "u_mvp")
        _uColor = gl.getUniformLocation(program, "u_color")
        _uLightDirs = gl.getUniformLocation(program, "u_lightDirs")
        _uLightColors = gl.getUniformLocation(program, "u_lightColors")
        _uLightIntensity = gl.getUniformLocation(program, "u_lightIntensity")
        _uLit = gl.getUniformLocation(program, "u_lit")
        _uLightCount = gl.getUniformLocation(program, "u_lightCount")
        _uMetallic = gl.getUniformLocation(program, "u_metallic")
        _uRoughness = gl.getUniformLocation(program, "u_roughness")
        _uEyePos = gl.getUniformLocation(program, "u_eyePos")
        _uUseTex = gl.getUniformLocation(program, "u_useTex")
        _uBaseMap = gl.getUniformLocation(program, "u_baseMap")
        _aPos = gl.getAttribLocation(program, "a_pos")
        _aNrm = gl.getAttribLocation(program, "a_nrm")
        _aUv = gl.getAttribLocation(program, "a_uv")
        resize(width, height)
        val pending = _pending
        if (pending != null) {
            _pending = null
            applyPacked(pending)
        }
        onReady?.invoke()
        startLoop()
        return true
    }

    fun resize(width: Int, height: Int) {
        _width = width.coerceAtLeast(1)
        _height = height.coerceAtLeast(1)
        val gl = _gl ?: return
        gl.viewport(0, 0, _width, _height)
    }

    fun setPlaying(playing: Boolean) {
        _playing = playing
        if (playing) startLoop() else stopLoop()
    }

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

    fun setMaterialFactors(metallic: Float, roughness: Float) {
        _metallic = metallic.coerceIn(0f, 1f)
        _roughness = roughness.coerceIn(0f, 1f)
    }

    fun uploadPacked(packed: HolmModelMeshUpload.Packed) {
        if (_gl == null || _program == null) {
            _pending = packed
            return
        }
        _pending = null
        applyPacked(packed)
    }

    fun clearGpu() {
        _pending = null
        releaseBuffers()
        _ready = false
        val gl = _gl ?: return
        gl.clear(WebGLRenderingContext.COLOR_BUFFER_BIT or WebGLRenderingContext.DEPTH_BUFFER_BIT)
    }

    fun destroy() {
        stopLoop()
        destroyGl()
        onReady = null
        onError = null
        onPerf = null
        lightsProvider = null
        metallicProvider = null
        roughnessProvider = null
    }

    private fun applyPacked(packed: HolmModelMeshUpload.Packed) {
        val gl = _gl ?: return
        releaseBuffers()
        _center = packed.center.copyOf(3)
        _radius = packed.radius
        _color = packed.color.copyOf(4)
        _metallic = packed.metallic
        _roughness = packed.roughness
        _useTex = packed.useTexture && packed.baseColorImage != null
        if (_useTex) {
            _tex = uploadTexture(gl, packed.baseColorImage!!)
        }
        val vbo = gl.createBuffer() ?: return
        val ibo = gl.createBuffer() ?: return
        val verts = Float32Array(packed.verts.size)
        val vertsDyn = verts.asDynamic()
        for (i in packed.verts.indices) vertsDyn[i] = packed.verts[i]
        val indices = Uint32Array(packed.indices.size)
        val idxDyn = indices.asDynamic()
        for (i in packed.indices.indices) idxDyn[i] = packed.indices[i]
        gl.bindBuffer(WebGLRenderingContext.ARRAY_BUFFER, vbo)
        gl.bufferData(WebGLRenderingContext.ARRAY_BUFFER, verts, WebGLRenderingContext.STATIC_DRAW)
        gl.bindBuffer(WebGLRenderingContext.ELEMENT_ARRAY_BUFFER, ibo)
        gl.bufferData(WebGLRenderingContext.ELEMENT_ARRAY_BUFFER, indices, WebGLRenderingContext.STATIC_DRAW)
        _vbo = vbo
        _ibo = ibo
        _indexCount = packed.indices.size
        _ready = _indexCount > 0
    }

    private fun uploadTexture(gl: WebGLRenderingContext, image: GltfImage): WebGLTexture? {
        val tex = gl.createTexture() ?: return null
        gl.bindTexture(WebGLRenderingContext.TEXTURE_2D, tex)
        gl.texParameteri(
            WebGLRenderingContext.TEXTURE_2D,
            WebGLRenderingContext.TEXTURE_MIN_FILTER,
            WebGLRenderingContext.LINEAR,
        )
        gl.texParameteri(
            WebGLRenderingContext.TEXTURE_2D,
            WebGLRenderingContext.TEXTURE_MAG_FILTER,
            WebGLRenderingContext.LINEAR,
        )
        gl.texParameteri(
            WebGLRenderingContext.TEXTURE_2D,
            WebGLRenderingContext.TEXTURE_WRAP_S,
            WebGLRenderingContext.REPEAT,
        )
        gl.texParameteri(
            WebGLRenderingContext.TEXTURE_2D,
            WebGLRenderingContext.TEXTURE_WRAP_T,
            WebGLRenderingContext.REPEAT,
        )
        val u8 = Uint8Array(image.rgba.size)
        val dyn = u8.asDynamic()
        for (i in image.rgba.indices) {
            dyn[i] = image.rgba[i].toInt() and 0xFF
        }
        gl.pixelStorei(WebGLRenderingContext.UNPACK_ALIGNMENT, 1)
        gl.texImage2D(
            WebGLRenderingContext.TEXTURE_2D,
            0,
            WebGLRenderingContext.RGBA,
            image.width,
            image.height,
            0,
            WebGLRenderingContext.RGBA,
            WebGLRenderingContext.UNSIGNED_BYTE,
            u8,
        )
        gl.bindTexture(WebGLRenderingContext.TEXTURE_2D, null)
        return tex
    }

    private fun startLoop() {
        if (_rafId != 0 || !_playing || _gl == null) return
        lateinit var onFrame: (Double) -> Unit
        onFrame = frame@{ now ->
            _rafId = 0
            if (!_playing || _gl == null) return@frame
            drawFrame(now)
            _rafId = js("requestAnimationFrame").unsafeCast<((Double) -> Unit) -> Int>()(onFrame)
        }
        _rafId = js("requestAnimationFrame").unsafeCast<((Double) -> Unit) -> Int>()(onFrame)
    }

    private fun stopLoop() {
        if (_rafId != 0) {
            js("cancelAnimationFrame").unsafeCast<(Int) -> Unit>()(_rafId)
            _rafId = 0
        }
        _perfWindowMs = 0.0
        _frameCount = 0
    }

    private fun drawFrame(now: Double) {
        val gl = _gl ?: return
        val program = _program ?: return
        gl.clear(WebGLRenderingContext.COLOR_BUFFER_BIT or WebGLRenderingContext.DEPTH_BUFFER_BIT)
        if (!_ready || _indexCount <= 0 || _vbo == null || _ibo == null) {
            tickPerf(now)
            return
        }
        lightsProvider?.let { provider -> _lights = provider() }
        metallicProvider?.invoke()?.let { _metallic = it.coerceIn(0f, 1f) }
        roughnessProvider?.invoke()?.let { _roughness = it.coerceIn(0f, 1f) }
        gl.useProgram(program)
        HolmModelMeshUpload.mvp(
            _mvp,
            _center,
            _radius,
            _yaw,
            _pitch,
            _width.toFloat() / _height.toFloat(),
        )
        val mvpJs = _mvpJs ?: Float32Array(16).also { _mvpJs = it }
        val mvpDyn = mvpJs.asDynamic()
        for (i in 0 until 16) mvpDyn[i] = _mvp[i]
        gl.uniformMatrix4fv(_uMvp, false, mvpJs)
        gl.uniform4f(_uColor, _color[0], _color[1], _color[2], _color[3])
        val eyeDist = _radius * 3.2f
        val cy = cos(_pitch.toDouble()).toFloat()
        val eyeX = _center[0] + eyeDist * cy * sin(_yaw.toDouble()).toFloat()
        val eyeY = _center[1] + eyeDist * sin(_pitch.toDouble()).toFloat()
        val eyeZ = _center[2] + eyeDist * cy * cos(_yaw.toDouble()).toFloat()
        gl.uniform3f(_uEyePos, eyeX, eyeY, eyeZ)
        gl.uniform1f(_uMetallic, _metallic)
        gl.uniform1f(_uRoughness, _roughness)
        val lit = if (_lights.isEmpty()) 0 else 1
        gl.uniform1i(_uLit, lit)
        val useTex = if (_useTex && _tex != null) 1 else 0
        gl.uniform1i(_uUseTex, useTex)
        if (useTex != 0) {
            gl.activeTexture(WebGLRenderingContext.TEXTURE0)
            gl.bindTexture(WebGLRenderingContext.TEXTURE_2D, _tex)
            gl.uniform1i(_uBaseMap, 0)
        }
        val count = _lights.size.coerceAtMost(HolmModelContent.MAX_LIGHTS)
        gl.uniform1i(_uLightCount, count)
        for (i in 0 until HolmModelContent.MAX_LIGHTS) {
            if (i < count) {
                val L = _lights[i]
                val len = sqrt(
                    L.directionX * L.directionX +
                        L.directionY * L.directionY +
                        L.directionZ * L.directionZ,
                ).coerceAtLeast(1e-5f)
                _dirsScratch[i * 3] = L.directionX / len
                _dirsScratch[i * 3 + 1] = L.directionY / len
                _dirsScratch[i * 3 + 2] = L.directionZ / len
                _colsScratch[i * 3] = L.colorR
                _colsScratch[i * 3 + 1] = L.colorG
                _colsScratch[i * 3 + 2] = L.colorB
                _intsScratch[i] = L.intensity.coerceAtLeast(0f)
            } else {
                _dirsScratch[i * 3] = 0f
                _dirsScratch[i * 3 + 1] = 0f
                _dirsScratch[i * 3 + 2] = 1f
                _colsScratch[i * 3] = 1f
                _colsScratch[i * 3 + 1] = 1f
                _colsScratch[i * 3 + 2] = 1f
                _intsScratch[i] = 0f
            }
        }
        val dirsJs = _dirsJs ?: Float32Array(_dirsScratch.size).also { _dirsJs = it }
        val colsJs = _colsJs ?: Float32Array(_colsScratch.size).also { _colsJs = it }
        val intsJs = _intsJs ?: Float32Array(_intsScratch.size).also { _intsJs = it }
        val dirsDyn = dirsJs.asDynamic()
        val colsDyn = colsJs.asDynamic()
        val intsDyn = intsJs.asDynamic()
        for (i in _dirsScratch.indices) dirsDyn[i] = _dirsScratch[i]
        for (i in _colsScratch.indices) colsDyn[i] = _colsScratch[i]
        for (i in _intsScratch.indices) intsDyn[i] = _intsScratch[i]
        gl.uniform3fv(_uLightDirs, dirsJs)
        gl.uniform3fv(_uLightColors, colsJs)
        gl.uniform1fv(_uLightIntensity, intsJs)

        val stride = HolmModelMeshUpload.STRIDE_BYTES
        gl.bindBuffer(WebGLRenderingContext.ARRAY_BUFFER, _vbo)
        gl.enableVertexAttribArray(_aPos)
        gl.vertexAttribPointer(_aPos, 3, WebGLRenderingContext.FLOAT, false, stride, 0)
        gl.enableVertexAttribArray(_aNrm)
        gl.vertexAttribPointer(_aNrm, 3, WebGLRenderingContext.FLOAT, false, stride, 12)
        gl.enableVertexAttribArray(_aUv)
        gl.vertexAttribPointer(_aUv, 2, WebGLRenderingContext.FLOAT, false, stride, 24)
        gl.bindBuffer(WebGLRenderingContext.ELEMENT_ARRAY_BUFFER, _ibo)
        gl.drawElements(
            WebGLRenderingContext.TRIANGLES,
            _indexCount,
            WebGLRenderingContext.UNSIGNED_INT,
            0,
        )
        tickPerf(now)
    }

    private fun tickPerf(now: Double) {
        val cb = onPerf ?: return
        if (_perfWindowMs == 0.0) {
            _perfWindowMs = now
            _frameCount = 0
            return
        }
        _frameCount += 1
        val elapsed = now - _perfWindowMs
        if (elapsed >= 1000.0) {
            val fps = (_frameCount * 1000.0 / elapsed).toFloat()
            val frameMs = if (fps > 0.01f) 1000f / fps else 0f
            cb(fps, frameMs)
            _perfWindowMs = now
            _frameCount = 0
        }
    }

    private fun releaseBuffers() {
        val gl = _gl ?: return
        _vbo?.let { gl.deleteBuffer(it) }
        _ibo?.let { gl.deleteBuffer(it) }
        _tex?.let { gl.deleteTexture(it) }
        _vbo = null
        _ibo = null
        _tex = null
        _indexCount = 0
        _useTex = false
    }

    private fun destroyGl() {
        stopLoop()
        releaseBuffers()
        val gl = _gl
        val program = _program
        if (gl != null && program != null) {
            gl.deleteProgram(program)
        }
        _program = null
        _gl = null
        _mvpJs = null
        _dirsJs = null
        _colsJs = null
        _intsJs = null
        _ready = false
    }

    private fun obtainWebGl(canvas: HTMLCanvasElement): WebGLRenderingContext? {
        return try {
            val attrs = js("({ alpha: false, depth: true, antialias: true, preserveDrawingBuffer: false })")
            val gl = canvas.getContext("webgl", attrs)
                ?: canvas.getContext("experimental-webgl", attrs)
            gl?.unsafeCast<WebGLRenderingContext>()
        } catch (t: Throwable) {
            val msg = t.message ?: ""
            onError?.invoke(
                "WEBGL_CONTEXT",
                if (msg.contains("offscreen", ignoreCase = true)) {
                    "canvas transferred to Offscreen (Lite Worker); need fresh canvas"
                } else {
                    msg.ifBlank { "WebGL unavailable" }
                },
            )
            null
        }
    }

    private fun link(gl: WebGLRenderingContext, vsSrc: String, fsSrc: String): WebGLProgram? {
        val vs = compile(gl, WebGLRenderingContext.VERTEX_SHADER, vsSrc) ?: return null
        val fs = compile(gl, WebGLRenderingContext.FRAGMENT_SHADER, fsSrc) ?: return null
        val p = gl.createProgram() ?: return null
        gl.attachShader(p, vs)
        gl.attachShader(p, fs)
        gl.linkProgram(p)
        val ok = gl.getProgramParameter(p, WebGLRenderingContext.LINK_STATUS) == true
        gl.deleteShader(vs)
        gl.deleteShader(fs)
        if (!ok) {
            gl.deleteProgram(p)
            return null
        }
        return p
    }

    private fun compile(gl: WebGLRenderingContext, type: Int, src: String): dynamic {
        val s = gl.createShader(type) ?: return null
        gl.shaderSource(s, src)
        gl.compileShader(s)
        val ok = gl.getShaderParameter(s, WebGLRenderingContext.COMPILE_STATUS) == true
        if (!ok) {
            gl.deleteShader(s)
            return null
        }
        return s
    }

    companion object {
        private const val VERT = """
            attribute vec3 a_pos;
            attribute vec3 a_nrm;
            attribute vec2 a_uv;
            uniform mat4 u_mvp;
            varying vec3 v_nrm;
            varying vec3 v_pos;
            varying vec2 v_uv;
            void main() {
              v_nrm = a_nrm;
              v_pos = a_pos;
              v_uv = a_uv;
              gl_Position = u_mvp * vec4(a_pos, 1.0);
            }
        """
        private const val FRAG = """
            precision mediump float;
            varying vec3 v_nrm;
            varying vec3 v_pos;
            varying vec2 v_uv;
            uniform vec4 u_color;
            uniform vec3 u_lightDirs[8];
            uniform vec3 u_lightColors[8];
            uniform float u_lightIntensity[8];
            uniform int u_lit;
            uniform int u_lightCount;
            uniform float u_metallic;
            uniform float u_roughness;
            uniform vec3 u_eyePos;
            uniform int u_useTex;
            uniform sampler2D u_baseMap;
            vec3 fresnelSchlick(float cosTheta, vec3 F0) {
              return F0 + (1.0 - F0) * pow(1.0 - cosTheta, 5.0);
            }
            float distributionGGX(vec3 N, vec3 H, float roughness) {
              float a = roughness * roughness;
              float a2 = a * a;
              float NdotH = max(dot(N, H), 0.0);
              float denom = (NdotH * NdotH * (a2 - 1.0) + 1.0);
              return a2 / (3.14159265 * denom * denom);
            }
            float geometrySchlickGGX(float NdotV, float roughness) {
              float r = roughness + 1.0;
              float k = (r * r) / 8.0;
              return NdotV / (NdotV * (1.0 - k) + k);
            }
            float geometrySmith(vec3 N, vec3 V, vec3 L, float roughness) {
              return geometrySchlickGGX(max(dot(N, V), 0.0), roughness) *
                     geometrySchlickGGX(max(dot(N, L), 0.0), roughness);
            }
            void main() {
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
                if (i >= u_lightCount) { break; }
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
