#import "KRHolmGlesModelHostView.h"
#import <OpenGLES/ES2/gl.h>
#import <OpenGLES/ES2/glext.h>
#import <OpenGLES/EAGL.h>
#import <holmDemo/holmDemo.h>
#import <math.h>
#import <stdlib.h>
#import <string.h>

/**
 * @CreateDate: 2026/11/19
 * @Author: jlj
 * @Description: CAEAGLLayer 网格 Present；MR + displayMode/wire + orbit（ADR 0022）。
 */

typedef struct {
    GLuint vbo;
    GLuint ibo;
    GLsizei indexCount;
} KRHolmGpuMesh;

@interface KRHolmGlesModelHostView ()
@property (nonatomic, strong, nullable) EAGLContext *glContext;
@property (nonatomic, assign) GLuint framebuffer;
@property (nonatomic, assign) GLuint colorbuffer;
@property (nonatomic, assign) GLuint depthbuffer;
@property (nonatomic, assign) GLuint program;
@property (nonatomic, assign) GLint uMvp;
@property (nonatomic, assign) GLint uColor;
@property (nonatomic, assign) GLint uLightDir;
@property (nonatomic, assign) GLint uLit;
@property (nonatomic, assign) GLint uLightIntensity;
@property (nonatomic, assign) GLint uMetallic;
@property (nonatomic, assign) GLint uRoughness;
@property (nonatomic, assign) GLint uEyePos;
@property (nonatomic, assign) GLint uUseTex;
@property (nonatomic, assign) GLint uMode;
@property (nonatomic, assign) GLint uBaseMap;
@property (nonatomic, assign) GLint aPos;
@property (nonatomic, assign) GLint aNrm;
@property (nonatomic, assign) GLint aUv;
@property (nonatomic, assign) GLint aBary;
@property (nonatomic, assign) GLint viewW;
@property (nonatomic, assign) GLint viewH;
@property (nonatomic, assign) CGFloat renderScale;
@property (nonatomic, assign) float yaw;
@property (nonatomic, assign) float pitch;
@property (nonatomic, assign) BOOL orbitEnabled;
@property (nonatomic, assign) float colorR;
@property (nonatomic, assign) float colorG;
@property (nonatomic, assign) float colorB;
@property (nonatomic, assign) float colorA;
@property (nonatomic, assign) BOOL lit;
@property (nonatomic, assign) float lightX;
@property (nonatomic, assign) float lightY;
@property (nonatomic, assign) float lightZ;
@property (nonatomic, assign) float lightIntensity;
@property (nonatomic, assign) float metallic;
@property (nonatomic, assign) float roughness;
@property (nonatomic, assign) BOOL useTex;
@property (nonatomic, assign) int32_t displayMode;
@property (nonatomic, assign) GLuint texId;
@property (nonatomic, assign) float centerX;
@property (nonatomic, assign) float centerY;
@property (nonatomic, assign) float centerZ;
@property (nonatomic, assign) float radius;
@property (nonatomic, assign) KRHolmGpuMesh *meshes;
@property (nonatomic, assign) NSInteger meshCount;
@end

@implementation KRHolmGlesModelHostView

+ (Class)layerClass {
    return [CAEAGLLayer class];
}

- (CAEAGLLayer *)eaglLayer {
    return (CAEAGLLayer *)self.layer;
}

- (BOOL)hasMesh {
    return _meshCount > 0 && _program != 0;
}

- (CGSize)drawablePixelSize {
    return CGSizeMake(MAX(1, _viewW), MAX(1, _viewH));
}

