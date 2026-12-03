/**
 * @file holm_xc_plugin.cpp
 * @brief ADR 0010/0011/0019 · libholm_xc.so：XComponent OnFrame + Shader/Model 双轨
 * Present 经 KN holm_ohos_bridge_*（dlsym）；禁止直调 kmp_wgpu_*。
 * @date 2026-11-16
 * @author jlj
 */
#include "holm_xc_island.h"
#include "holm_ohos_bridge.h"

#include <ace/xcomponent/native_interface_xcomponent.h>
#include <hilog/log.h>
#include <napi/native_api.h>
#include <native_window/external_window.h>

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cmath>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

#undef LOG_DOMAIN
#undef LOG_TAG
#define LOG_DOMAIN 0x3200
#define LOG_TAG "HolmXc"

namespace {

constexpr const char *kExecutorWgpu = "renderer-wgpu";
constexpr const char *kExecutorGl = "renderer-gl";
constexpr const char *kBackendGles2Ohos = "gles2-ohos";
constexpr const char *kBackendGles2Model = "gles2-model";
constexpr const char *kContentModel = "model";
constexpr double kNsPerSec = 1e9;

HolmOhosBridgeApi g_bridgeApi {};
bool g_bridgeResolved = false;

bool EnsureBridgeResolved()
{
    if (g_bridgeResolved) {
        return true;
    }
    // libshared 可能晚于 XComponent 首帧；失败可重试（勿一次定终身）。
    g_bridgeResolved = HolmOhosBridgeResolve(&g_bridgeApi);
    return g_bridgeResolved;
}

const HolmOhosBridgeApi &Bridge()
{
    return g_bridgeApi;
}

bool NapiOk(napi_status status)
{
    return status == napi_ok;
}

bool ReadUtf8Arg(napi_env env, napi_value arg, std::string &out)
{
    out.clear();
    if (arg == nullptr) {
        return false;
    }
    napi_valuetype t = napi_undefined;
    if (!NapiOk(napi_typeof(env, arg, &t)) || t != napi_string) {
        return false;
    }
    size_t length = 0;
    if (!NapiOk(napi_get_value_string_utf8(env, arg, nullptr, 0, &length))) {
        return false;
    }
    std::vector<char> buf(length + 1, '\0');
    size_t written = 0;
    if (!NapiOk(napi_get_value_string_utf8(env, arg, buf.data(), buf.size(), &written))) {
        return false;
    }
    out.assign(buf.data(), written);
    return true;
}

bool LooksLikeWgsl(const std::string &src)
{
    return src.find("@fragment") != std::string::npos || src.find("fn fs_main") != std::string::npos;
}

std::string TrimCopy(const std::string &src)
{
    size_t start = 0;
    while (start < src.size() &&
           (src[start] == ' ' || src[start] == '\n' || src[start] == '\r' || src[start] == '\t')) {
        ++start;
    }
    size_t end = src.size();
    while (end > start &&
           (src[end - 1] == ' ' || src[end - 1] == '\n' || src[end - 1] == '\r' || src[end - 1] == '\t')) {
        --end;
    }
    return src.substr(start, end - start);
}

void RecomputeFrameInterval(HolmXcIsland &island)
{
    // 仅低档（Demo 的 30）软件掐帧；≥55 或 0（不限）交给 ExpectedRange + 面板 vsync。
    // 否则 maxFps=60 时 1/60 再掐会在 60Hz 抖动下隔帧丢弃 → 实测 ~30。
    if (island.maxFps > 0 && island.maxFps < 55) {
        island.minFrameIntervalSec = 1.0 / static_cast<double>(island.maxFps);
    } else {
        island.minFrameIntervalSec = 0.0;
    }
}

void ApplyExpectedFps(HolmXcIsland &island)
{
    if (island.component == nullptr) {
        return;
    }
    OH_NativeXComponent_ExpectedRateRange range {};
    if (island.maxFps <= 0) {
        // 对齐 Android unlimited → 峰值档提示（面板若仅 60Hz 仍停在 60）
        range.min = 0;
        range.max = 120;
        range.expected = 120;
    } else if (island.maxFps < 55) {
        // 低档：ExpectedRange 仍要密回调；真正限到 maxFps 靠软件间隔。
        // 若 expected=maxFps=30 再软件 1/30，会再次隔帧 → ~15。
        range.min = 1;
        range.max = 60;
        range.expected = 60;
    } else {
        // ≥55：勿把 expected 钉在 60。90Hz 面板上 expected=60 常被合成成 ~45。
        // 峰值档回调；业务真要软限走 maxFps<55 + minFrameInterval。
        range.min = 1;
        range.max = 120;
        range.expected = 120;
    }
    OH_NativeXComponent_SetExpectedFrameRateRange(island.component, &range);
}

void FireJsObject(napi_env env, napi_ref ref, napi_value payload)
{
    if (env == nullptr || ref == nullptr || payload == nullptr) {
        return;
    }
    napi_value cb = nullptr;
    if (!NapiOk(napi_get_reference_value(env, ref, &cb)) || cb == nullptr) {
        return;
    }
    napi_valuetype t = napi_undefined;
    if (!NapiOk(napi_typeof(env, cb, &t)) || t != napi_function) {
        return;
    }
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    napi_value result = nullptr;
    napi_call_function(env, undefined, cb, 1, &payload, &result);
}

void FireError(HolmXcIsland &island, const char *code, const char *message)
{
    OH_LOG_ERROR(LOG_APP, "FireError %{public}s: %{public}s", code != nullptr ? code : "",
                 message != nullptr ? message : "");
    if (island.deferJs) {
        island.pendingError = true;
        island.pendingErrCode = code != nullptr ? code : "";
        island.pendingErrMsg = message != nullptr ? message : "";
        return;
    }
    if (island.env == nullptr || island.onErrorRef == nullptr) {
        return;
    }
    napi_value obj = nullptr;
    if (!NapiOk(napi_create_object(island.env, &obj))) {
        return;
    }
    napi_value codeV = nullptr;
    napi_value msgV = nullptr;
    napi_create_string_utf8(island.env, code != nullptr ? code : "", NAPI_AUTO_LENGTH, &codeV);
    napi_create_string_utf8(island.env, message != nullptr ? message : "", NAPI_AUTO_LENGTH, &msgV);
    napi_set_named_property(island.env, obj, "code", codeV);
    napi_set_named_property(island.env, obj, "message", msgV);
    FireJsObject(island.env, island.onErrorRef, obj);
}

void FireReady(HolmXcIsland &island, const char *backend)
{
    if (island.deferJs) {
        island.pendingReady = true;
        island.pendingReadyBackend = backend != nullptr ? backend : "wgpu-m0";
        return;
    }
    if (island.env == nullptr || island.onReadyRef == nullptr) {
        return;
    }
    napi_value obj = nullptr;
    if (!NapiOk(napi_create_object(island.env, &obj))) {
        return;
    }
    napi_value backendV = nullptr;
    napi_value qualityV = nullptr;
    napi_create_string_utf8(island.env, backend != nullptr ? backend : "wgpu-m0", NAPI_AUTO_LENGTH, &backendV);
    napi_create_string_utf8(island.env, "auto", NAPI_AUTO_LENGTH, &qualityV);
    napi_set_named_property(island.env, obj, "backend", backendV);
    napi_set_named_property(island.env, obj, "quality", qualityV);
    FireJsObject(island.env, island.onReadyRef, obj);
}

void FirePerf(HolmXcIsland &island, double fps)
{
    if (island.env == nullptr || island.onPerfRef == nullptr) {
        return;
    }
    napi_value obj = nullptr;
    if (!NapiOk(napi_create_object(island.env, &obj))) {
        return;
    }
    napi_value fpsV = nullptr;
    napi_create_double(island.env, fps, &fpsV);
    napi_set_named_property(island.env, obj, "fps", fpsV);
    FireJsObject(island.env, island.onPerfRef, obj);
}

void FireShaderCompiled(HolmXcIsland &island, bool ok, double wrapMs, double compileMs,
                        const char *executor)
{
    if (island.deferJs) {
        island.pendingCompiled = true;
        island.pendingCompiledOk = ok;
        island.pendingWrapMs = wrapMs;
        island.pendingCompileMs = compileMs;
        island.pendingCompiledExec = executor != nullptr ? executor : "";
        return;
    }
    if (island.env == nullptr || island.onShaderCompiledRef == nullptr) {
        return;
    }
    napi_value obj = nullptr;
    if (!NapiOk(napi_create_object(island.env, &obj))) {
        return;
    }
    napi_value okV = nullptr;
    napi_value wrapV = nullptr;
    napi_value compileV = nullptr;
    napi_value execV = nullptr;
    napi_get_boolean(island.env, ok, &okV);
    napi_create_double(island.env, wrapMs, &wrapV);
    napi_create_double(island.env, compileMs, &compileV);
    napi_create_string_utf8(island.env, executor != nullptr ? executor : "", NAPI_AUTO_LENGTH, &execV);
    napi_set_named_property(island.env, obj, "ok", okV);
    napi_set_named_property(island.env, obj, "wrapMs", wrapV);
    napi_set_named_property(island.env, obj, "compileMs", compileV);
    napi_set_named_property(island.env, obj, "executor", execV);
    FireJsObject(island.env, island.onShaderCompiledRef, obj);
}

void FlushDeferredJs(HolmXcIsland &island)
{
    const bool ready = island.pendingReady;
    const std::string readyBackend = island.pendingReadyBackend;
    const bool err = island.pendingError;
    const std::string errCode = island.pendingErrCode;
    const std::string errMsg = island.pendingErrMsg;
    const bool compiled = island.pendingCompiled;
    const bool compiledOk = island.pendingCompiledOk;
    const double wrapMs = island.pendingWrapMs;
    const double compileMs = island.pendingCompileMs;
    const std::string compiledExec = island.pendingCompiledExec;
    island.pendingReady = false;
    island.pendingError = false;
    island.pendingCompiled = false;
    island.pendingReadyBackend.clear();
    island.pendingErrCode.clear();
    island.pendingErrMsg.clear();
    island.pendingCompiledExec.clear();
    island.deferJs = false;
    if (ready) {
        FireReady(island, readyBackend.c_str());
    }
    if (err) {
        FireError(island, errCode.c_str(), errMsg.c_str());
    }
    if (compiled) {
        FireShaderCompiled(island, compiledOk, wrapMs, compileMs, compiledExec.c_str());
    }
}

bool IsRuntime(const HolmXcIsland &island)
{
    return island.executor == kExecutorWgpu;
}

void DestroyRuntimeSession(HolmXcIsland &island)
{
    if (island.sessionHandle != 0) {
        if (EnsureBridgeResolved()) {
            Bridge().destroy(static_cast<int64_t>(island.sessionHandle));
        }
        island.sessionHandle = 0;
    }
}

void DestroyLite(HolmXcIsland &island)
{
    HolmXcLiteGlDestroy(island.liteGl);
}

void DestroyModelGpu(HolmXcIsland &island)
{
    // OnFrame 可能已放锁做 Tokyo 级上传；自旋等其结束（其会先清 flag 再抢锁）。
    while (__atomic_load_n(&island.modelHeavyWork, __ATOMIC_ACQUIRE)) {
        std::this_thread::yield();
    }
    if (island.modelHandle != 0) {
        if (EnsureBridgeResolved() && Bridge().destroyModel != nullptr) {
            Bridge().destroyModel(static_cast<int64_t>(island.modelHandle));
        }
        island.modelHandle = 0;
    }
    HolmXcModelGlDestroy(island.modelGl);
    island.modelMeshUploaded = false;
}

void DestroyModelSession(HolmXcIsland &island)
{
    DestroyModelGpu(island);
    if (island.modelSessionId != 0) {
        if (EnsureBridgeResolved() && Bridge().modelSessionDestroy != nullptr) {
            Bridge().modelSessionDestroy(island.modelSessionId);
        }
        island.modelSessionId = 0;
    }
}

bool IsModel(const HolmXcIsland &island)
{
    return island.contentKind == kContentModel;
}

void UnregisterFrame(HolmXcIsland &island)
{
    if (island.component != nullptr && island.frameRegistered) {
        OH_NativeXComponent_UnregisterOnFrameCallback(island.component);
        island.frameRegistered = false;
    }
    island.lastFrameTsNs = 0;
    island.lastDrawTsNs = 0;
    island.perfWindowTsNs = 0;
    island.perfFrames = 0;
}

void TeardownAllGpu(HolmXcIsland &island)
{
    UnregisterFrame(island);
    DestroyRuntimeSession(island);
    DestroyLite(island);
    DestroyModelSession(island);
    island.nativeWindow = nullptr;
}

void GetSurfaceSize(HolmXcIsland &island, void *window, uint32_t &outW, uint32_t &outH);
void EnsureFrameRegistered(HolmXcIsland &island);

/** CPU 侧 mesh/贴图快照；Bridge 拷贝须持 HolmXcMutex，GL 上传可放锁。 */
struct ModelMeshCpuPayload {
    std::vector<float> verts;
    std::vector<int32_t> indices;
    std::vector<uint8_t> rgba;
    int32_t outV = 0;
    int32_t outI = 0;
    float center3[3] = {0, 0, 0};
    float radius = 1.f;
    float color4[4] = {0.72f, 0.72f, 0.74f, 1.f};
    float yaw = 0.4f;
    float pitch = 0.3f;
    float light[5] = {0, 0.3f, 0.8f, 0.4f, 1.f};
    float material[2] = {0.f, 1.f};
    int32_t displayMode = 0;
    int32_t texW = 0;
    int32_t texH = 0;
    bool useTex = false;
};

/** 仅 Bridge/Kotlin；调用方必须持 HolmXcMutex。 */
bool FetchModelMeshCpu(HolmXcIsland &island, ModelMeshCpuPayload &out)
{
    if (!EnsureBridgeResolved() || Bridge().modelPeekMesh == nullptr || Bridge().modelCopyMesh == nullptr) {
        return false;
    }
    if (island.modelSessionId == 0) {
        return false;
    }
    int32_t vertFloats = 0;
    int32_t indexCount = 0;
    Bridge().modelPeekMesh(island.modelSessionId, &vertFloats, &indexCount);
    if (vertFloats < 6 || indexCount < 3) {
        return false;
    }
    out.verts.assign(static_cast<size_t>(vertFloats), 0.f);
    out.indices.assign(static_cast<size_t>(indexCount), 0);
    out.outV = 0;
    out.outI = 0;
    const int rc = Bridge().modelCopyMesh(island.modelSessionId, out.verts.data(), vertFloats, out.indices.data(),
                                          indexCount, &out.outV, &out.outI, out.center3, &out.radius, out.color4,
                                          &out.yaw, &out.pitch);
    if (rc != 1) {
        return false;
    }
    if (Bridge().modelFillLight != nullptr) {
        Bridge().modelFillLight(island.modelSessionId, out.light);
    }
    if (Bridge().modelFillMaterial != nullptr) {
        Bridge().modelFillMaterial(island.modelSessionId, out.material);
    }
    out.displayMode = 0;
    if (Bridge().modelDisplayMode != nullptr) {
        out.displayMode = Bridge().modelDisplayMode(island.modelSessionId);
        if (out.displayMode < 0) {
            out.displayMode = 0;
        }
        if (out.displayMode > 2) {
            out.displayMode = 2;
        }
    }
    out.useTex = false;
    out.rgba.clear();
    out.texW = 0;
    out.texH = 0;
    if (Bridge().modelPeekBaseColor != nullptr && Bridge().modelCopyBaseColor != nullptr) {
        int32_t tw = 0;
        int32_t th = 0;
        int32_t tBytes = 0;
        int32_t useTex = 0;
        Bridge().modelPeekBaseColor(island.modelSessionId, &tw, &th, &tBytes, &useTex);
        if (useTex != 0 && tw > 0 && th > 0 && tBytes >= tw * th * 4) {
            out.rgba.assign(static_cast<size_t>(tBytes), 0);
            int32_t outW = 0;
            int32_t outH = 0;
            const int trc =
                Bridge().modelCopyBaseColor(island.modelSessionId, out.rgba.data(), tBytes, &outW, &outH);
            if (trc == 1 && outW > 0 && outH > 0) {
                out.useTex = true;
                out.texW = outW;
                out.texH = outH;
            }
        }
    }
    return true;
}

/** 纯 GLES；可在放掉 HolmXcMutex 后调用（须 modelHeavyWork 与 Destroy 握手）。 */
void ApplyModelMeshToGles(HolmXcIsland &island, const ModelMeshCpuPayload &payload)
{
    if (!island.modelGl.ready) {
        return;
    }
    HolmXcModelGlSetMeshes(island.modelGl, payload.verts.data(), payload.outV, payload.indices.data(), payload.outI,
                           payload.center3[0], payload.center3[1], payload.center3[2], payload.radius,
                           payload.color4[0], payload.color4[1], payload.color4[2], payload.color4[3]);
    HolmXcModelGlSetOrbit(island.modelGl, payload.yaw, payload.pitch, true);
    HolmXcModelGlSetLit(island.modelGl, payload.light[0] > 0.5f, payload.light[1], payload.light[2], payload.light[3],
                        payload.light[4]);
    HolmXcModelGlSetMaterial(island.modelGl, payload.material[0], payload.material[1]);
    HolmXcModelGlSetDisplayMode(island.modelGl, payload.displayMode);
    // 有图则常驻灌入；无图勿 clear（solid/wire 热切保留 GPU 贴图，采样看 displayMode）
    if (payload.texW > 0 && payload.texH > 0 && !payload.rgba.empty()) {
        HolmXcModelGlSetBaseColor(island.modelGl, payload.rgba.data(), payload.texW, payload.texH);
    }
}

/** 兼容旧调用：锁内 Fetch + Apply（短路径 / StartModel）。 */
void PullModelMeshToGles(HolmXcIsland &island)
{
    if (!island.modelGl.ready) {
        return;
    }
    ModelMeshCpuPayload payload;
    if (!FetchModelMeshCpu(island, payload)) {
        return;
    }
    ApplyModelMeshToGles(island, payload);
}

bool ModelGpuReady(const HolmXcIsland &island)
{
    return island.modelHandle != 0 || island.modelGl.ready;
}

/**
 * attach 已发出；异步 parse 完成后建 GPU / FireReady；加载中不报错。
 * @param frameLock OnFrame 传入时可对纯 GL 段放锁；nullptr 则全程持锁（NAPI/Surface 路径）。
 */
void TryCompleteModelPresent(HolmXcIsland &island, void *window, std::unique_lock<std::mutex> *frameLock)
{
    if (window == nullptr || island.modelSessionId == 0 || !EnsureBridgeResolved()) {
        return;
    }
    if (ModelGpuReady(island)) {
        return;
    }
    const bool ready =
        Bridge().modelIsReady != nullptr && Bridge().modelIsReady(island.modelSessionId) != 0;
    if (!ready) {
        char codeBuf[64] = {0};
        if (Bridge().modelLastErrorCode != nullptr) {
            Bridge().modelLastErrorCode(island.modelSessionId, codeBuf, static_cast<int32_t>(sizeof(codeBuf)));
        }
        if (codeBuf[0] != '\0') {
            char msgBuf[512] = {0};
            if (Bridge().modelLastErrorMessage != nullptr) {
                Bridge().modelLastErrorMessage(island.modelSessionId, msgBuf, static_cast<int32_t>(sizeof(msgBuf)));
            }
            if (!island.blockedNotified) {
                island.blockedNotified = true;
                FireError(island, codeBuf, msgBuf[0] ? msgBuf : "model attach failed");
            }
        }
        return;
    }

    uint32_t w = 1;
    uint32_t h = 1;
    GetSurfaceSize(island, window, w, h);
    if (IsRuntime(island)) {
        if (Bridge().createModel == nullptr) {
            FireError(island, "BLOCKED", "create_model unresolved");
            return;
        }
        const int64_t handle = Bridge().createModel(window, static_cast<int32_t>(w), static_cast<int32_t>(h));
        if (handle == 0) {
            char errBuf[512] = {0};
            if (Bridge().lastCreateError != nullptr) {
                Bridge().lastCreateError(errBuf, static_cast<int32_t>(sizeof(errBuf)));
            }
            FireError(island, "BLOCKED", errBuf[0] ? errBuf : "ModelPass create failed");
            island.blockedNotified = true;
            return;
        }
        island.modelHandle = static_cast<uint64_t>(handle);
        if (Bridge().uploadModelMeshes != nullptr) {
            // 仅成功灌 pending 才置位；失败保持 false，OnFrame 继续重试
            if (Bridge().uploadModelMeshes(handle, island.modelSessionId) == 1) {
                island.modelMeshUploaded = true;
            }
        }
        char backend[64] = {0};
        if (Bridge().backendIdModel != nullptr) {
            Bridge().backendIdModel(handle, backend, static_cast<int32_t>(sizeof(backend)));
        }
        if (!island.readyFired) {
            island.readyFired = true;
            island.blockedNotified = false;
            FireReady(island, backend[0] ? backend : "wgpu-m0");
        }
    } else {
        // Bridge Fetch 持锁；EGL create + glBufferData/Tex 可放锁
        ModelMeshCpuPayload payload;
        const bool haveMesh = FetchModelMeshCpu(island, payload);
        std::string errCode;
        std::string errMsg;
        auto createAndApply = [&]() {
            if (!HolmXcModelGlCreate(island.modelGl, window, w, h, &errCode, &errMsg)) {
                return false;
            }
            if (haveMesh) {
                ApplyModelMeshToGles(island, payload);
            }
            return true;
        };
        bool ok = false;
        if (frameLock != nullptr && frameLock->owns_lock()) {
            __atomic_store_n(&island.modelHeavyWork, true, __ATOMIC_RELEASE);
            frameLock->unlock();
            ok = createAndApply();
            __atomic_store_n(&island.modelHeavyWork, false, __ATOMIC_RELEASE);
            frameLock->lock();
        } else {
            ok = createAndApply();
        }
        if (!ok) {
            FireError(island, errCode.empty() ? "NO_GLES" : errCode.c_str(),
                      errMsg.empty() ? "Model GLES create failed" : errMsg.c_str());
            return;
        }
        if (!island.readyFired) {
            island.readyFired = true;
            island.blockedNotified = false;
            FireReady(island, kBackendGles2Model);
        }
    }
}

void StartModelIfNeeded(HolmXcIsland &island, void *window)
{
    if (window == nullptr) {
        FireError(island, "BLOCKED", "OHNativeWindow null");
        return;
    }
    if (!EnsureBridgeResolved() || Bridge().modelSessionCreate == nullptr) {
        FireError(island, "BLOCKED", "holm_ohos_model_* unresolved");
        island.blockedNotified = true;
        return;
    }
    DestroyRuntimeSession(island);
    DestroyLite(island);
    DestroyModelGpu(island);

    if (island.modelSessionId == 0) {
        island.modelSessionId = Bridge().modelSessionCreate();
    }
    if (island.modelSessionId == 0) {
        FireError(island, "MODEL_LOAD", "model session create failed");
        return;
    }
    if (Bridge().modelAttach != nullptr) {
        Bridge().modelAttach(island.modelSessionId, island.contentId.c_str(), island.executor.c_str());
    }
    EnsureFrameRegistered(island);
    TryCompleteModelPresent(island, window, nullptr);
}

float NormalizeRenderScale(float value)
{
    if (!(value > 0.0f) || !std::isfinite(value)) {
        return 1.0f;
    }
    if (value > 1.0f) {
        return 1.0f;
    }
    return value;
}

void GetSurfaceSize(HolmXcIsland &island, void *window, uint32_t &outW, uint32_t &outH)
{
    uint64_t width = 1;
    uint64_t height = 1;
    if (island.component != nullptr && window != nullptr) {
        OH_NativeXComponent_GetXComponentSize(island.component, window, &width, &height);
    }
    const uint32_t baseW = static_cast<uint32_t>(std::max<uint64_t>(1, width));
    const uint32_t baseH = static_cast<uint32_t>(std::max<uint64_t>(1, height));
    const float scale = NormalizeRenderScale(island.renderScale);
    outW = static_cast<uint32_t>(std::max(1.0f, std::floor(static_cast<float>(baseW) * scale)));
    outH = static_cast<uint32_t>(std::max(1.0f, std::floor(static_cast<float>(baseH) * scale)));

    // 真降采样：缩 NativeWindow 缓冲；失败仍用逻辑尺寸喂 Lite/Runtime
    if (window != nullptr) {
        auto *nw = reinterpret_cast<OHNativeWindow *>(window);
        const int32_t code = OH_NativeWindow_NativeWindowHandleOpt(
            nw, SET_BUFFER_GEOMETRY, static_cast<int32_t>(outW), static_cast<int32_t>(outH));
        if (code != 0) {
            OH_LOG_WARN(LOG_APP,
                "SET_BUFFER_GEOMETRY %{public}ux%{public}u failed code=%{public}d; use logical size",
                outW, outH, code);
        }
    }
}

void ApplyDrawSizeNow(HolmXcIsland &island)
{
    if (island.nativeWindow == nullptr) {
        return;
    }
    uint32_t w = 1;
    uint32_t h = 1;
    GetSurfaceSize(island, island.nativeWindow, w, h);
    if (IsRuntime(island)) {
        if (island.sessionHandle != 0 && EnsureBridgeResolved()) {
            Bridge().resize(static_cast<int64_t>(island.sessionHandle), static_cast<int32_t>(w),
                static_cast<int32_t>(h));
        }
        return;
    }
    if (!island.liteGl.ready) {
        return;
    }
    std::string errCode;
    std::string errMsg;
    if (!HolmXcLiteGlResize(island.liteGl, w, h, &errCode, &errMsg)) {
        FireError(island, errCode.c_str(), errMsg.c_str());
    }
}

void ApplyRuntimeShaders(HolmXcIsland &island)
{
    if (island.sessionHandle == 0 || !EnsureBridgeResolved()) {
        return;
    }
    const int64_t handle = static_cast<int64_t>(island.sessionHandle);
    std::string trimmed = TrimCopy(island.fragmentShader);
    if (trimmed.empty()) {
        Bridge().setCustomFs(handle, "");
        if (!island.scene.empty()) {
            if (Bridge().setScene) {
                Bridge().setScene(handle, island.scene.c_str());
            }
        }
        // 空片元 ClearTri：ok=false，对齐 Lite 拒绝语义（审查 P2）
        FireShaderCompiled(island, false, 0.0, 0.0, kExecutorWgpu);
        return;
    }
    if (!LooksLikeWgsl(trimmed)) {
        FireShaderCompiled(island, false, 0.0, 0.0, kExecutorWgpu);
        return;
    }
    using Clock = std::chrono::steady_clock;
    auto t0 = Clock::now();
    int ok = Bridge().setCustomFs(handle, trimmed.c_str());
    double compileMs = std::chrono::duration<double, std::milli>(Clock::now() - t0).count();
    if (ok == 0) {
        char codeBuf[64] = {0};
        char msgBuf[512] = {0};
        Bridge().lastErrorCode(handle, codeBuf, static_cast<int32_t>(sizeof(codeBuf)));
        Bridge().lastErrorMessage(handle, msgBuf, static_cast<int32_t>(sizeof(msgBuf)));
        const char *code = codeBuf[0] ? codeBuf : "SHADER_CUSTOM";
        const char *msg = msgBuf[0] ? msgBuf : "Runtime setCustomFs failed";
        FireError(island, code, msg);
        FireShaderCompiled(island, false, 0.0, compileMs, kExecutorWgpu);
    } else {
        FireShaderCompiled(island, true, 0.0, compileMs, kExecutorWgpu);
    }
}

/**
 * @param reportDialectError true=显式 setFragmentShader 时对 WGSL 报 SHADER_DIALECT；
 *        false=切轨途中暂存 WGSL 不报错（等 Compose 换成 LITE_BODY）。
 */
bool ApplyLiteShaders(HolmXcIsland &island, bool reportDialectError)
{
    if (!island.liteGl.ready) {
        // Surface 未就绪也结束本次尝试，避免业务干等（审查 P2）
        FireShaderCompiled(island, false, 0.0, 0.0, kExecutorGl);
        return false;
    }
    std::string trimmed = TrimCopy(island.fragmentShader);
    if (trimmed.empty()) {
        // 首包未到：不抢报；已 onReady 后被清空才 FRAGMENT_REQUIRED（对齐 iOS）
        if (island.readyFired) {
            FireError(island, "FRAGMENT_REQUIRED", "fragmentShader required (Shadertoy body)");
            FireShaderCompiled(island, false, 0.0, 0.0, kExecutorGl);
        }
        return false;
    }
    if (LooksLikeWgsl(trimmed)) {
        if (reportDialectError) {
            FireError(island, "SHADER_DIALECT",
                      "Lite fragmentShader must be GLSL Shadertoy body (WGSL ignored)");
            FireShaderCompiled(island, false, 0.0, 0.0, kExecutorGl);
        }
        // 切轨暂态仍持 WGSL：不报 compile fail，等 Compose 换成 LITE_BODY
        return false;
    }
    std::string errCode;
    std::string errMsg;
    double wrapMs = 0.0;
    double compileMs = 0.0;
    if (!HolmXcLiteGlSetFragmentBody(island.liteGl, trimmed, &errCode, &errMsg, &wrapMs, &compileMs)) {
        FireError(island, errCode.c_str(), errMsg.c_str());
        FireShaderCompiled(island, false, wrapMs, compileMs, kExecutorGl);
        return false;
    }
    FireShaderCompiled(island, true, wrapMs, compileMs, kExecutorGl);
    return true;
}

void NotePerf(HolmXcIsland &island, uint64_t timestamp)
{
    island.perfFrames += 1;
    if (island.perfWindowTsNs == 0) {
        island.perfWindowTsNs = timestamp;
        return;
    }
    double windowSec = static_cast<double>(timestamp - island.perfWindowTsNs) / kNsPerSec;
    if (windowSec >= 1.0) {
        double fps = static_cast<double>(island.perfFrames) / windowSec;
        FirePerf(island, fps);
        island.perfFrames = 0;
        island.perfWindowTsNs = timestamp;
    }
}

void StartLiteIfNeeded(HolmXcIsland &island, void *window);

void OnFramePump(OH_NativeXComponent *component, uint64_t timestamp, uint64_t /*targetTimestamp*/)
{
    char idBuf[OH_XCOMPONENT_ID_LEN_MAX + 1] = {0};
    uint64_t idSize = OH_XCOMPONENT_ID_LEN_MAX + 1;
    if (OH_NativeXComponent_GetXComponentId(component, idBuf, &idSize) != OH_NATIVEXCOMPONENT_RESULT_SUCCESS) {
        return;
    }
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    auto &map = HolmXcIslands();
    auto it = map.find(idBuf);
    if (it == map.end()) {
        return;
    }
    HolmXcIsland &island = it->second;
    if (!island.playing) {
        return;
    }

    double dt = 1.0 / 60.0;
    if (island.lastFrameTsNs != 0 && timestamp > island.lastFrameTsNs) {
        dt = static_cast<double>(timestamp - island.lastFrameTsNs) / kNsPerSec;
    }
    island.lastFrameTsNs = timestamp;
    if (island.minFrameIntervalSec > 0.0 && island.lastDrawTsNs != 0) {
        double sinceDraw = static_cast<double>(timestamp - island.lastDrawTsNs) / kNsPerSec;
        // 1ms 容差：避免与 vsync 时间戳贴边时隔帧丢一半
        if (sinceDraw + 0.001 < island.minFrameIntervalSec) {
            return;
        }
    }

    if (IsModel(island)) {
        const std::string xcId = idBuf;
        auto refindIsland = [&]() -> HolmXcIsland * {
            auto found = map.find(xcId);
            if (found == map.end()) {
                return nullptr;
            }
            return &found->second;
        };
        // 仅纯 GL 放锁；Bridge/Kotlin 必须持 HolmXcMutex（放锁调 Bridge 会竞态崩）。
        auto runGlHeavy = [&](HolmXcIsland &target, auto &&work) {
            __atomic_store_n(&target.modelHeavyWork, true, __ATOMIC_RELEASE);
            lock.unlock();
            work(target);
            __atomic_store_n(&target.modelHeavyWork, false, __ATOMIC_RELEASE);
            lock.lock();
        };

        if (!ModelGpuReady(island) && island.nativeWindow != nullptr) {
            island.deferJs = true;
            TryCompleteModelPresent(island, island.nativeWindow, &lock);
            HolmXcIsland *alive = refindIsland();
            if (alive == nullptr) {
                return;
            }
            if (!ModelGpuReady(*alive)) {
                lock.unlock();
                FlushDeferredJs(*alive);
                return;
            }
            lock.unlock();
            FlushDeferredJs(*alive);
            lock.lock();
            alive = refindIsland();
            if (alive == nullptr) {
                return;
            }
        }
        HolmXcIsland *cur = refindIsland();
        if (cur == nullptr) {
            return;
        }
        if (IsRuntime(*cur)) {
            if (cur->modelHandle == 0 || cur->modelSessionId == 0 || !EnsureBridgeResolved() ||
                Bridge().tickModelFrame == nullptr) {
                return;
            }
            // PendingOnly：upload==1 才置位；换模后 flag 已清，parse 未完返回 0 则下帧再试
            if (!cur->modelMeshUploaded && Bridge().uploadModelMeshes != nullptr) {
                if (Bridge().uploadModelMeshes(static_cast<int64_t>(cur->modelHandle), cur->modelSessionId) == 1) {
                    cur->modelMeshUploaded = true;
                }
            }
            uint32_t bw = 1;
            uint32_t bh = 1;
            GetSurfaceSize(*cur, cur->nativeWindow, bw, bh);
            const float aspectWgpu =
                static_cast<float>(bw) / static_cast<float>(std::max(1u, bh));
            if (Bridge().tickModelFrame(static_cast<int64_t>(cur->modelHandle), cur->modelSessionId, aspectWgpu,
                                        static_cast<float>(dt), cur->playing ? 1 : 0) == 0) {
                if (!cur->blockedNotified) {
                    cur->blockedNotified = true;
                    char codeBuf[64] = {0};
                    char msgBuf[512] = {0};
                    if (Bridge().lastErrorCodeModel != nullptr) {
                        Bridge().lastErrorCodeModel(static_cast<int64_t>(cur->modelHandle), codeBuf,
                                                    static_cast<int32_t>(sizeof(codeBuf)));
                    }
                    if (Bridge().lastErrorMessageModel != nullptr) {
                        Bridge().lastErrorMessageModel(static_cast<int64_t>(cur->modelHandle), msgBuf,
                                                       static_cast<int32_t>(sizeof(msgBuf)));
                    }
                    FireError(*cur, codeBuf[0] ? codeBuf : "TICK",
                              msgBuf[0] ? msgBuf : "ModelPass tick failed");
                }
                return;
            }
        } else {
            if (!cur->modelGl.ready) {
                return;
            }
            ModelMeshCpuPayload payload;
            const bool hasPending = FetchModelMeshCpu(*cur, payload);
            if (hasPending) {
                runGlHeavy(*cur, [&payload](HolmXcIsland &isle) { ApplyModelMeshToGles(isle, payload); });
                cur = refindIsland();
                if (cur == nullptr) {
                    return;
                }
            }
            if (Bridge().modelFillLight != nullptr && cur->modelSessionId != 0) {
                float light[5] = {0, 0.3f, 0.8f, 0.4f, 1.f};
                Bridge().modelFillLight(cur->modelSessionId, light);
                HolmXcModelGlSetLit(cur->modelGl, light[0] > 0.5f, light[1], light[2], light[3], light[4]);
            }
            if (Bridge().modelFillMaterial != nullptr && cur->modelSessionId != 0) {
                float mr[2] = {0.f, 1.f};
                Bridge().modelFillMaterial(cur->modelSessionId, mr);
                HolmXcModelGlSetMaterial(cur->modelGl, mr[0], mr[1]);
            }
            if (Bridge().modelDisplayMode != nullptr && cur->modelSessionId != 0) {
                HolmXcModelGlSetDisplayMode(cur->modelGl, Bridge().modelDisplayMode(cur->modelSessionId));
            }
            const float aspect = static_cast<float>(cur->modelGl.viewW) /
                                 static_cast<float>(std::max(1, cur->modelGl.viewH));
            HolmXcModelGlDrawFrame(cur->modelGl, aspect);
        }
    } else if (IsRuntime(island)) {
        if (island.sessionHandle == 0 || !EnsureBridgeResolved()) {
            return;
        }
        const int64_t handle = static_cast<int64_t>(island.sessionHandle);
        if (Bridge().tick(handle, static_cast<float>(dt)) == 0) {
            if (!island.blockedNotified) {
                island.blockedNotified = true;
                char codeBuf[64] = {0};
                char msgBuf[512] = {0};
                Bridge().lastErrorCode(handle, codeBuf, static_cast<int32_t>(sizeof(codeBuf)));
                Bridge().lastErrorMessage(handle, msgBuf, static_cast<int32_t>(sizeof(msgBuf)));
                const char *code = codeBuf[0] ? codeBuf : "TICK";
                const char *msg = msgBuf[0] ? msgBuf : "kmp_wgpu tick failed";
                FireError(island, code, msg);
            }
            return;
        }
    } else {
        if (!island.liteGl.ready) {
            if (island.liteStartDeferFrames > 0) {
                island.liteStartDeferFrames -= 1;
                if (island.liteStartDeferFrames == 0 && island.nativeWindow != nullptr) {
                    island.deferJs = true;
                    StartLiteIfNeeded(island, island.nativeWindow);
                    lock.unlock();
                    FlushDeferredJs(island);
                }
            }
            return;
        }
        HolmXcLiteGlDrawFrame(island.liteGl, static_cast<float>(dt));
    }

    island.lastDrawTsNs = timestamp;
    NotePerf(island, timestamp);
}
void EnsureFrameRegistered(HolmXcIsland &island)
{
    if (island.component == nullptr || island.frameRegistered) {
        return;
    }
    OH_NativeXComponent_RegisterOnFrameCallback(island.component, OnFramePump);
    island.frameRegistered = true;
    ApplyExpectedFps(island);
}

void StartRuntimeIfNeeded(HolmXcIsland &island, void *window);

void StartLiteIfNeeded(HolmXcIsland &island, void *window)
{
    if (window == nullptr) {
        FireError(island, "BLOCKED", "OHNativeWindow null");
        return;
    }
    if (!EnsureBridgeResolved()) {
        FireError(island, "BLOCKED",
            "holm_ohos_bridge unresolved (libshared not loaded / missing @CName). No silent GLES stand-in.");
        island.blockedNotified = true;
        return;
    }
    {
        char errBuf[512] = {0};
        if (Bridge().requireProvider(kExecutorGl, errBuf, static_cast<int>(sizeof(errBuf))) != 0) {
            const char *msg = errBuf[0] ? errBuf : "HolmProvider missing for renderer-gl";
            FireError(island, "BLOCKED", msg);
            island.blockedNotified = true;
            return;
        }
    }
    island.nativeWindow = window;

    // 刚拆 Runtime：先放窗，推迟几帧再建 EGL（避免 MakeCurrent 空壳）
    if (island.sessionHandle != 0) {
        UnregisterFrame(island);
        DestroyRuntimeSession(island);
        {
            EGLDisplay d = eglGetDisplay(EGL_DEFAULT_DISPLAY);
            if (d != EGL_NO_DISPLAY) {
                eglMakeCurrent(d, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            }
            eglReleaseThread();
        }
        island.liteStartDeferFrames = 5;
        EnsureFrameRegistered(island);
        return;
    }
    island.liteStartDeferFrames = 0;

    uint32_t w = 1;
    uint32_t h = 1;
    GetSurfaceSize(island, window, w, h);

    if (island.liteGl.ready && island.liteGl.nativeWindow == window) {
        std::string errCode;
        std::string errMsg;
        HolmXcLiteGlResize(island.liteGl, w, h, &errCode, &errMsg);
        ApplyLiteShaders(island, false);
        if (!LooksLikeWgsl(TrimCopy(island.fragmentShader))) {
            ApplyLiteShaders(island, true);
        }
        EnsureFrameRegistered(island);
        if (!island.readyFired) {
            island.readyFired = true;
            island.blockedNotified = false;
            FireReady(island, kBackendGles2Ohos);
        }
        return;
    }

    DestroyLite(island);
    std::string errCode;
    std::string errMsg;
    if (!HolmXcLiteGlCreate(island.liteGl, window, w, h, &errCode, &errMsg)) {
        // 再试一次：部分机型上 wgpu 拆 session 后首帧仍占窗
        eglReleaseThread();
        errCode.clear();
        errMsg.clear();
        if (!HolmXcLiteGlCreate(island.liteGl, window, w, h, &errCode, &errMsg)) {
            FireError(island, errCode.c_str(), errMsg.c_str());
            island.blockedNotified = true;
            return;
        }
    }
    if (!ApplyLiteShaders(island, false)) {
        // 仍可深蓝清屏；不拆 EGL，便于后续补 fragmentShader / 切轨方言暂态
    }
    if (!LooksLikeWgsl(TrimCopy(island.fragmentShader))) {
        ApplyLiteShaders(island, true);
    }
    EnsureFrameRegistered(island);
    if (!island.readyFired) {
        island.readyFired = true;
        island.blockedNotified = false;
        FireReady(island, kBackendGles2Ohos);
    }
}
void StartRuntimeIfNeeded(HolmXcIsland &island, void *window)
{
    DestroyLite(island);
    if (window == nullptr) {
        FireError(island, "BLOCKED", "OHNativeWindow null");
        return;
    }
    if (island.sessionHandle != 0) {
        return;
    }
    if (!EnsureBridgeResolved()) {
        FireError(island, "BLOCKED",
            "holm_ohos_bridge unresolved (libshared not loaded / missing @CName). No silent GLES stand-in.");
        island.blockedNotified = true;
        return;
    }
    {
        char errBuf[512] = {0};
        if (Bridge().requireProvider(kExecutorWgpu, errBuf, static_cast<int>(sizeof(errBuf))) != 0) {
            const char *msg = errBuf[0] ? errBuf : "HolmProvider missing for renderer-wgpu";
            FireError(island, "BLOCKED", msg);
            island.blockedNotified = true;
            return;
        }
    }
    if (Bridge().hasWgpu() == 0) {
        FireError(island, "BLOCKED", "kmp_wgpu has_wgpu=0. No silent GLES stand-in.");
        island.blockedNotified = true;
        return;
    }

    uint32_t w = 1;
    uint32_t h = 1;
    GetSurfaceSize(island, window, w, h);

    int64_t handle = Bridge().create(window, static_cast<int32_t>(w), static_cast<int32_t>(h));
    if (handle == 0) {
        char createErr[512] = {0};
        Bridge().lastCreateError(createErr, static_cast<int32_t>(sizeof(createErr)));
        const char *msg = createErr[0]
            ? createErr
            : "holm_ohos_bridge_create failed. No silent GLES stand-in.";
        OH_LOG_ERROR(LOG_APP, "create_ohos via bridge failed: %{public}s", msg);
        FireError(island, "BLOCKED", msg);
        island.blockedNotified = true;
        return;
    }
    island.sessionHandle = static_cast<uint64_t>(handle);
    island.nativeWindow = window;
    Bridge().setPlaying(handle, island.playing ? 1 : 0);
    ApplyRuntimeShaders(island);

    char backendBuf[64] = {0};
    Bridge().backendId(handle, backendBuf, static_cast<int32_t>(sizeof(backendBuf)));
    const char *backend = backendBuf[0] != '\0' ? backendBuf : "wgpu-m0";

    if (Bridge().tick(handle, 1.f / 60.f) == 0) {
        char codeBuf[64] = {0};
        char msgBuf[512] = {0};
        Bridge().lastErrorCode(handle, codeBuf, static_cast<int32_t>(sizeof(codeBuf)));
        Bridge().lastErrorMessage(handle, msgBuf, static_cast<int32_t>(sizeof(msgBuf)));
        const char *code = codeBuf[0] ? codeBuf : "TICK";
        const char *msg = msgBuf[0]
            ? msgBuf
            : "kmp_wgpu tick failed after create. No silent GLES stand-in.";
        DestroyRuntimeSession(island);
        FireError(island, code, msg);
        island.blockedNotified = true;
        return;
    }

    EnsureFrameRegistered(island);
    if (!island.readyFired) {
        island.readyFired = true;
        island.blockedNotified = false;
        FireReady(island, backend);
    }
}

void StartExecutorIfNeeded(HolmXcIsland &island, void *window)
{
    if (IsModel(island)) {
        StartModelIfNeeded(island, window);
    } else if (IsRuntime(island)) {
        StartRuntimeIfNeeded(island, window);
    } else {
        StartLiteIfNeeded(island, window);
    }
}

std::string ReadXcId(OH_NativeXComponent *component)
{
    char idBuf[OH_XCOMPONENT_ID_LEN_MAX + 1] = {0};
    uint64_t idSize = OH_XCOMPONENT_ID_LEN_MAX + 1;
    if (OH_NativeXComponent_GetXComponentId(component, idBuf, &idSize) != OH_NATIVEXCOMPONENT_RESULT_SUCCESS) {
        return {};
    }
    return std::string(idBuf);
}

void OnSurfaceCreated(OH_NativeXComponent *component, void *window)
{
    std::string id = ReadXcId(component);
    if (id.empty()) {
        OH_LOG_ERROR(LOG_APP, "OnSurfaceCreated: empty id");
        return;
    }
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    HolmXcIsland &island = HolmXcEnsure(id);
    island.component = component;
    // 先存 window：Runtime create 失败时也要保留，否则切 Lite 会 OHNativeWindow null
    island.nativeWindow = window;
    RecomputeFrameInterval(island);
    island.deferJs = true;
    StartExecutorIfNeeded(island, window);
    lock.unlock();
    FlushDeferredJs(island);
}

void OnSurfaceChanged(OH_NativeXComponent *component, void *window)
{
    std::string id = ReadXcId(component);
    if (id.empty()) {
        return;
    }
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    auto it = HolmXcIslands().find(id);
    if (it == HolmXcIslands().end()) {
        return;
    }
    HolmXcIsland &island = it->second;
    island.component = component;
    island.nativeWindow = window;

    uint32_t w = 1;
    uint32_t h = 1;
    GetSurfaceSize(island, window, w, h);

    if (IsModel(island)) {
        if (IsRuntime(island)) {
            if (island.modelHandle == 0) {
                StartModelIfNeeded(island, window);
                return;
            }
            if (EnsureBridgeResolved() && Bridge().resizeModel != nullptr) {
                Bridge().resizeModel(static_cast<int64_t>(island.modelHandle), static_cast<int32_t>(w),
                                     static_cast<int32_t>(h));
            }
            return;
        }
        if (!island.modelGl.ready) {
            StartModelIfNeeded(island, window);
            return;
        }
        std::string errCode;
        std::string errMsg;
        if (!HolmXcModelGlResize(island.modelGl, w, h, &errCode, &errMsg)) {
            FireError(island, errCode.c_str(), errMsg.c_str());
        }
        return;
    }

    if (IsRuntime(island)) {
        if (island.sessionHandle == 0) {
            StartRuntimeIfNeeded(island, window);
            return;
        }
        if (EnsureBridgeResolved()) {
            Bridge().resize(static_cast<int64_t>(island.sessionHandle), static_cast<int32_t>(w),
                static_cast<int32_t>(h));
        }
        return;
    }

    if (!island.liteGl.ready) {
        StartLiteIfNeeded(island, window);
        return;
    }
    std::string errCode;
    std::string errMsg;
    if (!HolmXcLiteGlResize(island.liteGl, w, h, &errCode, &errMsg)) {
        FireError(island, errCode.c_str(), errMsg.c_str());
    }
}

void OnSurfaceDestroyed(OH_NativeXComponent *component, void * /*window*/)
{
    std::string id = ReadXcId(component);
    if (id.empty()) {
        return;
    }
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    auto it = HolmXcIslands().find(id);
    if (it == HolmXcIslands().end()) {
        return;
    }
    TeardownAllGpu(it->second);
    it->second.component = nullptr;
    it->second.readyFired = false;
}

/** Model orbit nudge（双轨共用）；dx/dy 为 XComponent 局部 px。 */
void ApplyModelOrbitNudge(HolmXcIsland &island, float dx, float dy)
{
    if (!IsModel(island) || island.modelSessionId == 0) {
        return;
    }
    if (EnsureBridgeResolved() && Bridge().modelNudge != nullptr) {
        Bridge().modelNudge(island.modelSessionId, dx, dy);
    }
    if (island.modelGl.ready) {
        // 对齐 Android：yaw -= dx；pitch += dy
        island.modelGl.yaw -= dx * 0.01f;
        float pitch = island.modelGl.pitch + dy * 0.01f;
        if (pitch < -1.2f) {
            pitch = -1.2f;
        }
        if (pitch > 1.2f) {
            pitch = 1.2f;
        }
        island.modelGl.pitch = pitch;
    }
}

/**
 * 配 libraryname 时 ArkTS onTouch 不触发（官方 XComponent 说明）；触摸仅走本回调。
 * @see https://developer.huawei.com/consumer/cn/doc/harmonyOS-references/ts-basic-components-xcomponent
 */
void DispatchTouchEvent(OH_NativeXComponent *component, void *window)
{
    if (component == nullptr) {
        return;
    }
    OH_NativeXComponent_TouchEvent touchEvent;
    std::memset(&touchEvent, 0, sizeof(touchEvent));
    if (OH_NativeXComponent_GetTouchEvent(component, window, &touchEvent) !=
        OH_NATIVEXCOMPONENT_RESULT_SUCCESS) {
        return;
    }
    std::string id = ReadXcId(component);
    if (id.empty()) {
        return;
    }
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    auto it = HolmXcIslands().find(id);
    if (it == HolmXcIslands().end()) {
        return;
    }
    HolmXcIsland &island = it->second;
    if (!IsModel(island)) {
        return;
    }
    const float x = touchEvent.x;
    const float y = touchEvent.y;
    switch (touchEvent.type) {
        case OH_NATIVEXCOMPONENT_DOWN:
            island.modelLastTouchX = x;
            island.modelLastTouchY = y;
            island.modelTouchActive = true;
            break;
        case OH_NATIVEXCOMPONENT_MOVE:
            if (island.modelTouchActive) {
                const float dx = x - island.modelLastTouchX;
                const float dy = y - island.modelLastTouchY;
                island.modelLastTouchX = x;
                island.modelLastTouchY = y;
                ApplyModelOrbitNudge(island, dx, dy);
            }
            break;
        case OH_NATIVEXCOMPONENT_UP:
        case OH_NATIVEXCOMPONENT_CANCEL:
            island.modelTouchActive = false;
            break;
        default:
            break;
    }
}

OH_NativeXComponent_Callback gXcCallback = {
    .OnSurfaceCreated = OnSurfaceCreated,
    .OnSurfaceChanged = OnSurfaceChanged,
    .OnSurfaceDestroyed = OnSurfaceDestroyed,
    .DispatchTouchEvent = DispatchTouchEvent,
};

HolmXcIsland *IslandFromArg0(napi_env env, napi_callback_info info, size_t minArgs)
{
    size_t argc = 8;
    napi_value args[8] = {nullptr};
    if (!NapiOk(napi_get_cb_info(env, info, &argc, args, nullptr, nullptr)) || argc < minArgs) {
        return nullptr;
    }
    std::string id;
    if (!ReadUtf8Arg(env, args[0], id) || id.empty()) {
        return nullptr;
    }
    HolmXcIsland &island = HolmXcEnsure(id);
    island.env = env;
    return &island;
}

napi_value NapiHasWgpu(napi_env env, napi_callback_info /*info*/)
{
    napi_value result = nullptr;
    int32_t value = 0;
    if (EnsureBridgeResolved()) {
        value = Bridge().hasWgpu();
    }
    napi_create_int32(env, value, &result);
    return result;
}

napi_value NapiAbiVersion(napi_env env, napi_callback_info /*info*/)
{
    // Present 经 KN；壳不再直读 kmp_wgpu_abi_version。未知时回 0。
    napi_value result = nullptr;
    napi_create_int32(env, 0, &result);
    return result;
}

napi_value NapiEnsureIsland(napi_env env, napi_callback_info info)
{
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 1);
    napi_value result = nullptr;
    napi_get_boolean(env, island != nullptr, &result);
    return result;
}

napi_value NapiSetExecutor(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    if (island == nullptr) {
        return undefined;
    }
    std::string exec;
    ReadUtf8Arg(env, args[1], exec);
    for (auto &c : exec) {
        c = static_cast<char>(tolower(c));
    }
    if (exec != kExecutorWgpu) {
        exec = kExecutorGl;
    }
    if (exec == island->executor) {
        return undefined;
    }
    island->executor = exec;
    island->readyFired = false;
    island->blockedNotified = false;
    island->deferJs = true;
    if (IsModel(*island)) {
        if (Bridge().modelSetExecutor != nullptr && island->modelSessionId != 0) {
            Bridge().modelSetExecutor(island->modelSessionId, island->executor.c_str());
        }
        DestroyModelGpu(*island);
        StartModelIfNeeded(*island, island->nativeWindow);
    } else if (IsRuntime(*island)) {
        DestroyLite(*island);
        DestroyModelGpu(*island);
        StartRuntimeIfNeeded(*island, island->nativeWindow);
    } else {
        DestroyRuntimeSession(*island);
        DestroyModelGpu(*island);
        StartLiteIfNeeded(*island, island->nativeWindow);
    }
    lock.unlock();
    FlushDeferredJs(*island);
    return undefined;
}

napi_value NapiSetContentKind(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    if (island == nullptr) {
        return undefined;
    }
    std::string kind;
    ReadUtf8Arg(env, args[1], kind);
    for (auto &c : kind) {
        c = static_cast<char>(tolower(c));
    }
    if (kind != kContentModel) {
        kind = kind.empty() ? "empty" : kind;
    }
    if (kind == island->contentKind) {
        return undefined;
    }
    const bool wasModel = IsModel(*island);
    island->contentKind = kind;
    island->readyFired = false;
    island->blockedNotified = false;
    island->deferJs = true;
    if (wasModel && !IsModel(*island)) {
        DestroyModelSession(*island);
    }
    if (IsModel(*island)) {
        DestroyRuntimeSession(*island);
        DestroyLite(*island);
        StartModelIfNeeded(*island, island->nativeWindow);
    } else if (island->nativeWindow != nullptr) {
        StartExecutorIfNeeded(*island, island->nativeWindow);
    }
    lock.unlock();
    FlushDeferredJs(*island);
    return undefined;
}

napi_value NapiSetContentId(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    if (island == nullptr) {
        return undefined;
    }
    ReadUtf8Arg(env, args[1], island->contentId);
    if (IsModel(*island) && island->nativeWindow != nullptr) {
        island->readyFired = false;
        island->blockedNotified = false;
        island->modelMeshUploaded = false;
        island->deferJs = true;
        StartModelIfNeeded(*island, island->nativeWindow);
        lock.unlock();
        FlushDeferredJs(*island);
        return undefined;
    }
    return undefined;
}

napi_value NapiNudgeModelOrbit(napi_env env, napi_callback_info info)
{
    size_t argc = 3;
    napi_value args[3] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 3);
    if (island == nullptr) {
        return undefined;
    }
    double dx = 0;
    double dy = 0;
    napi_get_value_double(env, args[1], &dx);
    napi_get_value_double(env, args[2], &dy);
    ApplyModelOrbitNudge(*island, static_cast<float>(dx), static_cast<float>(dy));
    return undefined;
}

