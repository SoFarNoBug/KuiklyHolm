package com.jlj.kuiklybase.holm

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.view.Choreographer
import android.view.MotionEvent
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import com.jlj.kuiklybase.holm.gltf.GltfDocument
import com.tencent.kuikly.core.render.android.expand.component.KRView
import com.tencent.kuikly.core.render.android.export.KuiklyRenderCallback
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import org.json.JSONObject

/**
 * @CreateDate: 2026/11/12
 * @Author: jlj
 * @Description: Android KRHolmSurface — Lite=GLSurfaceView GLES；Runtime=SurfaceView + 渲染线程外泵 JNI tick。
 */
class KRHolmSurfaceView(context: Context) : KRView(context) {

    private val _glView = GLSurfaceView(context)
    private val _renderer = HolmGlesRenderer()
    private val _modelGlView = GLSurfaceView(context)
    private val _modelRenderer = HolmGlesModelRenderer()
    private val _runtimeView = SurfaceView(context)
    private var _modelMode: Boolean = false
    private var _lastTouchX: Float = 0f
    private var _lastTouchY: Float = 0f
    private var _playing: Boolean = true
    private var _scene: String = ""
    private var _warpAmount: Float = HolmSurfaceAttr.DEFAULT_WARP_AMOUNT
    private var _scrollSpeed: Float = HolmSurfaceAttr.DEFAULT_SCROLL_SPEED
    private var _maxFps: Int = HolmSurfaceAttr.DEFAULT_MAX_FPS
    private var _renderScale: Float = HolmSurfaceAttr.DEFAULT_RENDER_SCALE
    private var _layoutW: Int = 0
    private var _layoutH: Int = 0
    private var _executor: String = HolmSurfaceAttr.DEFAULT_EXECUTOR
    private var _contentId: String = ""
    private var _fragmentShader: String = ""
    private var _vertexShader: String = ""
    private var _runtimeBlockedNotified: Boolean = false
    private var _pendingErrorCode: String? = null
    private var _pendingErrorMessage: String? = null
    private var _onReady: KuiklyRenderCallback? = null
    private var _onError: KuiklyRenderCallback? = null
    private var _onPerf: KuiklyRenderCallback? = null
    private var _onShaderCompiled: KuiklyRenderCallback? = null
    private var _readyFired: Boolean = false
    private var _surfaceAlive: Boolean = false
    private var _appliedSurfaceFps: Float = -1f

    private var _fullscreenPass: HolmFullscreenPass? = null
    private var _modelPass: HolmModelPass? = null
    private var _modelPacked: HolmModelMeshUpload.Packed? = null
    private var _lastModelDoc: GltfDocument? = null
    private var _lastAlbedoOverride: com.jlj.kuiklybase.holm.gltf.GltfImage? = null
    private var _lastAlbedoGeneration: Int = -1
    /** wgpu baseColor 上传世代；packed/贴图变化才重传（审查 P2-wgpu-basecolor-reupload-per-frame）。 */
    private var _modelBaseColorUploadKey: Int = Int.MIN_VALUE
    /** 上一帧是否采样贴图；升沿强制 setBaseColor（恢复 use_tex / bind group）。 */
    private var _modelLastWantTex: Boolean = false
    private var _modelYaw: Float = 0.4f
    private var _modelPitch: Float = 0.3f
    private val _modelMvp = FloatArray(16)
    /** UI 与渲染线程共享；Surface 有效性以本旗标为准。 */
    private val _runtimeSurfaceValid = AtomicBoolean(false)
    private var _runtimeWidth: Int = 1
    private var _runtimeHeight: Int = 1
    private var _runtimeLastFrameNs: Long = 0L
    private var _runtimePerfWindowNs: Long = 0L
    private var _runtimePerfFrames: Int = 0
    private var _runtimePumpPosted: Boolean = false
    private var _runtimeBackendId: String = HolmExecutor.BACKEND_WGPU_M0
    /** Provider 未注册 / 未 setDefault：onReady 须诚实 BLOCKED，禁止回报假 gles2。 */
    private var _providerBlocked: Boolean = false
    private val _runtimeEagerDestroying = AtomicBoolean(false)

    private var _renderThread = HandlerThread("kmp-wgpu-native").also { it.start() }
    private var _renderHandler = Handler(_renderThread.looper)
    private var _choreographer: Choreographer? = null