- (instancetype)initWithFrame:(CGRect)frame {
    if (self = [super initWithFrame:frame]) {
        _viewW = 1;
        _viewH = 1;
        _renderScale = 1.0;
        _yaw = 0.4f;
        _pitch = 0.3f;
        _orbitEnabled = YES;
        _colorR = 0.72f;
        _colorG = 0.72f;
        _colorB = 0.74f;
        _colorA = 1.f;
        _lit = NO;
        _lightX = 0.3f;
        _lightY = 0.8f;
        _lightZ = 0.4f;
        _lightIntensity = 1.f;
        _metallic = 0.f;
        _roughness = 1.f;
        _useTex = NO;
        _displayMode = 0;
        _texId = 0;
        _radius = 1.f;
        self.opaque = YES;
        self.contentScaleFactor = _renderScale;
        self.backgroundColor = [UIColor colorWithRed:0.02 green:0.08 blue:0.18 alpha:1];
        CAEAGLLayer *layer = self.eaglLayer;
        layer.opaque = YES;
        layer.contentsScale = _renderScale;
        layer.drawableProperties = @{
            kEAGLDrawablePropertyRetainedBacking: @NO,
            kEAGLDrawablePropertyColorFormat: kEAGLColorFormatRGBA8,
        };
    }
    return self;
}

- (void)dealloc {
    [self holm_teardownGL];
}

- (void)layoutSubviews {
    [super layoutSubviews];
    [self holm_resizeBuffersIfNeeded];
}

- (void)holm_setRenderScale:(CGFloat)scale {
    CGFloat next = scale;
    if (!(next > 0.0) || !isfinite(next)) {
        next = 1.0;
    }
    if (next > 1.0) {
        next = 1.0;
    }
    if (fabs(next - _renderScale) < 1e-6) {
        return;
    }
    _renderScale = next;
    self.contentScaleFactor = _renderScale;
    self.eaglLayer.contentsScale = _renderScale;
    [self holm_resizeBuffersIfNeeded];
}

- (BOOL)holm_setupGL {
    if (_glContext) {
        return YES;
    }
    EAGLContext *ctx = [[EAGLContext alloc] initWithAPI:kEAGLRenderingAPIOpenGLES2];
    if (!ctx || ![EAGLContext setCurrentContext:ctx]) {
        return NO;
    }
    _glContext = ctx;
    glClearColor(0.02f, 0.08f, 0.18f, 1.f);
    glEnable(GL_DEPTH_TEST);
    glDepthFunc(GL_LEQUAL);
    glDepthMask(GL_TRUE);
    glEnable(GL_CULL_FACE);
    glCullFace(GL_BACK);
    glFrontFace(GL_CCW);
    _program = [self holm_linkProgram];
    if (_program == 0) {
        return NO;
    }
    _uMvp = glGetUniformLocation(_program, "u_mvp");
    _uColor = glGetUniformLocation(_program, "u_color");
    _uLightDir = glGetUniformLocation(_program, "u_lightDir");
    _uLit = glGetUniformLocation(_program, "u_lit");
    _uLightIntensity = glGetUniformLocation(_program, "u_lightIntensity");
    _uMetallic = glGetUniformLocation(_program, "u_metallic");
    _uRoughness = glGetUniformLocation(_program, "u_roughness");
    _uEyePos = glGetUniformLocation(_program, "u_eyePos");
    _uUseTex = glGetUniformLocation(_program, "u_useTex");
    _uMode = glGetUniformLocation(_program, "u_mode");
    _uBaseMap = glGetUniformLocation(_program, "u_baseMap");
    _aPos = glGetAttribLocation(_program, "a_pos");
    _aNrm = glGetAttribLocation(_program, "a_nrm");
    _aUv = glGetAttribLocation(_program, "a_uv");
    _aBary = glGetAttribLocation(_program, "a_bary");
    [self holm_resizeBuffersIfNeeded];
    return YES;
}

- (void)holm_teardownGL {
    if (_glContext) {
        [EAGLContext setCurrentContext:_glContext];
        [self holm_clearMesh];
        [self holm_clearBaseColor];
        if (_program) {
            glDeleteProgram(_program);
            _program = 0;
        }
        if (_framebuffer) {
            glDeleteFramebuffers(1, &_framebuffer);
            _framebuffer = 0;
        }
        if (_colorbuffer) {
            glDeleteRenderbuffers(1, &_colorbuffer);
            _colorbuffer = 0;
        }
        if (_depthbuffer) {
            glDeleteRenderbuffers(1, &_depthbuffer);
            _depthbuffer = 0;
        }
        if ([EAGLContext currentContext] == _glContext) {
            [EAGLContext setCurrentContext:nil];
        }
        _glContext = nil;
    }
}