napi_value NapiSetFragmentShader(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    std::unique_lock<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    if (island == nullptr) {
        return undefined;
    }
    ReadUtf8Arg(env, args[1], island->fragmentShader);
    island->deferJs = true;
    if (IsRuntime(*island)) {
        if (island->sessionHandle != 0) {
            ApplyRuntimeShaders(*island);
        }
    } else if (island->liteGl.ready) {
        ApplyLiteShaders(*island, true);
    }
    lock.unlock();
    FlushDeferredJs(*island);
    return undefined;
}

napi_value NapiSetPlaying(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    if (island == nullptr) {
        return undefined;
    }
    bool playing = true;
    napi_get_value_bool(env, args[1], &playing);
    island->playing = playing;
    if (island->sessionHandle != 0 && EnsureBridgeResolved()) {
        Bridge().setPlaying(static_cast<int64_t>(island->sessionHandle), playing ? 1 : 0);
    }
    return undefined;
}

napi_value NapiSetMaxFps(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    if (island == nullptr) {
        return undefined;
    }
    int32_t fps = 60;
    napi_get_value_int32(env, args[1], &fps);
    if (fps < 0) {
        fps = 0;
    }
    island->maxFps = fps;
    RecomputeFrameInterval(*island);
    ApplyExpectedFps(*island);
    return undefined;
}