    private val _glSurfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            _surfaceAlive = true
            _appliedSurfaceFps = -1f
            applySurfaceFrameRate()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            applySurfaceFrameRate()
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            _surfaceAlive = false
            _appliedSurfaceFps = -1f
        }
    }

    private val _runtimeSurfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            if (!HolmExecutor.isWgpu(_executor)) return
            val surface = holder.surface ?: return
            if (!surface.isValid) return
            _runtimeSurfaceValid.set(true)
            val frame = holder.surfaceFrame
            _runtimeWidth = frame.width().coerceAtLeast(1)
            _runtimeHeight = frame.height().coerceAtLeast(1)
            applyRuntimeSurfaceFrameRate(surface)
            if (_modelMode) {
                postCreateModelSession(surface, _runtimeWidth, _runtimeHeight)
            } else {
                postCreateRuntimeSession(surface, _runtimeWidth, _runtimeHeight)
            }
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            if (!HolmExecutor.isWgpu(_executor)) return
            val w = width.coerceAtLeast(1)
            val h = height.coerceAtLeast(1)
            _runtimeWidth = w
            _runtimeHeight = h
            val surface = holder.surface
            if (surface != null && surface.isValid) {
                applyRuntimeSurfaceFrameRate(surface)
            }
            ensureRenderThread()
            _renderHandler.post {
                val model = _modelPass
                if (_modelMode && model != null && _runtimeSurfaceValid.get()) {
                    model.resize(w, h)
                    return@post
                }
                val pass = _fullscreenPass
                if (pass != null && _runtimeSurfaceValid.get()) {
                    pass.resize(w, h)
                }
            }
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            _runtimeSurfaceValid.set(false)
            // 急拆：在返回前停用 Surface，避免 native 继续持有
            eagerDestroyRuntimeSession(waitMs = 800L)
        }
    }

    private val _frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            _runtimePumpPosted = false
            if (!HolmExecutor.isWgpu(_executor) || !_playing) {
                return
            }
            if (_runtimeLastFrameNs == 0L) {
                _runtimeLastFrameNs = frameTimeNanos
            }
            val dtSecs = ((frameTimeNanos - _runtimeLastFrameNs) / 1_000_000_000.0)
                .toFloat()
                .coerceIn(0f, MAX_DT_SEC)
            _runtimeLastFrameNs = frameTimeNanos
            if (!_runtimeSurfaceValid.get()) {
                destroyRuntimeSessionOnRenderThread()
                return
            }
            if (_modelMode) {
                val model = _modelPass ?: return
                pushModelFrameToPass(model)
                val ok = model.tick(dtSecs)
                if (!ok) {
                    val drained = flushModelErrors(model)
                    if (drained == 0) {
                        val code = model.lastErrorCode().ifBlank { "TICK" }
                        val detail = model.lastErrorMessage()
                            .ifBlank { "ModelPass tick failed" }
                        post {
                            if (!_runtimeBlockedNotified) {
                                _runtimeBlockedNotified = true
                                fireError(code, detail)
                            }
                        }
                    }
                    HolmWgpuNative.markPresentable(false)
                    destroyRuntimeSessionOnRenderThread()
                    return
                }
                flushModelErrors(model)
                if (!HolmWgpuNative.isM0Presentable()) {
                    HolmWgpuNative.markPresentable(true)
                    _runtimeBackendId = model.backendId()
                    post {
                        if (!_readyFired) {
                            _readyFired = true
                            fireReady()
                        }
                    }
                }
                tickRuntimePerf(frameTimeNanos)
                scheduleRuntimePump()
                return
            }
            val pass = _fullscreenPass ?: return
            val ok = pass.tick(dtSecs)
            if (!ok) {
                // 只走 drain（Rust 已 emit）；空则回落 lastError，避免双发
                val drained = flushRuntimeErrors(pass)
                if (drained == 0) {
                    val code = pass.lastErrorCode().ifBlank { "TICK" }
                    val detail = pass.lastErrorMessage()
                        .ifBlank { "DualTrack B BLOCKED: kmp_wgpu tick failed. No silent GLES stand-in." }
                    post {
                        if (!_runtimeBlockedNotified) {
                            _runtimeBlockedNotified = true
                            fireError(code, detail)
                        }
                    }
                } else if (!_runtimeBlockedNotified) {
                    _runtimeBlockedNotified = true
                }
                HolmWgpuNative.markPresentable(false)
                destroyRuntimeSessionOnRenderThread()
                return
            }
            flushRuntimeErrors(pass)
            if (!HolmWgpuNative.isM0Presentable()) {
                HolmWgpuNative.markPresentable(true)
                _runtimeBackendId = pass.backendId()
                post {
                    if (!_readyFired) {
                        _readyFired = true
                        fireReady()
                    }
                }
            }
            tickRuntimePerf(frameTimeNanos)
            scheduleRuntimePump()
        }
    }

    init {
        HolmUmbrellaBootstrap.ensure()
        _glView.setEGLContextClientVersion(2)
        _glView.setRenderer(_renderer)
        _glView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        _glView.holder.addCallback(_glSurfaceCallback)
        addView(
            _glView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )

        _runtimeView.holder.addCallback(_runtimeSurfaceCallback)
        _runtimeView.visibility = View.GONE
        addView(
            _runtimeView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )

        _modelGlView.setEGLContextClientVersion(2)
        // Tokyo 等大场景：默认常为 16-bit depth，轨道拖转易 z-fighting 闪烁
        _modelGlView.setEGLConfigChooser(8, 8, 8, 8, 24, 0)
        _modelGlView.setRenderer(_modelRenderer)
        _modelGlView.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        _modelGlView.visibility = View.GONE
        addView(
            _modelGlView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        _modelRenderer.onReady = {
            post {
                if (_modelMode && !_readyFired) {
                    _readyFired = true
                    fireReady()
                }
            }
        }
        _modelRenderer.onError = { code, message ->
            post { fireError(code, message) }
        }
        _modelRenderer.onPerf = { fps, frameMs ->
            post { firePerf(fps, frameMs) }
        }
        _modelRenderer.lightsProvider = { _modelContent?.lights.orEmpty() }
        _modelRenderer.metallicProvider = { _modelContent?.metallicOverride }
        _modelRenderer.roughnessProvider = { _modelContent?.roughnessOverride }

        _renderer.onReady = {
            post {
                if (!_readyFired && !HolmExecutor.isWgpu(_executor)) {
                    _readyFired = true
                    fireReady()
                }
            }
        }
        _renderer.onError = { code, message ->
            post { fireError(code, message) }
        }
        _renderer.onPerf = { fps, frameMs ->
            post { firePerf(fps, frameMs) }
        }
        _renderer.onShaderCompiled = { ok, wrapMs, compileMs ->
            post { fireShaderCompiled(ok, wrapMs, compileMs, HolmExecutor.GL) }
        }

        ensureRenderThread()
    }

    override fun setProp(propKey: String, propValue: Any): Boolean {
        return when (propKey) {
            HolmSurfaceAttr.PROP_CONTENT_ID -> {
                val next = propValue.toString()
                if (next != _contentId) {
                    if (_contentId.isNotEmpty()) {
                        HolmContentRegistry.unregister(_contentId)
                    }
                    _contentId = next
                    applyHolmContent()
                }
                true
            }
            HolmSurfaceAttr.PROP_PLAYING -> {
                _playing = propValue.toBool()
                if (HolmExecutor.isWgpu(_executor)) {
                    if (_modelMode) {
                        postRuntimeModel { it.setPlaying(_playing) }
                    } else {
                        postRuntime { it.setPlaying(_playing) }
                    }
                    if (_playing) {
                        ensureRenderThread()
                        _renderHandler.post { scheduleRuntimePump() }
                    }
                } else {
                    applyPlayingRenderMode()
                }
                true
            }
            HolmSurfaceAttr.PROP_MAX_FPS -> {
                val next = propValue.toHolmInt(HolmSurfaceAttr.DEFAULT_MAX_FPS).coerceAtLeast(0)
                if (next != _maxFps) {
                    _maxFps = next
                    applySurfaceFrameRate()
                    if (HolmExecutor.isWgpu(_executor) && _runtimeSurfaceValid.get()) {
                        val surface = _runtimeView.holder.surface
                        if (surface != null && surface.isValid) {
                            applyRuntimeSurfaceFrameRate(surface)
                        }
                    }
                }
                true
            }
            HolmSurfaceAttr.PROP_RENDER_SCALE -> {
                val next = HolmSurfaceAttr.normalizeRenderScale(
                    propValue.toHolmFloat(HolmSurfaceAttr.DEFAULT_RENDER_SCALE),
                )
                if (next != _renderScale) {
                    _renderScale = next
                    applyBufferGeometry()
                }
                true
            }
            HolmSurfaceAttr.PROP_EXECUTOR -> {
                val next = HolmExecutor.normalize(propValue.toString())
                if (next != _executor) {
                    _executor = next
                    _readyFired = false
                    _runtimeBlockedNotified = false
                    if (_modelMode) {
                        val content = _modelContent
                        if (content != null) {
                            // 切 executor：拆旧层后按新轨重建；必须按当前 mode 重 pack 灌贴图（勿复用可能 useTexture=false 的旧 packed）
                            enterModelPresentMode(content)
                            _modelBaseColorUploadKey = Int.MIN_VALUE
                            _modelLastWantTex = false
                            val doc = _lastModelDoc
                            if (doc != null) {
                                applyModelPacked(content, doc, _lastAlbedoOverride)
                            } else {
                                _modelPacked?.let { packed ->
                                    if (HolmExecutor.isWgpu(next)) {
                                        postRuntimeModel { pass ->
                                            pass.setMeshes(packed.verts, packed.indices)
                                            pushModelFrameToPass(pass)
                                        }
                                    } else {
                                        _modelRenderer.setOrbit(
                                            _modelYaw,
                                            _modelPitch,
                                            content.orbitEnabled,
                                        )
                                        _modelRenderer.setAppearance(packed.color, content.lights)
                                        _modelRenderer.setDisplayMode(content.displayMode)
                                        _modelGlView.queueEvent {
                                            _modelRenderer.uploadPacked(packed)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        applyExecutorMode()
                    }
                }
                true
            }
            HolmSurfaceEvent.ON_READY -> {
                _onReady = propValue as? KuiklyRenderCallback
                if (_readyFired) {
                    fireReady()
                }
                true
            }
            HolmSurfaceEvent.ON_ERROR -> {
                _onError = propValue as? KuiklyRenderCallback
                // 仅重放创建期 BLOCKED；SHADER_* 全量 replay 会在成功换档后 sticky 红字
                if (_pendingErrorCode == HolmExecutor.ERROR_BLOCKED) {
                    replayPendingError()
                }
                true
            }
            HolmSurfaceEvent.ON_PERF -> {
                _onPerf = propValue as? KuiklyRenderCallback
                true
            }
            HolmSurfaceEvent.ON_SHADER_COMPILED -> {
                _onShaderCompiled = propValue as? KuiklyRenderCallback
                true
            }
            HolmSurfaceAttr.PROP_BRIDGE_MODEL_DISPLAY_MODE -> {
                // Registry 路径：Content 已就地 setDisplayMode；此处热切 GPU mode / 重 pack solid
                if (_modelMode) {
                    applyModelDisplayModeHot()
                }
                true
            }
            HolmSurfaceAttr.PROP_BRIDGE_MODEL_ALBEDO_URI,
            HolmSurfaceAttr.PROP_BRIDGE_MODEL_ALBEDO_BYTES_B64 -> {
                // Content.albedoGeneration 已在 Demo/setAlbedo* 侧递增
                maybeReloadAlbedoHot()
                true
            }
            else -> super.setProp(propKey, propValue)
        }
    }

    /**
     * contentId → Registry；Shader 走现有片元路径；Model 真画见 M1（本方法触发加载钩子）。
     */
    private fun applyHolmContent() {
        if (_contentId.isEmpty()) {
            clearShaderContent()
            clearModelPresent()
            return
        }
        when (val content = HolmContentRegistry.get(_contentId)) {
            null -> {
                clearShaderContent()
                clearModelPresent()
            }
            is HolmShaderContent -> {
                clearModelPresent()
                _warpAmount = content.warpAmount
                _scrollSpeed = content.scrollSpeed
                _fragmentShader = content.source
                _vertexShader = content.vertexSource
                _renderer.setWarpAmount(_warpAmount)
                _renderer.setScrollSpeed(_scrollSpeed)
                applyShaderToActiveBackend()
            }
            is HolmModelContent -> {
                clearShaderContent()
                beginModelPresent(content)
            }
        }
    }

    private fun clearShaderContent() {
        _fragmentShader = ""
        _vertexShader = ""
        _scene = ""
        if (HolmExecutor.isWgpu(_executor)) {
            postRuntime { applyRuntimeShaders(it) }
        } else {
            _glView.queueEvent {
                _renderer.setShaders("", "", "")
            }
        }
    }

    private fun applyShaderToActiveBackend() {
        if (HolmExecutor.isWgpu(_executor)) {
            if (HolmShaderResolve.looksLikeWgslFragment(_fragmentShader)) {
                postRuntime { applyRuntimeShaders(it) }
            } else {
                post { fireShaderCompiled(false, 0f, 0f, HolmExecutor.WGPU) }
            }
        } else if (!HolmShaderResolve.looksLikeWgslFragment(_fragmentShader)) {
            val scene = _scene
            val frag = _fragmentShader
            val vert = _vertexShader
            _glView.queueEvent {
                _renderer.setShaders(scene, frag, vert)
            }
        } else {
            post { fireShaderCompiled(false, 0f, 0f, HolmExecutor.GL) }
        }
    }

    private var _modelContent: HolmModelContent? = null

    private fun clearModelPresent() {
        if (_modelMode || _modelContent != null) {
            HolmAndroidModelPresenter.detach(this)
        }
        _modelContent = null
    }

    private fun beginModelPresent(content: HolmModelContent) {
        // 同 Content 实例：mode/灯靠 provider；换皮靠 generation → reloadAlbedo（勿整模重 parse）
        if (_modelMode &&
            _modelContent === content &&
            _lastModelDoc != null &&
            _modelPacked != null
        ) {
            _modelContent = content
            if (content.albedoGeneration != _lastAlbedoGeneration) {
                HolmAndroidModelPresenter.reloadAlbedo(this, content)
            } else {
                applyModelDisplayModeHot()
            }
            return
        }
        _modelContent = content
        HolmAndroidModelPresenter.attach(this, content)
    }

    private fun maybeReloadAlbedoHot() {
        if (!_modelMode || _lastModelDoc == null) return
        val content = _modelContent ?: return
        if (content.albedoGeneration == _lastAlbedoGeneration) return
        HolmAndroidModelPresenter.reloadAlbedo(this, content)
    }

    private fun applyModelDisplayModeHot() {
        val content = _modelContent ?: return
        val doc = _lastModelDoc
        if (HolmExecutor.isWgpu(_executor)) {
            postRuntimeModel { pass ->
                pass.setDisplayMode(HolmModelAppearance.modeInt(content.displayMode))
                pushModelFrameToPass(pass)
            }
        } else {
            _modelRenderer.setDisplayMode(content.displayMode)
        }
        // solid 色 / useTexture 旗标随 mode 变 → 同 doc 重 pack（mesh 字节同，Appearance 不同）
        if (doc != null) {
            applyModelPacked(content, doc, _lastAlbedoOverride)
        }
    }

    internal fun enterModelPresentMode(content: HolmModelContent) {
        val alreadyModel = _modelMode
        // 同轨仅换资产：保留 orbit，且勿拆 Pass / 勿用旧 mesh 重灌（避免闪一下 + 视角重置）
        val stayOnWgpu =
            alreadyModel && HolmExecutor.isWgpu(_executor) && _modelPass != null
        val stayOnGles =
            alreadyModel && !HolmExecutor.isWgpu(_executor) && _modelGlView.visibility == View.VISIBLE
        _modelContent = content
        _modelMode = true
        background = null
        if (!alreadyModel) {
            _readyFired = false
            _modelYaw = content.yaw
            _modelPitch = content.pitch.coerceIn(-1.2f, 1.2f)
        }
        if (HolmExecutor.isWgpu(_executor)) {
            if (stayOnWgpu) {
                return
            }
            // 真 wgpu ModelPass：占 Runtime Surface，勿挂 GLES 模型层
            _modelGlView.visibility = View.GONE
            _modelGlView.onPause()
            _glView.visibility = View.GONE
            _glView.onPause()
            eagerDestroyRuntimeSession(waitMs = 400L)
            if (!HolmWgpuNative.isLibraryLoaded()) {
                HolmWgpuNative.markPresentable(false)
                _runtimeView.visibility = View.GONE
                setBackgroundColor(0xFF1E2A4A.toInt())
                fireError(HolmExecutor.ERROR_BLOCKED, HolmWgpuNative.blockedMessage())
                if (!_readyFired) {
                    _readyFired = true
                    fireReady()
                }
                return
            }
            _runtimeView.visibility = View.VISIBLE
            // Pass-only destroy 后 Surface 仍活：恢复 valid 并立即建 ModelPass（勿等不会再来的 surfaceCreated）
            val surface = rearmRuntimeSurfaceIfAlive()
            if (surface != null) {
                postCreateModelSession(surface, _runtimeWidth, _runtimeHeight)
            }
        } else {
            if (!stayOnGles) {
                eagerDestroyRuntimeSession(waitMs = 400L)
                _runtimeView.visibility = View.GONE
                _glView.visibility = View.GONE
                _glView.onPause()
                _modelGlView.visibility = View.VISIBLE
                _modelGlView.onResume()
            }
            val color = content.solidColorRgba ?: HolmModelContent.DEFAULT_SOLID_COLOR
            _modelRenderer.setAppearance(color, content.lights)
            _modelRenderer.setDisplayMode(content.displayMode)
            _modelRenderer.setOrbit(_modelYaw, _modelPitch, content.orbitEnabled)
            _modelRenderer.lightsProvider = { _modelContent?.lights.orEmpty() }
            _modelRenderer.metallicProvider = { _modelContent?.metallicOverride }
            _modelRenderer.roughnessProvider = { _modelContent?.roughnessOverride }
            _modelRenderer.modeProvider = {
                _modelContent?.displayMode ?: HolmModelDisplayMode.TEXTURED
            }
            // 仅 SOLID 覆盖色；textured 保持 packed/baseColorFactor，禁止每帧打成 DEFAULT 灰白
            _modelRenderer.colorProvider = {
                val c = _modelContent
                if (c?.displayMode == HolmModelDisplayMode.SOLID) {
                    c.solidColorRgba ?: HolmModelContent.DEFAULT_SOLID_COLOR
                } else {
                    null
                }
            }
            // 同轨换资产：停上一帧；首进/切轨无旧帧则清屏（ADR 0022）
            if (stayOnGles) {
                _modelGlView.queueEvent { _modelRenderer.beginHoldForReload() }
            } else {
                _modelGlView.queueEvent { _modelRenderer.clearGpu() }
            }
        }
    }

    internal fun onModelDocumentReady(
        content: HolmModelContent,
        doc: GltfDocument,
        albedoOverride: com.jlj.kuiklybase.holm.gltf.GltfImage? = null,
    ) {
        if (!_modelMode) return
        _modelContent = content
        _lastModelDoc = doc
        _lastAlbedoOverride = albedoOverride
        _lastAlbedoGeneration = content.albedoGeneration
        applyModelPacked(content, doc, albedoOverride)
    }

    internal fun onModelAlbedoReady(
        content: HolmModelContent,
        albedoOverride: com.jlj.kuiklybase.holm.gltf.GltfImage?,
    ) {
        if (!_modelMode) return
        val doc = _lastModelDoc ?: return
        _modelContent = content
        _lastAlbedoOverride = albedoOverride
        _lastAlbedoGeneration = content.albedoGeneration
        // 换皮：只换贴图世代；mesh 不变 → 重 pack 颜色/useTexture 后只更新 tex
        val packed = HolmModelAppearance.pack(doc, content, albedoOverride)
        _modelPacked = packed
        _modelBaseColorUploadKey = Int.MIN_VALUE
        if (HolmExecutor.isWgpu(_executor)) {
            postRuntimeModel { pass ->
                pushModelFrameToPass(pass)
            }
        } else {
            _modelGlView.queueEvent {
                _modelRenderer.setDisplayMode(content.displayMode)
                _modelRenderer.setBaseColorImage(packed.baseColorImage)
                _modelRenderer.setAppearance(packed.color, content.lights)
            }
        }
    }

    private fun applyModelPacked(
        content: HolmModelContent,
        doc: GltfDocument,
        albedoOverride: com.jlj.kuiklybase.holm.gltf.GltfImage?,
    ) {
        val packed = HolmModelAppearance.pack(doc, content, albedoOverride)
        _modelPacked = packed
        _modelBaseColorUploadKey = Int.MIN_VALUE
        if (HolmExecutor.isWgpu(_executor)) {
            postRuntimeModel { pass ->
                pass.setMeshes(packed.verts, packed.indices)
                pass.setDisplayMode(HolmModelAppearance.modeInt(content.displayMode))
                pushModelFrameToPass(pass)
            }
            if (!_readyFired && _modelPass != null) {
                _readyFired = true
                fireReady()
            }
        } else {
            _modelGlView.queueEvent {
                _modelRenderer.setDisplayMode(content.displayMode)
                _modelRenderer.uploadPacked(packed)
            }
            if (!_readyFired) {
                _readyFired = true
                fireReady()
            }
        }
    }

    internal fun onModelLoadFailed(code: String, message: String) {
        fireError(code, message)
        _modelPacked = null
        _lastModelDoc = null
        _lastAlbedoOverride = null
        _lastAlbedoGeneration = -1
        _modelBaseColorUploadKey = Int.MIN_VALUE
        _modelLastWantTex = false
        if (HolmExecutor.isWgpu(_executor)) {
            postRuntimeModel { it.setMeshes(FloatArray(0), IntArray(0)) }
        } else {
            _modelGlView.queueEvent { _modelRenderer.clearGpu() }
        }
    }

    internal fun exitModelPresentMode() {
        _modelMode = false
        _modelContent = null
        _modelPacked = null
        _lastModelDoc = null
        _lastAlbedoOverride = null
        _lastAlbedoGeneration = -1
        _modelBaseColorUploadKey = Int.MIN_VALUE
        _modelLastWantTex = false
        _modelGlView.queueEvent { _modelRenderer.clearGpu() }
        _modelGlView.visibility = View.GONE
        _modelGlView.onPause()
        // 拆 ModelPass（若有）后回 Shader 轨
        eagerDestroyRuntimeSession(waitMs = 400L)
        applyExecutorMode()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!_modelMode) {
            return super.onTouchEvent(event)
        }
        val content = _modelContent
        if (content == null || !content.orbitEnabled) {
            return super.onTouchEvent(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                _lastTouchX = event.x
                _lastTouchY = event.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - _lastTouchX
                val dy = event.y - _lastTouchY
                _lastTouchX = event.x
                _lastTouchY = event.y
                // 转台手感：指滑方向与模型同向（yaw/pitch 相对 orbit-camera 均取反）
                _modelYaw -= dx * 0.01f
                _modelPitch = (_modelPitch + dy * 0.01f).coerceIn(-1.2f, 1.2f)
                content.setYaw(_modelYaw)
                content.setPitch(_modelPitch)
                if (!HolmExecutor.isWgpu(_executor)) {
                    _modelRenderer.nudgeOrbit(-dx, dy)
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun pushModelFrameToPass(pass: HolmModelPass) {
        val packed = _modelPacked ?: return
        val content = _modelContent
        val aspect = if (_runtimeHeight > 0) {
            _runtimeWidth.toFloat() / _runtimeHeight.toFloat()
        } else {
            1f
        }
        HolmModelMeshUpload.mvp(
            _modelMvp,
            packed.center,
            packed.radius,
            _modelYaw,
            _modelPitch,
            aspect,
        )
        val lights = content?.lights.orEmpty()
        val lit = lights.isNotEmpty()
        val lightDir = if (lit) {
            floatArrayOf(lights[0].directionX, lights[0].directionY, lights[0].directionZ)
        } else {
            floatArrayOf(0.3f, 0.8f, 0.4f)
        }
        val mode = content?.displayMode ?: HolmModelDisplayMode.TEXTURED
        val img = packed.baseColorImage
            ?: _lastAlbedoOverride
            ?: _lastModelDoc?.baseColorImage
        val wantTex = HolmModelPresentRules.wantTexture(mode, img)
        pass.setDisplayMode(HolmModelAppearance.modeInt(mode))
        val drawColor = FloatArray(4)
        HolmModelPresentRules.fillDrawColor(
            out = drawColor,
            mode = mode,
            packedColor = packed.color,
            solidColor = content?.solidColorRgba,
            intensity = 1f,
        )
        val effectiveLit = HolmModelPresentRules.frameLit(mode, lit)
        pass.setFrame(_modelMvp, drawColor, effectiveLit, lightDir)
        val metallic = content?.metallicOverride ?: packed.metallic
        val roughness = content?.roughnessOverride ?: packed.roughness
        pass.setMaterial(metallic, roughness)
        val eyeDist = packed.radius * 3.2f
        val cy = kotlin.math.cos(_modelPitch.toDouble()).toFloat()
        val eye = floatArrayOf(
            packed.center[0] + eyeDist * cy * kotlin.math.sin(_modelYaw.toDouble()).toFloat(),
            packed.center[1] + eyeDist * kotlin.math.sin(_modelPitch.toDouble()).toFloat(),
            packed.center[2] + eyeDist * cy * kotlin.math.cos(_modelYaw.toDouble()).toFloat(),
            if (wantTex) 1f else 0f,
        )
        pass.setEye(eye)
        val n = lights.size.coerceAtMost(HolmModelContent.MAX_LIGHTS)
        if (n > 0) {
            val dirs = FloatArray(n * 3)
            val cols = FloatArray(n * 3)
            val ints = FloatArray(n)
            for (i in 0 until n) {
                val L = lights[i]
                dirs[i * 3] = L.directionX
                dirs[i * 3 + 1] = L.directionY
                dirs[i * 3 + 2] = L.directionZ
                cols[i * 3] = L.colorR
                cols[i * 3 + 1] = L.colorG
                cols[i * 3 + 2] = L.colorB
                ints[i] = L.intensity
            }
            pass.setLights(dirs, cols, ints)
        } else {
            pass.setLights(FloatArray(0), FloatArray(0), FloatArray(0))
        }
        val idHash = if (img != null) System.identityHashCode(img.rgba) else 0
        val composedKey =
            if (img != null) HolmModelPresentRules.texKey(img) + 17 * idHash else 0
        var texResident = !wantTex
        when (
            HolmModelPresentRules.baseColorAction(
                wantTex = wantTex,
                img = img,
                lastWantTex = _modelLastWantTex,
                lastKey = _modelBaseColorUploadKey,
                texKeyIdentity = idHash,
            )
        ) {
            HolmModelPresentRules.BaseColorAction.Upload -> {
                if (img != null && pass.setBaseColorRgba(img.rgba, img.width, img.height)) {
                    _modelBaseColorUploadKey = composedKey
                    texResident = true
                }
            }
            HolmModelPresentRules.BaseColorAction.KeepResident -> {
                texResident = true
            }
            HolmModelPresentRules.BaseColorAction.ClearIfNoImage -> {
                if (_modelBaseColorUploadKey != 0 && _modelBaseColorUploadKey != Int.MIN_VALUE) {
                    pass.clearBaseColor()
                    _modelBaseColorUploadKey = 0
                }
            }
            HolmModelPresentRules.BaseColorAction.None -> Unit
        }
        pass.setUseTexture(wantTex && texResident)
        _modelLastWantTex = wantTex && texResident
    }

    private fun postRuntimeModel(block: (HolmModelPass) -> Unit) {
        ensureRenderThread()
        _renderHandler.post {
            val pass = _modelPass
            if (pass != null) {
                block(pass)
            }
        }
    }

    /**
     * 仅换 Pass、Android Surface 仍活时：恢复 `_runtimeSurfaceValid` 并返回 Surface。
     * Surface 未就绪则返回 null，等 `surfaceCreated`。
     */
    private fun rearmRuntimeSurfaceIfAlive(): Surface? {
        val holder = _runtimeView.holder
        val surface = holder.surface
        if (surface == null || !surface.isValid) {
            return null
        }
        _runtimeSurfaceValid.set(true)
        val frame = holder.surfaceFrame
        _runtimeWidth = frame.width().coerceAtLeast(1)
        _runtimeHeight = frame.height().coerceAtLeast(1)
        applyRuntimeSurfaceFrameRate(surface)
        return surface
    }

    private fun postCreateModelSession(surface: Surface, width: Int, height: Int) {
        ensureRenderThread()
        _renderHandler.post {
            if (!_modelMode || !HolmExecutor.isWgpu(_executor) || !_runtimeSurfaceValid.get()) {
                return@post
            }
            destroyRuntimeSessionOnRenderThread()
            val pass = HolmWgpuNative.createModelPass(surface, width, height)
            if (pass == null) {
                HolmWgpuNative.markPresentable(false)
                post {
                    setBackgroundColor(0xFF1E2A4A.toInt())
                    if (!_runtimeBlockedNotified) {
                        _runtimeBlockedNotified = true
                        fireError(HolmExecutor.ERROR_BLOCKED, HolmWgpuNative.blockedMessage())
                    }
                    if (!_readyFired) {
                        _readyFired = true
                        fireReady()
                    }
                }
                return@post
            }
            _modelPass = pass
            // 新 Pass 默认白 1×1；必须强制升沿灌贴图（勿沿用上个 Pass 的 upload key）
            invalidateModelTexResidency()
            pass.setPlaying(_playing)
            _modelPacked?.let { packed ->
                pass.setMeshes(packed.verts, packed.indices)
                pushModelFrameToPass(pass)
            }
            _runtimeLastFrameNs = 0L
            scheduleRuntimePump()
            post {
                if (!_readyFired) {
                    _readyFired = true
                    _runtimeBackendId = pass.backendId()
                    HolmWgpuNative.markPresentable(true)
                    fireReady()
                }
            }
        }
    }

    private fun flushModelErrors(pass: HolmModelPass): Int {
        val errs = pass.drainErrors()
        if (errs.isEmpty()) return 0
        post {
            for ((code, message) in errs) {
                fireError(code.ifBlank { "WGPU_VALIDATION" }, message)
            }
        }
        return errs.size
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != _layoutW || h != _layoutH) {
            _layoutW = w
            _layoutH = h
            applyBufferGeometry()
        }
    }

    /** layout px × renderScale → Surface 缓冲；1.0 恢复跟随 layout。 */
    private fun applyBufferGeometry() {
        if (_layoutW <= 0 || _layoutH <= 0) {
            return
        }
        val scale = HolmSurfaceAttr.normalizeRenderScale(_renderScale)
        if (scale >= 0.999f) {
            _glView.holder.setSizeFromLayout()
            _runtimeView.holder.setSizeFromLayout()
            _modelGlView.holder.setSizeFromLayout()
            return
        }
        val bufW = kotlin.math.floor(_layoutW * scale).toInt().coerceAtLeast(1)
        val bufH = kotlin.math.floor(_layoutH * scale).toInt().coerceAtLeast(1)
        _glView.holder.setFixedSize(bufW, bufH)
        _runtimeView.holder.setFixedSize(bufW, bufH)
        _modelGlView.holder.setFixedSize(bufW, bufH)
    }

    override fun onDetachedFromWindow() {
        HolmAndroidModelPresenter.cancelPending()
        if (_contentId.isNotEmpty()) {
            HolmContentRegistry.unregister(_contentId)
            _contentId = ""
        }
        if (HolmExecutor.isWgpu(_executor)) {
            eagerDestroyRuntimeSession(waitMs = 800L)
        } else {
            _glView.queueEvent {
                _renderer.release()
            }
            _glView.onPause()
        }
        _choreographer = null
        _renderThread.quitSafely()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        ensureRenderThread()
        if (HolmExecutor.isWgpu(_executor)) {
            applyExecutorMode()
        } else {
            _glView.onResume()
            applySurfaceFrameRate()
        }
    }

    /**
     * API 31+：把 maxFps 写成 Surface 帧率**提示**（0→峰值档 120）；同值不重复申请。
     *
     * 已知限制（本单不修）：
     * - `setFrameRate` 对系统只是建议，`RENDERMODE_CONTINUOUSLY` 仍常按显示 vsync（如 60）回调
     *   `onDrawFrame`，故 Demo 设 30 时 `onPerf` 仍可能报 ~60——那是**真实 GL 提交率**，不是统计错误。
     * - 在 CONTINUOUSLY 里用累加器跳过 clear/draw 会 swap 未画缓冲 → 闪烁，已去掉。
     * - 若将来要「设 30 则真实提交也到 ~30」，需改 WHEN_DIRTY + Choreographer/`requestRender` 自建时钟。
     */
    private fun applySurfaceFrameRate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!_surfaceAlive) return
        val surface = _glView.holder.surface ?: return
        if (!surface.isValid) return
        val fps = if (_maxFps <= 0) UNLIMITED_SURFACE_FPS else _maxFps.toFloat()
        if (fps == _appliedSurfaceFps) return
        runCatching {
            surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            _appliedSurfaceFps = fps
        }
    }

    private fun applyRuntimeSurfaceFrameRate(surface: Surface) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        if (!surface.isValid) return
        val fps = if (_maxFps <= 0) UNLIMITED_SURFACE_FPS else _maxFps.toFloat()
        runCatching {
            surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
    }

    private fun applyPlayingRenderMode() {
        if (HolmExecutor.isWgpu(_executor)) {
            _glView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            return
        }
        _glView.renderMode = if (_playing) {
            GLSurfaceView.RENDERMODE_CONTINUOUSLY
        } else {
            GLSurfaceView.RENDERMODE_WHEN_DIRTY
        }
    }

    private fun applyExecutorMode() {
        HolmUmbrellaBootstrap.ensure()
        try {
            HolmProviders.requireForExecutor(_executor)
            _providerBlocked = false
        } catch (e: IllegalStateException) {
            _providerBlocked = true
            setBackgroundColor(0xFF1E2A4A.toInt())
            if (!_runtimeBlockedNotified) {
                _runtimeBlockedNotified = true
                fireError(HolmExecutor.ERROR_BLOCKED, e.message ?: HolmProviders.missingDefaultMessage())
            }
            if (!_readyFired) {
                _readyFired = true
                fireReady()
            }
            return
        }
        if (HolmExecutor.isWgpu(_executor)) {
            // 切 Runtime：停 Lite GLES，挂 SurfaceView；create 在 surfaceCreated
            // onPause 会丢 EGL；先失效 program，避免切回 Lite 时 same-check 误跳过重编 → 蓝屏
            _renderer.markContextLost()
            _glView.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            _glView.onPause()
            _glView.visibility = View.GONE
            if (!HolmWgpuNative.isLibraryLoaded()) {
                HolmWgpuNative.markPresentable(false)
                _runtimeView.visibility = View.GONE
                setBackgroundColor(0xFF1E2A4A.toInt())
                if (!_runtimeBlockedNotified) {
                    _runtimeBlockedNotified = true
                    fireError(HolmExecutor.ERROR_BLOCKED, HolmWgpuNative.blockedMessage())
                }
                if (!_readyFired) {
                    _readyFired = true
                    fireReady()
                }
                return
            }
            background = null
            clearPendingError()
            ensureRenderThread()
            _runtimeView.visibility = View.VISIBLE
            // Surface 已在则立即 create（含从 GL 切回时 eagerDestroy 后 valid 被清的情况）
            val surface = rearmRuntimeSurfaceIfAlive()
            if (surface != null) {
                if (_modelMode) {
                    postCreateModelSession(surface, _runtimeWidth, _runtimeHeight)
                } else {
                    postCreateRuntimeSession(surface, _runtimeWidth, _runtimeHeight)
                }
            }
        } else {
            // 切 Lite：急拆 Session，还原 GLSurfaceView，并强制用当前片元重编（Runtime 期未喂 GLES）
            eagerDestroyRuntimeSession(waitMs = 800L)
            HolmWgpuNative.markPresentable(false)
            _runtimeView.visibility = View.GONE
            background = null
            // 丢弃可能过期的 program / surfaceReady（pause 后 same-check 会误判已就绪）
            _renderer.markContextLost()
            _glView.visibility = View.VISIBLE
            clearPendingError()
            _glView.onResume()
            applyPlayingRenderMode()
            val scene = _scene
            val frag = _fragmentShader
            val vert = _vertexShader
            _glView.queueEvent {
                _renderer.setShaders(scene, frag, vert)
            }
            // Surface 可能已在：不依赖 onSurfaceCreated 再发 onReady（防 backend 粘 wgpu）
            if (!_readyFired) {
                _readyFired = true
                fireReady()
            }
        }
    }

    private fun postCreateRuntimeSession(surface: Surface, width: Int, height: Int) {
        ensureRenderThread()
        _renderHandler.post {
            if (!HolmExecutor.isWgpu(_executor) || !_runtimeSurfaceValid.get()) return@post
            if (_fullscreenPass != null) {
                destroyRuntimeSessionOnRenderThread()
            }
            val pass = HolmWgpuNative.createFullscreenPass(surface, width, height)
            if (pass == null) {
                HolmWgpuNative.markPresentable(false)
                post {
                    setBackgroundColor(0xFF1E2A4A.toInt())
                    if (!_runtimeBlockedNotified) {
                        _runtimeBlockedNotified = true
                        fireError(HolmExecutor.ERROR_BLOCKED, HolmWgpuNative.blockedMessage())
                    }
                    if (!_readyFired) {
                        _readyFired = true
                        fireReady()
                    }
                }
                return@post
            }
            _fullscreenPass = pass
            applyRuntimeShaders(pass)
            pass.setPlaying(_playing)
            _runtimeLastFrameNs = 0L
            _runtimePerfWindowNs = 0L
            _runtimePerfFrames = 0
            // 首 tick 成功才 markPresentable（在 doFrame）
            scheduleRuntimePump()
        }
    }

    private fun postRuntime(block: (HolmFullscreenPass) -> Unit) {
        ensureRenderThread()
        _renderHandler.post {
            val pass = _fullscreenPass
            if (pass != null) {
                block(pass)
            }
        }
    }

    /** 对齐 H5：先卸上一档 custom，再装新；失败则 ClearTri，不残留旧特效。 */
    private fun applyRuntimeShaders(pass: HolmFullscreenPass) {
        val custom = _fragmentShader.trim()
        // 切换样本/轨：先停掉上一档
        pass.setCustomFs("")
        if (custom.isNotEmpty()) {
            if (!HolmShaderResolve.looksLikeWgslFragment(custom)) {
                // ADR 0015 removed: pass.setScene(_scene)
                post {
                    fireError(
                        "SHADER_CUSTOM",
                        "Runtime fragmentShader must be WGSL (non-WGSL custom ignored)",
                    )
                    fireShaderCompiled(false, 0f, 0f, HolmExecutor.WGPU)
                }
                return
            }
            val t0 = System.nanoTime()
            val ok = pass.setCustomFs(custom)
            val compileMs = (System.nanoTime() - t0) / 1_000_000f
            // 失败已 emit 进 pending：只 drain 一次，勿再读 lastError 双发
            val drained = flushRuntimeErrors(pass)
            if (!ok) {
                // native 已清屏停泵；宿主对齐，避免 Choreographer 继续空转 ClearTri
                pass.setPlaying(false)
                _playing = false
                if (drained == 0) {
                    post {
                        fireError("SHADER_CUSTOM", "Runtime setCustomFs failed")
                        fireShaderCompiled(false, 0f, compileMs, HolmExecutor.WGPU)
                    }
                } else {
                    post { fireShaderCompiled(false, 0f, compileMs, HolmExecutor.WGPU) }
                }
            } else {
                post { fireShaderCompiled(true, 0f, compileMs, HolmExecutor.WGPU) }
            }
        } else {
            // ADR 0015 removed: pass.setScene(_scene)
            // 空片元 ClearTri：ok=false，对齐 Lite 拒绝语义（审查 P2）
            post { fireShaderCompiled(false, 0f, 0f, HolmExecutor.WGPU) }
        }
    }

    /** @return 已投递的错误条数 */
    private fun flushRuntimeErrors(pass: HolmFullscreenPass): Int {
        val errs = pass.drainErrors()
        if (errs.isEmpty()) return 0
        post {
            for ((code, message) in errs) {
                fireError(code.ifBlank { "WGPU_VALIDATION" }, message)
            }
        }
        return errs.size
    }

    private fun scheduleRuntimePump() {
        if (_runtimePumpPosted) return
        if (!HolmExecutor.isWgpu(_executor) || !_playing) return
        val hasPass = _fullscreenPass != null || (_modelMode && _modelPass != null)
        if (!hasPass) return
        if (!_runtimeSurfaceValid.get()) return
        ensureRenderThread()
        val choreographer = _choreographer ?: Choreographer.getInstance().also { _choreographer = it }
        _runtimePumpPosted = true
        choreographer.postFrameCallback(_frameCallback)
    }

    /** 卸岛 quit 后再次挂载时重建渲染线程。 */
    private fun ensureRenderThread() {
        if (_renderThread.isAlive) return
        _renderThread = HandlerThread("kmp-wgpu-native").also { it.start() }
        _renderHandler = Handler(_renderThread.looper)
        _choreographer = null
        _renderHandler.post {
            _choreographer = Choreographer.getInstance()
        }
    }

    private fun stopRuntimePump() {
        val choreographer = _choreographer
        if (choreographer != null && _runtimePumpPosted) {
            choreographer.removeFrameCallback(_frameCallback)
        }
        _runtimePumpPosted = false
        _runtimeLastFrameNs = 0L
    }

    /**
     * ModelPass 实例级贴图 residency 作废。
     * gl↔wgpu / Surface 重建会 destroy→create；若仍命中旧 upload key，会跳过
     * setBaseColorRgba，新 Pass 停在白 1×1 → mode=0 采样成「纯色」。
     */
    private fun invalidateModelTexResidency() {
        _modelBaseColorUploadKey = Int.MIN_VALUE
        _modelLastWantTex = false
    }

    private fun destroyRuntimeSessionOnRenderThread() {
        stopRuntimePump()
        val pass = _fullscreenPass
        _fullscreenPass = null
        pass?.destroy()
        val model = _modelPass
        _modelPass = null
        model?.destroy()
        if (model != null) {
            invalidateModelTexResidency()
        }
    }

    private fun eagerDestroyRuntimeSession(waitMs: Long) {
        if (!_runtimeEagerDestroying.compareAndSet(false, true)) {
            return
        }
        try {
            _runtimeSurfaceValid.set(false)
            if (!_renderThread.isAlive) {
                _fullscreenPass = null
                _modelPass = null
                HolmWgpuNative.markPresentable(false)
                return
            }
            val latch = CountDownLatch(1)
            _renderHandler.post {
                try {
                    destroyRuntimeSessionOnRenderThread()
                    HolmWgpuNative.markPresentable(false)
                } finally {
                    latch.countDown()
                }
            }
            val finished = latch.await(waitMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                // 超时：挡住新 tick/create，再投一次幂等销毁（禁继续泵死 Surface）
                _runtimeSurfaceValid.set(false)
                _renderHandler.post {
                    destroyRuntimeSessionOnRenderThread()
                    HolmWgpuNative.markPresentable(false)
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            _runtimeEagerDestroying.set(false)
        }
    }

    private fun tickRuntimePerf(nowNs: Long) {
        if (_onPerf == null) return
        if (_runtimePerfWindowNs == 0L) {
            _runtimePerfWindowNs = nowNs
            _runtimePerfFrames = 0
            return
        }
        _runtimePerfFrames += 1
        val elapsed = nowNs - _runtimePerfWindowNs
        if (elapsed >= 1_000_000_000L) {
            val fps = _runtimePerfFrames * 1_000_000_000f / elapsed.toFloat()
            val frameMs = if (fps > 0.01f) 1000f / fps else 0f
            post { firePerf(fps, frameMs) }
            _runtimePerfWindowNs = nowNs
            _runtimePerfFrames = 0
        }
    }

    private fun fireReady() {
        val backend = when {
            _providerBlocked -> HolmExecutor.BACKEND_WGPU_BLOCKED
            _modelMode && HolmExecutor.isWgpu(_executor) ->
                _runtimeBackendId.ifEmpty {
                    if (HolmWgpuNative.isLibraryLoaded()) HolmExecutor.BACKEND_WGPU_M0
                    else HolmExecutor.BACKEND_WGPU_BLOCKED
                }
            _modelMode -> "gles2-model"
            HolmExecutor.isWgpu(_executor) && HolmWgpuNative.isAvailable() ->
                _runtimeBackendId.ifEmpty { HolmExecutor.BACKEND_WGPU_M0 }
            HolmExecutor.isWgpu(_executor) -> HolmExecutor.BACKEND_WGPU_BLOCKED
            else -> HolmExecutor.BACKEND_GLES2
        }
        val payload = JSONObject()
            .put("backend", backend)
            .put("quality", "auto")
            .put("scene", _scene)
            .put("executor", _executor)
        _onReady?.invoke(payload)
    }

    private fun fireError(code: String, message: String) {
        _pendingErrorCode = code
        _pendingErrorMessage = message
        val callback = _onError ?: return
        val payload = JSONObject()
            .put("code", code)
            .put("message", message)
        callback.invoke(payload)
    }

    private fun replayPendingError() {
        val code = _pendingErrorCode ?: return
        val message = _pendingErrorMessage ?: return
        val callback = _onError ?: return
        val payload = JSONObject()
            .put("code", code)
            .put("message", message)
        callback.invoke(payload)
    }

    private fun clearPendingError() {
        _pendingErrorCode = null
        _pendingErrorMessage = null
        _runtimeBlockedNotified = false
    }

    private fun firePerf(fps: Float, frameMs: Float) {
        val payload = JSONObject()
            .put("fps", fps.toDouble())
            .put("frameMs", frameMs.toDouble())
        _onPerf?.invoke(payload)
    }

    private fun fireShaderCompiled(ok: Boolean, wrapMs: Float, compileMs: Float, executor: String) {
        val payload = JSONObject()
            .put("ok", ok)
            .put("wrapMs", wrapMs.toDouble())
            .put("compileMs", compileMs.toDouble())
            .put("executor", executor)
        _onShaderCompiled?.invoke(payload)
    }

    companion object {
        const val VIEW_NAME: String = HolmSurfaceView.VIEW_NAME
        private const val UNLIMITED_SURFACE_FPS: Float = 120f
        private const val MAX_DT_SEC: Float = 0.05f
    }
}

private class HolmGlesRenderer : GLSurfaceView.Renderer {
    var onReady: (() -> Unit)? = null
    var onError: ((String, String) -> Unit)? = null
    var onPerf: ((Float, Float) -> Unit)? = null
    /** ok, wrapMs, compileMs — 调用方 post 到 UI 并填 executor=renderer-gl */
    var onShaderCompiled: ((Boolean, Float, Float) -> Unit)? = null

    private var _program: Int = 0
    private var _timeLoc: Int = -1
    private var _resolutionLoc: Int = -1
    private var _warpAmountLoc: Int = -1
    private var _scrollSpeedLoc: Int = -1
    private var _posLoc: Int = -1
    private var _animTimeSec: Float = 0f
    private var _lastFrameNs: Long = 0L
    private var _quad: FloatBuffer? = null
    private var _ready: Boolean = false
    private var _scene: String = ""
    private var _fragmentBody: String = ""
    private var _vertexSrc: String = ""
    private var _warpAmount: Float = HolmSurfaceAttr.DEFAULT_WARP_AMOUNT
    private var _scrollSpeed: Float = HolmSurfaceAttr.DEFAULT_SCROLL_SPEED
    private var _surfaceReady: Boolean = false
    private var _viewW: Int = 1
    private var _viewH: Int = 1
    private var _shaderFailed: Boolean = false
    private var _fpsWindowNs: Long = 0L
    private var _frameCount: Int = 0

    fun setScene(scene: String, fragmentBody: String = _fragmentBody, vertexSrc: String = _vertexSrc) {
        setShaders(scene, fragmentBody, vertexSrc)
    }

    fun setShaders(scene: String, fragmentBody: String, vertexSrc: String) {
        val same =
            scene == _scene &&
                fragmentBody == _fragmentBody &&
                vertexSrc == _vertexSrc &&
                _program != 0 &&
                !_shaderFailed
        if (same) return
        _scene = scene
        _fragmentBody = fragmentBody
        _vertexSrc = vertexSrc
        if (_surfaceReady) {
            rebuildProgram()
        }
    }

    /**
     * EGL / GLSurfaceView 上下文已丢或即将丢：作废 program 句柄，保留源码。
     * 可在 UI 线程调用（不碰 GLES）；下次 setShaders / onSurfaceCreated 必重编。
     */
    fun markContextLost() {
        _program = 0
        _surfaceReady = false
        _shaderFailed = false
        _ready = false
    }

    fun setWarpAmount(value: Float) {
        _warpAmount = value
    }

    fun setScrollSpeed(value: Float) {
        _scrollSpeed = value
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        _animTimeSec = 0f
        _lastFrameNs = 0L
        _surfaceReady = true
        ensureQuad()
        rebuildProgram()
        if (_program != 0 && !_ready) {
            _ready = true
            onReady?.invoke()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        _viewW = width.coerceAtLeast(1)
        _viewH = height.coerceAtLeast(1)
        GLES20.glViewport(0, 0, _viewW, _viewH)
    }

    override fun onDrawFrame(gl: GL10?) {
        if (_program == 0) {
            GLES20.glClearColor(0.02f, 0.05f, 0.28f, 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            return
        }
        val nowNs = System.nanoTime()
        if (_lastFrameNs == 0L) {
            _lastFrameNs = nowNs
        } else {
            val dtSec = ((nowNs - _lastFrameNs) / 1_000_000_000.0).toFloat()
            _animTimeSec += dtSec.coerceIn(0f, MAX_DT_SEC)
            _lastFrameNs = nowNs
        }
        GLES20.glClearColor(0.05f, 0.07f, 0.1f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        GLES20.glUseProgram(_program)
        if (_timeLoc >= 0) {
            GLES20.glUniform1f(_timeLoc, _animTimeSec)
        }
        if (_resolutionLoc >= 0) {
            GLES20.glUniform2f(_resolutionLoc, _viewW.toFloat(), _viewH.toFloat())
        }
        if (_warpAmountLoc >= 0) {
            GLES20.glUniform1f(_warpAmountLoc, _warpAmount)
        }
        if (_scrollSpeedLoc >= 0) {
            GLES20.glUniform1f(_scrollSpeedLoc, _scrollSpeed)
        }
        val buf = _quad ?: return
        buf.position(0)
        GLES20.glEnableVertexAttribArray(_posLoc)
        GLES20.glVertexAttribPointer(_posLoc, 2, GLES20.GL_FLOAT, false, 0, buf)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(_posLoc)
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

    fun release() {
        if (_program != 0) {
            GLES20.glDeleteProgram(_program)
            _program = 0
        }
        _surfaceReady = false
    }

    private fun ensureQuad() {
        if (_quad != null) return
        val verts = floatArrayOf(
            -1f, -1f,
            1f, -1f,
            -1f, 1f,
            1f, 1f,
        )
        _quad = ByteBuffer.allocateDirect(verts.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(verts)
        _quad?.position(0)
    }

    private fun dropLiteProgram() {
        if (_program != 0) {
            GLES20.glDeleteProgram(_program)
            _program = 0
        }
    }

    private fun rebuildProgram() {
        val vertSrc = HolmShaderResolve.vertex(_vertexSrc)
        val wrapT0 = System.nanoTime()
        val fragSrc = try {
            HolmShaderResolve.fragment(_scene, _fragmentBody)
        } catch (t: Throwable) {
            val wrapMs = (System.nanoTime() - wrapT0) / 1_000_000f
            _shaderFailed = true
            dropLiteProgram()
            onError?.invoke("SHADER_WRAP", t.message ?: "wrap failed")
            onShaderCompiled?.invoke(false, wrapMs, 0f)
            return
        }
        val wrapMs = (System.nanoTime() - wrapT0) / 1_000_000f
        val compileT0 = System.nanoTime()
        val vert = compile(GLES20.GL_VERTEX_SHADER, vertSrc)
        val frag = compile(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        if (vert == 0 || frag == 0) {
            val compileMs = (System.nanoTime() - compileT0) / 1_000_000f
            // 切换样本失败：卸掉上一档，深蓝清屏（勿继续播旧特效）
            _shaderFailed = true
            dropLiteProgram()
            onShaderCompiled?.invoke(false, wrapMs, compileMs)
            return
        }
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vert)
        GLES20.glAttachShader(program, frag)
        GLES20.glLinkProgram(program)
        val link = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) {
            val compileMs = (System.nanoTime() - compileT0) / 1_000_000f
            _shaderFailed = true
            onError?.invoke("SHADER_LINK", GLES20.glGetProgramInfoLog(program) ?: "link failed")
            GLES20.glDeleteProgram(program)
            dropLiteProgram()
            onShaderCompiled?.invoke(false, wrapMs, compileMs)
            return
        }
        val compileMs = (System.nanoTime() - compileT0) / 1_000_000f
        dropLiteProgram()
        _program = program
        _shaderFailed = false
        _posLoc = GLES20.glGetAttribLocation(_program, "a_position")
        _timeLoc = GLES20.glGetUniformLocation(_program, "u_time")
        _resolutionLoc = GLES20.glGetUniformLocation(_program, "u_resolution")
        _warpAmountLoc = GLES20.glGetUniformLocation(_program, "u_warpAmount")
        _scrollSpeedLoc = GLES20.glGetUniformLocation(_program, "u_scrollSpeed")
        onShaderCompiled?.invoke(true, wrapMs, compileMs)
    }

    private fun compile(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            onError?.invoke("SHADER_COMPILE", log ?: "compile failed")
            return 0
        }
        return shader
    }

    companion object {
        private const val MAX_DT_SEC: Float = 0.05f
    }
}

private fun Any.toBool(): Boolean = when (this) {
    is Boolean -> this
    is Number -> this.toInt() != 0
    is String -> this == "1" || this.equals("true", ignoreCase = true)
    else -> false
}

private fun Any.toHolmFloat(default: Float): Float = when (this) {
    is Number -> this.toFloat()
    is String -> this.toFloatOrNull() ?: default
    else -> default
}

private fun Any.toHolmInt(default: Int): Int = when (this) {
    is Number -> this.toInt()
    is String -> this.toIntOrNull() ?: default
    else -> default
}
