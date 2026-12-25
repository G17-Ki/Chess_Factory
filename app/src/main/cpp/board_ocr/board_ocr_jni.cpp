#include <jni.h>
#include "board_ocr_cnn.hpp"

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_yijie_xiangqi_ocr_BoardOcrNative_nativeLoadModel(
    JNIEnv* env,
    jobject /* thiz */,
    jbyteArray modelBytes
) {
    if (!modelBytes) return 0;
    jsize len = env->GetArrayLength(modelBytes);
    if (len <= 0) return 0;
    jbyte* ptr = env->GetByteArrayElements(modelBytes, nullptr);
    if (!ptr) return 0;
    xqocr::Model* m = xqocr::load_model(reinterpret_cast<const uint8_t*>(ptr), static_cast<size_t>(len));
    env->ReleaseByteArrayElements(modelBytes, ptr, JNI_ABORT);
    return reinterpret_cast<jlong>(m);
}

JNIEXPORT void JNICALL
Java_com_yijie_xiangqi_ocr_BoardOcrNative_nativeReleaseModel(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle
) {
    if (handle != 0) {
        xqocr::free_model(reinterpret_cast<xqocr::Model*>(handle));
    }
}

JNIEXPORT jfloatArray JNICALL
Java_com_yijie_xiangqi_ocr_BoardOcrNative_nativeInferPatches(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jbyteArray rgbBytes,
    jint count
) {
    if (handle == 0 || !rgbBytes || count <= 0) return nullptr;
    const jsize expected = count * xqocr::kInputSize * xqocr::kInputSize * 3;
    if (env->GetArrayLength(rgbBytes) < expected) return nullptr;

    jbyte* rgb = env->GetByteArrayElements(rgbBytes, nullptr);
    if (!rgb) return nullptr;

    const jsize out_len = count * xqocr::kNumClasses;
    jfloatArray out = env->NewFloatArray(out_len);
    if (!out) {
        env->ReleaseByteArrayElements(rgbBytes, rgb, JNI_ABORT);
        return nullptr;
    }

    float* logits = static_cast<float*>(malloc(static_cast<size_t>(out_len) * sizeof(float)));
    if (logits) {
        xqocr::infer_batch(
            reinterpret_cast<const xqocr::Model*>(handle),
            reinterpret_cast<const uint8_t*>(rgb),
            count,
            logits
        );
        env->SetFloatArrayRegion(out, 0, out_len, logits);
        free(logits);
    }
    env->ReleaseByteArrayElements(rgbBytes, rgb, JNI_ABORT);
    return out;
}

JNIEXPORT jfloatArray JNICALL
Java_com_yijie_xiangqi_ocr_BoardOcrNative_nativeExtractAndInfer90(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jintArray argbPixels,
    jint width,
    jint height,
    jfloat gx0,
    jfloat gy0,
    jfloat gx1,
    jfloat gy1,
    jfloat padRatio
) {
    if (handle == 0 || !argbPixels || width <= 1 || height <= 1) return nullptr;
    if (env->GetArrayLength(argbPixels) < width * height) return nullptr;

    jint* argb = env->GetIntArrayElements(argbPixels, nullptr);
    if (!argb) return nullptr;

    constexpr jsize out_len = 90 * xqocr::kNumClasses;
    jfloatArray out = env->NewFloatArray(out_len);
    if (!out) {
        env->ReleaseIntArrayElements(argbPixels, argb, JNI_ABORT);
        return nullptr;
    }

    float logits[90 * xqocr::kNumClasses];
    xqocr::extract_and_infer_90_argb(
        reinterpret_cast<const xqocr::Model*>(handle),
        reinterpret_cast<const int32_t*>(argb),
        width,
        height,
        gx0, gy0, gx1, gy1,
        padRatio,
        logits
    );
    env->SetFloatArrayRegion(out, 0, out_len, logits);
    env->ReleaseIntArrayElements(argbPixels, argb, JNI_ABORT);
    return out;
}

}  // extern "C"
