#import <UIKit/UIKit.h>
#include <stdint.h>

NS_ASSUME_NONNULL_BEGIN

@class HolmDemoHolmIosModelSnapshot;

/**
 * GLES2 网格 Model 宿主（CAEAGLLayer + depth24）；对齐 Android HolmGlesModelRenderer。
 */
@interface KRHolmGlesModelHostView : UIView

@property (nonatomic, readonly) BOOL hasMesh;
@property (nonatomic, readonly) CGSize drawablePixelSize;

- (BOOL)holm_setupGL;
- (void)holm_teardownGL;
- (void)holm_resizeBuffersIfNeeded;
- (void)holm_setRenderScale:(CGFloat)scale;
- (void)holm_setOrbitYaw:(float)yaw pitch:(float)pitch enabled:(BOOL)enabled;
- (void)holm_nudgeOrbitDx:(float)dx dy:(float)dy;
- (void)holm_setColorR:(float)r g:(float)g b:(float)b a:(float)a;
/** lit=0 unlit；intensity 仅 lit 时有效。 */
- (void)holm_setLit:(BOOL)lit
          lightDirX:(float)x
                  y:(float)y
                  z:(float)z
          intensity:(float)intensity;
/** ADR 0021：MR 热更（帧路径对齐 Ohos fill_material）。 */
- (void)holm_setMaterialMetallic:(float)metallic roughness:(float)roughness;
/** ADR 0022：0 textured / 1 solid / 2 wireframe。 */
- (void)holm_setDisplayMode:(int32_t)mode;
/** ADR 0021：RGBA8888 baseColor；bytes 长度须为 width*height*4。 */
- (void)holm_setBaseColorRgba:(const uint8_t *)rgba
                        width:(int32_t)width
                       height:(int32_t)height;
- (void)holm_clearBaseColor;
- (void)holm_uploadSnapshot:(HolmDemoHolmIosModelSnapshot *)snapshot;
- (void)holm_clearMesh;
- (void)holm_drawFrame;

@end

NS_ASSUME_NONNULL_END