- (void)holm_resizeBuffersIfNeeded {
    if (!_glContext) {
        return;
    }
    [EAGLContext setCurrentContext:_glContext];
    CGFloat scale = self.contentScaleFactor;
    GLint w = (GLint)MAX(1.0, (double)(self.bounds.size.width * scale));
    GLint h = (GLint)MAX(1.0, (double)(self.bounds.size.height * scale));
    if (w == _viewW && h == _viewH && _framebuffer != 0) {
        return;
    }
    _viewW = w;
    _viewH = h;
    if (_framebuffer) {
        glDeleteFramebuffers(1, &_framebuffer);
        _framebuffer = 0;
    }
    if (_colorbuffer) {
        glDeleteRenderbuffers(1, &_colorbuffer);
        _colorbuffer = 0;
    }
    if (_depthbuffer) {
        glDeleteRenderbuffers(1, &_depthbuffer);
        _depthbuffer = 0;
    }
    glGenFramebuffers(1, &_framebuffer);
    glBindFramebuffer(GL_FRAMEBUFFER, _framebuffer);
    glGenRenderbuffers(1, &_colorbuffer);
    glBindRenderbuffer(GL_RENDERBUFFER, _colorbuffer);
    [_glContext renderbufferStorage:GL_RENDERBUFFER fromDrawable:self.eaglLayer];
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, _colorbuffer);
    glGenRenderbuffers(1, &_depthbuffer);
    glBindRenderbuffer(GL_RENDERBUFFER, _depthbuffer);
    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH_COMPONENT24_OES, _viewW, _viewH);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, _depthbuffer);
    glViewport(0, 0, _viewW, _viewH);
}

- (void)holm_setOrbitYaw:(float)yaw pitch:(float)pitch enabled:(BOOL)enabled {
    _yaw = yaw;
    _pitch = fminf(1.2f, fmaxf(-1.2f, pitch));
    _orbitEnabled = enabled;
}

- (void)holm_nudgeOrbitDx:(float)dx dy:(float)dy {
    if (!_orbitEnabled) {
        return;
    }
    // 对齐 Android：yaw -= dx；pitch += dy
    _yaw -= dx * 0.01f;
    _pitch = fminf(1.2f, fmaxf(-1.2f, _pitch + dy * 0.01f));
}

- (void)holm_setColorR:(float)r g:(float)g b:(float)b a:(float)a {
    _colorR = r;
    _colorG = g;
    _colorB = b;
    _colorA = a;
}

- (void)holm_setLit:(BOOL)lit
          lightDirX:(float)x
                  y:(float)y
                  z:(float)z
          intensity:(float)intensity {
    _lit = lit;
    _lightX = x;
    _lightY = y;
    _lightZ = z;
    _lightIntensity = fmaxf(0.f, intensity);
}

- (void)holm_setDisplayMode:(int32_t)mode {
    if (mode < 0) {
        mode = 0;
    }
    if (mode > 2) {
        mode = 2;
    }
    _displayMode = mode;
}

- (void)holm_setMaterialMetallic:(float)metallic roughness:(float)roughness {
    _metallic = fminf(1.f, fmaxf(0.f, metallic));
    _roughness = fminf(1.f, fmaxf(0.f, roughness));
}

- (void)holm_clearBaseColor {
    if (_glContext) {
        [EAGLContext setCurrentContext:_glContext];
    }
    if (_texId != 0) {
        GLuint t = _texId;
        glDeleteTextures(1, &t);
        _texId = 0;
    }
    _useTex = NO;
}