napi_value NapiSetRenderScale(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    if (island == nullptr) {
        return undefined;
    }
    double raw = 1.0;
    napi_get_value_double(env, args[1], &raw);
    const float next = NormalizeRenderScale(static_cast<float>(raw));
    if (std::fabs(next - island->renderScale) < 1e-6f) {
        return undefined;
    }
    island->renderScale = next;
    ApplyDrawSizeNow(*island);
    return undefined;
}

napi_value NapiSetScene(napi_env env, napi_callback_info info)
{
    size_t argc = 2;
    napi_value args[2] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 2);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    if (island == nullptr) {
        return undefined;
    }
    ReadUtf8Arg(env, args[1], island->scene);
    if (island->sessionHandle != 0 && EnsureBridgeResolved()) {
        if (Bridge().setScene) {
            Bridge().setScene(static_cast<int64_t>(island->sessionHandle), island->scene.c_str());
        }
    }
    return undefined;
}


napi_value NapiSetCallbacks(napi_env env, napi_callback_info info)
{
    size_t argc = 5;
    napi_value args[5] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    HolmXcIsland *island = IslandFromArg0(env, info, 1);
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    if (island == nullptr) {
        return undefined;
    }
    auto replaceRef = [&](napi_ref &slot, size_t idx) {
        if (slot != nullptr) {
            napi_delete_reference(env, slot);
            slot = nullptr;
        }
        if (idx >= argc || args[idx] == nullptr) {
            return;
        }
        napi_valuetype t = napi_undefined;
        if (!NapiOk(napi_typeof(env, args[idx], &t)) || t != napi_function) {
            return;
        }
        napi_create_reference(env, args[idx], 1, &slot);
    };
    replaceRef(island->onReadyRef, 1);
    replaceRef(island->onErrorRef, 2);
    replaceRef(island->onPerfRef, 3);
    replaceRef(island->onShaderCompiledRef, 4);
    island->env = env;
    return undefined;
}

