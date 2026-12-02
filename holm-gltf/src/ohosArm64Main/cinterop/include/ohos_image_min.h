/**
 * Minimal OH Image NDK for holm-gltf JPEG decode (CreateFromData → PixelMap).
 * GetArgbPixels 字节序：A,R,G,B（见 platform_ohos）。
 */
#pragma once

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef enum {
    IMAGE_SUCCESS_MIN = 0,
} Image_ErrorCode;

typedef struct Image_Size {
    uint32_t width;
    uint32_t height;
} Image_Size;

enum {
    PIXEL_FORMAT_RGBA_8888_MIN = 3,
};

typedef struct OH_ImageSourceNative OH_ImageSourceNative;
typedef struct OH_DecodingOptions OH_DecodingOptions;
typedef struct OH_PixelmapNative OH_PixelmapNative;
typedef struct OH_Pixelmap_ImageInfo OH_Pixelmap_ImageInfo;

Image_ErrorCode OH_DecodingOptions_Create(OH_DecodingOptions **options);
Image_ErrorCode OH_DecodingOptions_SetPixelFormat(OH_DecodingOptions *options, int32_t pixelFormat);
/** 期望输出尺寸；原图更小时不放大（Image Kit）。 */
Image_ErrorCode OH_DecodingOptions_SetDesiredSize(OH_DecodingOptions *options, Image_Size *desiredSize);
Image_ErrorCode OH_DecodingOptions_Release(OH_DecodingOptions *options);

Image_ErrorCode OH_ImageSourceNative_CreateFromData(
    uint8_t *data,
    size_t dataSize,
    OH_ImageSourceNative **res
);
Image_ErrorCode OH_ImageSourceNative_CreatePixelmap(
    OH_ImageSourceNative *source,
    OH_DecodingOptions *options,
    OH_PixelmapNative **pixelmap
);
Image_ErrorCode OH_ImageSourceNative_Release(OH_ImageSourceNative *source);

Image_ErrorCode OH_PixelmapImageInfo_Create(OH_Pixelmap_ImageInfo **info);
Image_ErrorCode OH_PixelmapImageInfo_GetWidth(OH_Pixelmap_ImageInfo *info, uint32_t *width);
Image_ErrorCode OH_PixelmapImageInfo_GetHeight(OH_Pixelmap_ImageInfo *info, uint32_t *height);
Image_ErrorCode OH_PixelmapImageInfo_Release(OH_Pixelmap_ImageInfo *info);

Image_ErrorCode OH_PixelmapNative_GetImageInfo(OH_PixelmapNative *pixelmap, OH_Pixelmap_ImageInfo *imageInfo);
Image_ErrorCode OH_PixelmapNative_GetArgbPixels(OH_PixelmapNative *pixelmap, uint8_t *destination, size_t *bufferSize);
Image_ErrorCode OH_PixelmapNative_Release(OH_PixelmapNative *pixelmap);

#ifdef __cplusplus
}
#endif