- (void)holm_setBaseColorRgba:(const uint8_t *)rgba
                        width:(int32_t)width
                       height:(int32_t)height {
    if (!_glContext || rgba == NULL || width <= 0 || height <= 0) {
        [self holm_clearBaseColor];
        return;
    }
    [EAGLContext setCurrentContext:_glContext];
    [self holm_clearBaseColor];
    GLuint tex = 0;
    glGenTextures(1, &tex);
    glBindTexture(GL_TEXTURE_2D, tex);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_REPEAT);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_REPEAT);
    glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
    glBindTexture(GL_TEXTURE_2D, 0);
    _texId = tex;
    _useTex = YES;
}

- (void)holm_clearMesh {
    if (_glContext) {
        [EAGLContext setCurrentContext:_glContext];
    }
    if (_meshes && _meshCount > 0) {
        for (NSInteger i = 0; i < _meshCount; i++) {
            GLuint bufs[2] = { _meshes[i].vbo, _meshes[i].ibo };
            glDeleteBuffers(2, bufs);
        }
        free(_meshes);
        _meshes = NULL;
        _meshCount = 0;
    }
}

- (void)holm_uploadSnapshot:(HolmDemoHolmIosModelSnapshot *)snapshot {
    if (!snapshot || !_glContext) {
        return;
    }
    [EAGLContext setCurrentContext:_glContext];
    [self holm_clearMesh];
    _centerX = snapshot.centerX;
    _centerY = snapshot.centerY;
    _centerZ = snapshot.centerZ;
    _radius = snapshot.radius > 0.f ? snapshot.radius : 1.f;
    _colorR = snapshot.colorR;
    _colorG = snapshot.colorG;
    _colorB = snapshot.colorB;
    _colorA = snapshot.colorA;
    _metallic = snapshot.metallic;
    _roughness = snapshot.roughness;
    _yaw = snapshot.yaw;
    _pitch = snapshot.pitch;
    _orbitEnabled = snapshot.orbitEnabled;
    _displayMode = (int32_t)snapshot.displayMode;

    HolmDemoKotlinFloatArray *vertsK = snapshot.verts;
    HolmDemoKotlinIntArray *indicesK = snapshot.indices;
    int32_t vertFloats = (int32_t)vertsK.size;
    int32_t indexCount = (int32_t)indicesK.size;
    if (vertFloats < 6 || indexCount < 3) {
        return;
    }
    // 单合并 mesh（与 Android pack 后一次 draw 等价）
    float *verts = (float *)malloc((size_t)vertFloats * sizeof(float));
    int32_t *indices = (int32_t *)malloc((size_t)indexCount * sizeof(int32_t));
    if (!verts || !indices) {
        free(verts);
        free(indices);
        return;
    }
    for (int32_t i = 0; i < vertFloats; i++) {
        verts[i] = [vertsK getIndex:i];
    }
    for (int32_t i = 0; i < indexCount; i++) {
        indices[i] = [indicesK getIndex:i];
    }
    KRHolmGpuMesh mesh = {0};
    glGenBuffers(1, &mesh.vbo);
    glGenBuffers(1, &mesh.ibo);
    glBindBuffer(GL_ARRAY_BUFFER, mesh.vbo);
    glBufferData(GL_ARRAY_BUFFER, (GLsizeiptr)vertFloats * (GLsizeiptr)sizeof(float), verts, GL_STATIC_DRAW);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, mesh.ibo);
    glBufferData(GL_ELEMENT_ARRAY_BUFFER, (GLsizeiptr)indexCount * (GLsizeiptr)sizeof(int32_t), indices, GL_STATIC_DRAW);
    mesh.indexCount = (GLsizei)indexCount;
    free(verts);
    free(indices);
    _meshes = (KRHolmGpuMesh *)malloc(sizeof(KRHolmGpuMesh));
    if (_meshes) {
        _meshes[0] = mesh;
        _meshCount = 1;
    } else {
        GLuint bufs[2] = { mesh.vbo, mesh.ibo };
        glDeleteBuffers(2, bufs);
    }
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
}