napi_value NapiDestroyIsland(napi_env env, napi_callback_info info)
{
    size_t argc = 1;
    napi_value args[1] = {nullptr};
    napi_get_cb_info(env, info, &argc, args, nullptr, nullptr);
    std::string id;
    ReadUtf8Arg(env, args[0], id);
    std::lock_guard<std::mutex> lock(HolmXcMutex());
    auto it = HolmXcIslands().find(id);
    if (it != HolmXcIslands().end()) {
        TeardownAllGpu(it->second);
        if (it->second.onReadyRef) {
            napi_delete_reference(env, it->second.onReadyRef);
        }
        if (it->second.onErrorRef) {
            napi_delete_reference(env, it->second.onErrorRef);
        }
        if (it->second.onPerfRef) {
            napi_delete_reference(env, it->second.onPerfRef);
        }
        if (it->second.onShaderCompiledRef) {
            napi_delete_reference(env, it->second.onShaderCompiledRef);
        }
        HolmXcIslands().erase(it);
    }
    napi_value undefined = nullptr;
    napi_get_undefined(env, &undefined);
    return undefined;
}

void ExportFn(napi_env env, napi_value exports, const char *name, napi_callback cb)
{
    napi_value fn = nullptr;
    napi_create_function(env, name, NAPI_AUTO_LENGTH, cb, nullptr, &fn);
    napi_set_named_property(env, exports, name, fn);
}

