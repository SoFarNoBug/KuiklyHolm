/**
 * @file holm_xc_model_gl.h
 * @brief ADR 0019 · 同 OHNativeWindow 上 EGL/GLES Model 网格 Present
 * @date 2026/11/19
 * @author jlj
 */
#ifndef HOLM_XC_MODEL_GL_H
#define HOLM_XC_MODEL_GL_H

#include <GLES3/gl3.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>

#include <cstdint>
#include <string>

struct HolmXcModelGl {
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLSurface surface = EGL_NO_SURFACE;
    EGLContext context = EGL_NO_CONTEXT;
    EGLConfig config = nullptr;
    void *nativeWindow = nullptr;

    GLuint program = 0;
    GLint uMvp = -1;
    GLint uColor = -1;
    GLint uLightDir = -1;
    GLint uLit = -1;
    GLint uLightIntensity = -1;
    GLint uMetallic = -1;
    GLint uRoughness = -1;
    GLint uEyePos = -1;
    GLint uUseTex = -1;
    GLint uMode = -1;
    GLint uBaseMap = -1;
    GLint aPos = -1;
    GLint aNrm = -1;
    GLint aUv = -1;
    GLint aBary = -1;

    GLuint vbo = 0;
    GLuint ibo = 0;
    GLuint texId = 0;
    int32_t indexCount = 0;
    bool useTex = false;

    float centerX = 0.f;
    float centerY = 0.f;
    float centerZ = 0.f;
    float radius = 1.f;
    float colorR = 0.72f;
    float colorG = 0.72f;
    float colorB = 0.74f;
    float colorA = 1.f;
    int32_t displayMode = 0;
    float yaw = 0.4f;
    float pitch = 0.3f;
    bool orbitEnabled = true;
    bool lit = false;
    float lightX = 0.3f;
    float lightY = 0.8f;
    float lightZ = 0.4f;
    float lightIntensity = 1.f;
    float metallic = 0.f;
    float roughness = 1.f;

    int32_t viewW = 1;
    int32_t viewH = 1;
    bool ready = false;
};

/** 错误码写入 errCode/errMsg（可空）；成功返回 true。 */
bool HolmXcModelGlCreate(HolmXcModelGl &gl, void *nativeWindow, uint32_t width, uint32_t height,
                         std::string *errCode, std::string *errMsg);

void HolmXcModelGlDestroy(HolmXcModelGl &gl);

bool HolmXcModelGlResize(HolmXcModelGl &gl, uint32_t width, uint32_t height, std::string *errCode,
                         std::string *errMsg);

void HolmXcModelGlSetMeshes(HolmXcModelGl &gl, const float *verts, int vertFloats, const int32_t *indices,
                            int indexCount, float cx, float cy, float cz, float radius, float cr, float cg,
                            float cb, float ca);

void HolmXcModelGlSetOrbit(HolmXcModelGl &gl, float yaw, float pitch, bool orbitEnabled);

void HolmXcModelGlSetLit(HolmXcModelGl &gl, bool lit, float lx, float ly, float lz, float intensity);

void HolmXcModelGlSetMaterial(HolmXcModelGl &gl, float metallic, float roughness);

void HolmXcModelGlSetDisplayMode(HolmXcModelGl &gl, int32_t mode);

/** ADR 0021：RGBA8888 baseColor；bytes 长度须为 width*height*4。 */
void HolmXcModelGlSetBaseColor(HolmXcModelGl &gl, const uint8_t *rgba, int32_t width, int32_t height);

void HolmXcModelGlClearBaseColor(HolmXcModelGl &gl);

/** 构建 MVP（对齐 HolmModelMeshUpload.mvp）并绘制；清屏 #051A47。 */
void HolmXcModelGlDrawFrame(HolmXcModelGl &gl, float aspect);

bool HolmXcModelGlHasMesh(const HolmXcModelGl &gl);

#endif /* HOLM_XC_MODEL_GL_H */