- (void)holm_drawFrame {
    if (!_glContext || _framebuffer == 0) {
        return;
    }
    [EAGLContext setCurrentContext:_glContext];
    glBindFramebuffer(GL_FRAMEBUFFER, _framebuffer);
    glViewport(0, 0, _viewW, _viewH);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
    if (_program == 0 || _meshCount == 0) {
        glBindRenderbuffer(GL_RENDERBUFFER, _colorbuffer);
        [_glContext presentRenderbuffer:GL_RENDERBUFFER];
        return;
    }
    glUseProgram(_program);
    float mvp[16];
    [self holm_computeMvp:mvp];
    glUniformMatrix4fv(_uMvp, 1, GL_FALSE, mvp);
    BOOL wire = (_displayMode == 2);
    float cr = wire ? 0.75f : _colorR;
    float cg = wire ? 0.75f : _colorG;
    float cb = wire ? 0.78f : _colorB;
    float ca = wire ? 1.f : _colorA;
    glUniform4f(_uColor, cr, cg, cb, ca);
    glUniform1i(_uMode, _displayMode);
    glUniform1i(_uLit, (wire || !_lit) ? 0 : 1);
    glUniform1f(_uMetallic, _metallic);
    glUniform1f(_uRoughness, _roughness);
    BOOL useTex = (!wire && _displayMode == 0 && _useTex && _texId != 0);
    glUniform1i(_uUseTex, useTex ? 1 : 0);
    if (useTex) {
        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, _texId);
        glUniform1i(_uBaseMap, 0);
    }
    float eyeDist = _radius * 3.2f;
    float cy = cosf(_pitch);
    float eyeX = _centerX + eyeDist * cy * sinf(_yaw);
    float eyeY = _centerY + eyeDist * sinf(_pitch);
    float eyeZ = _centerZ + eyeDist * cy * cosf(_yaw);
    glUniform3f(_uEyePos, eyeX, eyeY, eyeZ);
    if (_lit) {
        float len = sqrtf(_lightX * _lightX + _lightY * _lightY + _lightZ * _lightZ);
        if (len < 1e-5f) {
            len = 1e-5f;
        }
        glUniform3f(_uLightDir, _lightX / len, _lightY / len, _lightZ / len);
        glUniform1f(_uLightIntensity, _lightIntensity);
    } else {
        glUniform3f(_uLightDir, 0.3f, 0.8f, 0.4f);
        glUniform1f(_uLightIntensity, 1.f);
    }
    for (NSInteger i = 0; i < _meshCount; i++) {
        KRHolmGpuMesh m = _meshes[i];
        glBindBuffer(GL_ARRAY_BUFFER, m.vbo);
        glEnableVertexAttribArray((GLuint)_aPos);
        glVertexAttribPointer((GLuint)_aPos, 3, GL_FLOAT, GL_FALSE, 44, (const void *)0);
        glEnableVertexAttribArray((GLuint)_aNrm);
        glVertexAttribPointer((GLuint)_aNrm, 3, GL_FLOAT, GL_FALSE, 44, (const void *)12);
        glEnableVertexAttribArray((GLuint)_aUv);
        glVertexAttribPointer((GLuint)_aUv, 2, GL_FLOAT, GL_FALSE, 44, (const void *)24);
        if (_aBary >= 0) {
            glEnableVertexAttribArray((GLuint)_aBary);
            glVertexAttribPointer((GLuint)_aBary, 3, GL_FLOAT, GL_FALSE, 44, (const void *)32);
        }
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, m.ibo);
        glDrawElements(GL_TRIANGLES, m.indexCount, GL_UNSIGNED_INT, (const void *)0);
    }
    glBindBuffer(GL_ARRAY_BUFFER, 0);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, 0);
    glBindRenderbuffer(GL_RENDERBUFFER, _colorbuffer);
    [_glContext presentRenderbuffer:GL_RENDERBUFFER];
}