napi_value Init(napi_env env, napi_value exports)
{
    napi_value exportInstance = nullptr;
    if (NapiOk(napi_get_named_property(env, exports, OH_NATIVE_XCOMPONENT_OBJ, &exportInstance)) &&
        exportInstance != nullptr) {
        OH_NativeXComponent *nativeXComponent = nullptr;
        if (NapiOk(napi_unwrap(env, exportInstance, reinterpret_cast<void **>(&nativeXComponent))) &&
            nativeXComponent != nullptr) {
            OH_NativeXComponent_RegisterCallback(nativeXComponent, &gXcCallback);
        }
    }

    ExportFn(env, exports, "hasWgpu", NapiHasWgpu);
    ExportFn(env, exports, "abiVersion", NapiAbiVersion);
    ExportFn(env, exports, "ensureIsland", NapiEnsureIsland);
    ExportFn(env, exports, "setExecutor", NapiSetExecutor);
    ExportFn(env, exports, "setContentKind", NapiSetContentKind);
    ExportFn(env, exports, "setContentId", NapiSetContentId);
    ExportFn(env, exports, "nudgeModelOrbit", NapiNudgeModelOrbit);
    ExportFn(env, exports, "setFragmentShader", NapiSetFragmentShader);
    ExportFn(env, exports, "setPlaying", NapiSetPlaying);
    ExportFn(env, exports, "setMaxFps", NapiSetMaxFps);
    ExportFn(env, exports, "setRenderScale", NapiSetRenderScale);
    ExportFn(env, exports, "setScene", NapiSetScene);
    ExportFn(env, exports, "setCallbacks", NapiSetCallbacks);
    ExportFn(env, exports, "destroyIsland", NapiDestroyIsland);
    return exports;
}

static napi_module gHolmXcModule = {
    .nm_version = 1,
    .nm_flags = 0,
    .nm_filename = nullptr,
    .nm_register_func = Init,
    .nm_modname = "holm_xc",
    .nm_priv = nullptr,
    .reserved = {0},
};

} // namespace

extern "C" __attribute__((constructor)) void RegisterHolmXcModule(void)
{
    napi_module_register(&gHolmXcModule);
}