- (void)holm_computeMvp:(float *)out {
    float view[16];
    float proj[16];
    float eyeDist = _radius * 3.2f;
    float cy = cosf(_pitch);
    float eyeX = _centerX + eyeDist * cy * sinf(_yaw);
    float eyeY = _centerY + eyeDist * sinf(_pitch);
    float eyeZ = _centerZ + eyeDist * cy * cosf(_yaw);
    [self holm_lookAt:view
                 eyeX:eyeX eyeY:eyeY eyeZ:eyeZ
              centerX:_centerX centerY:_centerY centerZ:_centerZ
                  upX:0 upY:1 upZ:0];
    float aspect = (float)_viewW / (float)MAX(1, _viewH);
    float zNear = fmaxf(eyeDist * 0.05f, 0.01f);
    float zFar = fmaxf(eyeDist * 10.f, zNear * 100.f);
    [self holm_perspective:proj fovyDeg:45.f aspect:aspect zNear:zNear zFar:zFar];
    [self holm_multiplyMM:out lhs:proj rhs:view];
}

- (void)holm_lookAt:(float *)rm
               eyeX:(float)eyeX eyeY:(float)eyeY eyeZ:(float)eyeZ
            centerX:(float)centerX centerY:(float)centerY centerZ:(float)centerZ
                upX:(float)upX upY:(float)upY upZ:(float)upZ {
    float fx = centerX - eyeX;
    float fy = centerY - eyeY;
    float fz = centerZ - eyeZ;
    float rlf = 1.f / fmaxf(sqrtf(fx * fx + fy * fy + fz * fz), 1e-8f);
    fx *= rlf; fy *= rlf; fz *= rlf;
    float sx = fy * upZ - fz * upY;
    float sy = fz * upX - fx * upZ;
    float sz = fx * upY - fy * upX;
    float rls = 1.f / fmaxf(sqrtf(sx * sx + sy * sy + sz * sz), 1e-8f);
    sx *= rls; sy *= rls; sz *= rls;
    float ux = sy * fz - sz * fy;
    float uy = sz * fx - sx * fz;
    float uz = sx * fy - sy * fx;
    rm[0] = sx; rm[1] = ux; rm[2] = -fx; rm[3] = 0.f;
    rm[4] = sy; rm[5] = uy; rm[6] = -fy; rm[7] = 0.f;
    rm[8] = sz; rm[9] = uz; rm[10] = -fz; rm[11] = 0.f;
    rm[12] = -(sx * eyeX + sy * eyeY + sz * eyeZ);
    rm[13] = -(ux * eyeX + uy * eyeY + uz * eyeZ);
    rm[14] = fx * eyeX + fy * eyeY + fz * eyeZ;
    rm[15] = 1.f;
}

- (void)holm_perspective:(float *)m fovyDeg:(float)fovyDeg aspect:(float)aspect zNear:(float)zNear zFar:(float)zFar {
    float f = 1.f / tanf(fovyDeg * ((float)M_PI / 180.f) / 2.f);
    float rangeInv = 1.f / (zNear - zFar);
    memset(m, 0, 16 * sizeof(float));
    m[0] = f / aspect;
    m[5] = f;
    m[10] = (zFar + zNear) * rangeInv;
    m[11] = -1.f;
    m[14] = 2.f * zFar * zNear * rangeInv;
}

- (void)holm_multiplyMM:(float *)result lhs:(const float *)lhs rhs:(const float *)rhs {
    for (int c = 0; c < 4; c++) {
        for (int r = 0; r < 4; r++) {
            result[c * 4 + r] =
                lhs[r] * rhs[c * 4] +
                lhs[4 + r] * rhs[c * 4 + 1] +
                lhs[8 + r] * rhs[c * 4 + 2] +
                lhs[12 + r] * rhs[c * 4 + 3];
        }
    }
}

- (GLuint)holm_linkProgram {
    // ADR 0021：pos+nrm+uv + baseColor 采样 + 简化 MR
    const char *vsSrc =
        "attribute vec3 a_pos;\n"
        "attribute vec3 a_nrm;\n"
        "attribute vec2 a_uv;\n"
        "attribute vec3 a_bary;\n"
        "uniform mat4 u_mvp;\n"
        "varying vec3 v_nrm;\n"
        "varying vec3 v_pos;\n"
        "varying vec2 v_uv;\n"
        "varying vec3 v_bary;\n"
        "void main(){\n"
        "  v_nrm=a_nrm;\n"
        "  v_pos=a_pos;\n"
        "  v_uv=a_uv;\n"
        "  v_bary=a_bary;\n"
        "  gl_Position=u_mvp*vec4(a_pos,1.0);\n"
        "}\n";
    const char *fsSrc =
        "precision mediump float;\n"
        "varying vec3 v_nrm;\n"
        "varying vec3 v_pos;\n"
        "varying vec2 v_uv;\n"
        "varying vec3 v_bary;\n"
        "uniform vec4 u_color;\n"
        "uniform vec3 u_lightDir;\n"
        "uniform int u_lit;\n"
        "uniform int u_useTex;\n"
        "uniform int u_mode;\n"
        "uniform float u_lightIntensity;\n"
        "uniform float u_metallic;\n"
        "uniform float u_roughness;\n"
        "uniform vec3 u_eyePos;\n"
        "uniform sampler2D u_baseMap;\n"
        "void main(){\n"
        "  if(u_mode==2){ float e=min(min(v_bary.x,v_bary.y),v_bary.z); if(e>0.02) discard; gl_FragColor=u_color; return; }\n"
        "  vec4 base=u_color;\n"
        "  if(u_useTex==1){ base=texture2D(u_baseMap,v_uv)*u_color; }\n"
        "  if(u_lit==0){ gl_FragColor=base; return; }\n"
        "  vec3 N=normalize(v_nrm);\n"
        "  vec3 V=normalize(u_eyePos-v_pos);\n"
        "  vec3 L=normalize(-u_lightDir);\n"
        "  vec3 H=normalize(V+L);\n"
        "  float NdotL=max(dot(N,L),0.0);\n"
        "  float metallic=clamp(u_metallic,0.0,1.0);\n"
        "  float roughness=clamp(u_roughness,0.04,1.0);\n"
        "  vec3 F0=mix(vec3(0.04),base.rgb,metallic);\n"
        "  float a=roughness*roughness; float a2=a*a;\n"
        "  float NdotH=max(dot(N,H),0.0);\n"
        "  float denom=(NdotH*NdotH*(a2-1.0)+1.0);\n"
        "  float NDF=a2/(3.14159265*denom*denom);\n"
        "  float r=roughness+1.0; float k=(r*r)/8.0;\n"
        "  float NdotV=max(dot(N,V),0.0);\n"
        "  float G=(NdotV/(NdotV*(1.0-k)+k))*(NdotL/(NdotL*(1.0-k)+k));\n"
        "  vec3 F=F0+(1.0-F0)*pow(1.0-max(dot(H,V),0.0),5.0);\n"
        "  vec3 specular=(NDF*G*F)/max(4.0*NdotV*NdotL,0.001);\n"
        "  vec3 kD=(1.0-F)*(1.0-metallic);\n"
        "  vec3 color=(kD*base.rgb/3.14159265+specular)*u_lightIntensity*NdotL;\n"
        "  color+=base.rgb*0.03;\n"
        "  gl_FragColor=vec4(color,base.a);\n"
        "}\n";
    GLuint vs = [self holm_compile:GL_VERTEX_SHADER src:vsSrc];
    GLuint fs = [self holm_compile:GL_FRAGMENT_SHADER src:fsSrc];
    GLuint p = glCreateProgram();
    glAttachShader(p, vs);
    glAttachShader(p, fs);
    glLinkProgram(p);
    glDeleteShader(vs);
    glDeleteShader(fs);
    return p;
}

- (GLuint)holm_compile:(GLenum)type src:(const char *)src {
    GLuint s = glCreateShader(type);
    glShaderSource(s, 1, &src, NULL);
    glCompileShader(s);
    return s;
}

@end
