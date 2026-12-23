/*
 * Mod-owned JNI adapters for AeroVM's H.264 (com.ocriscv.display.NativeVideoBridge)
 * and Opus CELT (com.ocriscv.audio.NativeAudioBridge) codecs.
 */
#ifndef OCRISCV_JNI_MEDIA_H
#define OCRISCV_JNI_MEDIA_H

#include <jni.h>
#include <limits.h>
#include <stdint.h>
#include <stdlib.h>

/* AeroVM's Opus handles are opaque; remember the channel count chosen at create time. */
typedef struct jni_audio_handle_entry {
    uintptr_t handle;
    int channels;
} jni_audio_handle_entry_t;

#define JNI_AUDIO_HANDLE_MAX 256
static jni_audio_handle_entry_t jni_audio_handles[JNI_AUDIO_HANDLE_MAX];
static volatile int jni_audio_handle_lock = 0;

static void jni_audio_handle_set(uintptr_t handle, int channels) {
    if (handle == 0) {
        return;
    }
    while (__atomic_exchange_n(&jni_audio_handle_lock, 1, __ATOMIC_ACQUIRE) != 0) {}
    int free_idx = -1;
    for (int i = 0; i < JNI_AUDIO_HANDLE_MAX; i++) {
        if (jni_audio_handles[i].handle == handle) {
            jni_audio_handles[i].channels = channels;
            __atomic_store_n(&jni_audio_handle_lock, 0, __ATOMIC_RELEASE);
            return;
        }
        if (jni_audio_handles[i].handle == 0 && free_idx < 0) {
            free_idx = i;
        }
    }
    if (free_idx >= 0) {
        jni_audio_handles[free_idx].handle = handle;
        jni_audio_handles[free_idx].channels = channels;
    }
    __atomic_store_n(&jni_audio_handle_lock, 0, __ATOMIC_RELEASE);
}

static int jni_audio_handle_get(uintptr_t handle) {
    if (handle == 0) {
        return 0;
    }
    while (__atomic_exchange_n(&jni_audio_handle_lock, 1, __ATOMIC_ACQUIRE) != 0) {}
    int channels = 0;
    for (int i = 0; i < JNI_AUDIO_HANDLE_MAX; i++) {
        if (jni_audio_handles[i].handle == handle) {
            channels = jni_audio_handles[i].channels;
            break;
        }
    }
    __atomic_store_n(&jni_audio_handle_lock, 0, __ATOMIC_RELEASE);
    return channels;
}

static void jni_audio_handle_remove(uintptr_t handle) {
    if (handle == 0) {
        return;
    }
    while (__atomic_exchange_n(&jni_audio_handle_lock, 1, __ATOMIC_ACQUIRE) != 0) {}
    for (int i = 0; i < JNI_AUDIO_HANDLE_MAX; i++) {
        if (jni_audio_handles[i].handle == handle) {
            jni_audio_handles[i].handle = 0;
            jni_audio_handles[i].channels = 0;
            break;
        }
    }
    __atomic_store_n(&jni_audio_handle_lock, 0, __ATOMIC_RELEASE);
}

/* ---- com.ocriscv.display.NativeVideoBridge ---- */

JNIEXPORT jboolean JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeIsH264Supported(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativePackXrgbToRgbaDirect(
    JNIEnv *env,
    jclass cls,
    jintArray srcXrgb,
    jint srcOffset,
    jint width,
    jint height,
    jint srcStride,
    jobject dstRgbaDirect) {
    (void)cls;
    if (!srcXrgb || !dstRgbaDirect || width <= 0 || height <= 0 || srcOffset < 0 || srcStride < width) {
        return JNI_FALSE;
    }
    uint8_t *dst = (uint8_t *)(*env)->GetDirectBufferAddress(env, dstRgbaDirect);
    jlong dst_cap = (*env)->GetDirectBufferCapacity(env, dstRgbaDirect);
    if (!dst || dst_cap < (jlong)width * (jlong)height * 4) {
        return JNI_FALSE;
    }
    jsize src_len = (*env)->GetArrayLength(env, srcXrgb);
    jlong needed_src = (jlong)srcOffset + (jlong)(height - 1) * (jlong)srcStride + (jlong)width;
    if (needed_src > (jlong)src_len) {
        return JNI_FALSE;
    }
    jint *src = (jint *)(*env)->GetPrimitiveArrayCritical(env, srcXrgb, NULL);
    if (!src) {
        return JNI_FALSE;
    }
    aerovm_pack_xrgb_to_rgba_sse2((const uint32_t *)(src + srcOffset), (int)width, (int)height, (int)srcStride, dst);
    (*env)->ReleasePrimitiveArrayCritical(env, srcXrgb, src, JNI_ABORT);
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeCreateH264Encoder(
    JNIEnv *env,
    jclass cls,
    jint width,
    jint height,
    jint qp) {
    (void)env;
    (void)cls;
    aerovm_h264_encoder_t *enc = aerovm_h264_encoder_create((int)width, (int)height, (int)qp);
    return (jlong)(uintptr_t)enc;
}

JNIEXPORT void JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeDestroyH264Encoder(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    aerovm_h264_encoder_destroy((aerovm_h264_encoder_t *)(uintptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeEncodeH264Frame(
    JNIEnv *env,
    jclass cls,
    jlong handle,
    jintArray xrgbPixels,
    jint width,
    jint height,
    jboolean forceIdr,
    jint qp,
    jbyteArray outAnnexB) {
    (void)cls;
    aerovm_h264_encoder_t *enc = (aerovm_h264_encoder_t *)(uintptr_t)handle;
    if (!enc || !xrgbPixels || !outAnnexB || width <= 0 || height <= 0) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jsize px_len = (*env)->GetArrayLength(env, xrgbPixels);
    jsize out_cap = (*env)->GetArrayLength(env, outAnnexB);
    if ((jlong)px_len < (jlong)width * (jlong)height || out_cap <= 0) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jint *px = (*env)->GetIntArrayElements(env, xrgbPixels, NULL);
    if (!px) {
        return AEROVM_H264_ERR_NOMEM;
    }
    jbyte *out = (*env)->GetByteArrayElements(env, outAnnexB, NULL);
    if (!out) {
        (*env)->ReleaseIntArrayElements(env, xrgbPixels, px, JNI_ABORT);
        return AEROVM_H264_ERR_NOMEM;
    }
    int rc = aerovm_h264_encoder_encode_xrgb(
        enc, (const uint32_t *)px, (int)width, (int)height,
        forceIdr ? 1 : 0, (int)qp, (uint8_t *)out, (int)out_cap);
    (*env)->ReleaseIntArrayElements(env, xrgbPixels, px, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, outAnnexB, out, rc > 0 ? 0 : JNI_ABORT);
    return (jint)rc;
}

JNIEXPORT jlong JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeCreateH264Decoder(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    aerovm_h264_decoder_t *dec = aerovm_h264_decoder_create();
    return (jlong)(uintptr_t)dec;
}

JNIEXPORT void JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeDestroyH264Decoder(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    aerovm_h264_decoder_destroy((aerovm_h264_decoder_t *)(uintptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeDecodeH264ToRgbaDirect(
    JNIEnv *env,
    jclass cls,
    jlong handle,
    jbyteArray annexB,
    jint offset,
    jint length,
    jobject dstRgbaDirect,
    jintArray outDims2) {
    (void)cls;
    aerovm_h264_decoder_t *dec = (aerovm_h264_decoder_t *)(uintptr_t)handle;
    if (!dec || !annexB || !dstRgbaDirect || offset < 0 || length <= 0) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jsize arr_len = (*env)->GetArrayLength(env, annexB);
    if ((jlong)offset + (jlong)length > (jlong)arr_len) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    uint8_t *dst = (uint8_t *)(*env)->GetDirectBufferAddress(env, dstRgbaDirect);
    jlong dst_cap = (*env)->GetDirectBufferCapacity(env, dstRgbaDirect);
    if (!dst || dst_cap <= 0 || dst_cap > (jlong)INT_MAX) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jbyte *src = (*env)->GetByteArrayElements(env, annexB, NULL);
    if (!src) {
        return AEROVM_H264_ERR_NOMEM;
    }
    int w = 0, h = 0;
    int rc = aerovm_h264_decoder_decode_nal_stream(dec, (const uint8_t *)(src + offset), (int)length, &w, &h);
    (*env)->ReleaseByteArrayElements(env, annexB, src, JNI_ABORT);
    if (rc == 1) {
        int conv_rc = aerovm_h264_decoder_to_rgba(dec, dst, (int)dst_cap);
        if (conv_rc != AEROVM_H264_OK) {
            return (jint)conv_rc;
        }
        if (outDims2 && (*env)->GetArrayLength(env, outDims2) >= 2) {
            jint dims[2] = { (jint)w, (jint)h };
            (*env)->SetIntArrayRegion(env, outDims2, 0, 2, dims);
        }
    }
    return (jint)rc;
}

JNIEXPORT jint JNICALL
Java_com_ocriscv_display_NativeVideoBridge_nativeDecodeH264ToXrgb(
    JNIEnv *env,
    jclass cls,
    jlong handle,
    jbyteArray annexB,
    jint offset,
    jint length,
    jintArray dstXrgb,
    jintArray outDims2) {
    (void)cls;
    aerovm_h264_decoder_t *dec = (aerovm_h264_decoder_t *)(uintptr_t)handle;
    if (!dec || !annexB || !dstXrgb || offset < 0 || length <= 0) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jsize arr_len = (*env)->GetArrayLength(env, annexB);
    if ((jlong)offset + (jlong)length > (jlong)arr_len) {
        return AEROVM_H264_ERR_INVALID_ARG;
    }
    jsize dst_cap = (*env)->GetArrayLength(env, dstXrgb);
    jbyte *src = (*env)->GetByteArrayElements(env, annexB, NULL);
    if (!src) {
        return AEROVM_H264_ERR_NOMEM;
    }
    int w = 0, h = 0;
    int rc = aerovm_h264_decoder_decode_nal_stream(dec, (const uint8_t *)(src + offset), (int)length, &w, &h);
    (*env)->ReleaseByteArrayElements(env, annexB, src, JNI_ABORT);
    if (rc == 1) {
        jint *dst = (*env)->GetIntArrayElements(env, dstXrgb, NULL);
        if (!dst) {
            return AEROVM_H264_ERR_NOMEM;
        }
        int conv_rc = aerovm_h264_decoder_to_xrgb(dec, (uint32_t *)dst, (int)dst_cap);
        (*env)->ReleaseIntArrayElements(env, dstXrgb, dst, conv_rc == AEROVM_H264_OK ? 0 : JNI_ABORT);
        if (conv_rc != AEROVM_H264_OK) {
            return (jint)conv_rc;
        }
        if (outDims2 && (*env)->GetArrayLength(env, outDims2) >= 2) {
            jint dims[2] = { (jint)w, (jint)h };
            (*env)->SetIntArrayRegion(env, outDims2, 0, 2, dims);
        }
    }
    return (jint)rc;
}

/* ---- com.ocriscv.audio.NativeAudioBridge ---- */

JNIEXPORT jint JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeGetVersion(JNIEnv *env, jclass cls) {
    (void)env;
    (void)cls;
    return (jint)aerovm_opus_get_version();
}

JNIEXPORT jlong JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeCreateEncoder(
    JNIEnv *env, jclass cls, jint sampleRate, jint channels, jint bitrateBps
) {
    (void)env;
    (void)cls;
    aerovm_opus_encoder_t *enc = aerovm_opus_encoder_create((int)sampleRate, (int)channels, (int)bitrateBps);
    if (enc != NULL) {
        jni_audio_handle_set((uintptr_t)enc, (int)channels);
    }
    return (jlong)(uintptr_t)enc;
}

JNIEXPORT void JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeDestroyEncoder(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    jni_audio_handle_remove((uintptr_t)handle);
    aerovm_opus_encoder_destroy((aerovm_opus_encoder_t *)(uintptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeEncodeFrame(
    JNIEnv *env, jclass cls, jlong handle,
    jshortArray pcmIn, jint pcmOffset, jint frameSamplesPerCh,
    jbyteArray outBuf, jint outOffset, jint outMaxLen
) {
    (void)cls;
    aerovm_opus_encoder_t *enc = (aerovm_opus_encoder_t *)(uintptr_t)handle;
    if (!enc || !pcmIn || !outBuf || pcmOffset < 0 || frameSamplesPerCh <= 0 ||
        outOffset < 0 || outMaxLen <= 0) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }
    int channels = jni_audio_handle_get((uintptr_t)handle);
    if (channels <= 0) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }
    jsize pcm_arr_len = (*env)->GetArrayLength(env, pcmIn);
    jsize out_arr_len = (*env)->GetArrayLength(env, outBuf);
    int64_t pcm_needed = (int64_t)pcmOffset + (int64_t)frameSamplesPerCh * (int64_t)channels;
    int64_t out_needed = (int64_t)outOffset + (int64_t)outMaxLen;
    if (pcm_needed > (int64_t)pcm_arr_len || out_needed > (int64_t)out_arr_len) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }

    jshort *pcm_ptr = (*env)->GetShortArrayElements(env, pcmIn, NULL);
    if (!pcm_ptr) return AEROVM_OPUS_ERR_NOMEM;
    jbyte *out_ptr = (*env)->GetByteArrayElements(env, outBuf, NULL);
    if (!out_ptr) {
        (*env)->ReleaseShortArrayElements(env, pcmIn, pcm_ptr, JNI_ABORT);
        return AEROVM_OPUS_ERR_NOMEM;
    }

    int rc = aerovm_opus_encoder_encode(
        enc,
        (const int16_t *)(pcm_ptr + pcmOffset),
        (int)frameSamplesPerCh,
        (uint8_t *)(out_ptr + outOffset),
        (int)outMaxLen);

    (*env)->ReleaseShortArrayElements(env, pcmIn, pcm_ptr, JNI_ABORT);
    (*env)->ReleaseByteArrayElements(env, outBuf, out_ptr, rc > 0 ? 0 : JNI_ABORT);
    return (jint)rc;
}

JNIEXPORT jlong JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeCreateDecoder(
    JNIEnv *env, jclass cls, jint sampleRate, jint channels
) {
    (void)env;
    (void)cls;
    aerovm_opus_decoder_t *dec = aerovm_opus_decoder_create((int)sampleRate, (int)channels);
    if (dec != NULL) {
        jni_audio_handle_set((uintptr_t)dec, (int)channels);
    }
    return (jlong)(uintptr_t)dec;
}

JNIEXPORT void JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeDestroyDecoder(JNIEnv *env, jclass cls, jlong handle) {
    (void)env;
    (void)cls;
    jni_audio_handle_remove((uintptr_t)handle);
    aerovm_opus_decoder_destroy((aerovm_opus_decoder_t *)(uintptr_t)handle);
}

JNIEXPORT jint JNICALL
Java_com_ocriscv_audio_NativeAudioBridge_nativeDecodeFrame(
    JNIEnv *env, jclass cls, jlong handle,
    jbyteArray inBuf, jint inOffset, jint inLen,
    jshortArray pcmOut, jint pcmOffset, jint maxSamplesPerCh
) {
    (void)cls;
    aerovm_opus_decoder_t *dec = (aerovm_opus_decoder_t *)(uintptr_t)handle;
    if (!dec || !pcmOut || pcmOffset < 0 || maxSamplesPerCh <= 0) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }
    int channels = jni_audio_handle_get((uintptr_t)handle);
    if (channels <= 0) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }
    jsize pcm_arr_len = (*env)->GetArrayLength(env, pcmOut);
    int64_t pcm_needed = (int64_t)pcmOffset + (int64_t)maxSamplesPerCh * (int64_t)channels;
    if (pcm_needed > (int64_t)pcm_arr_len) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }

    jbyte *in_ptr = NULL;
    const uint8_t *in_slice = NULL;
    int eff_len = 0;
    if (inBuf != NULL && inLen > 0) {
        if (inOffset < 0) return AEROVM_OPUS_ERR_INVALID_ARG;
        jsize in_arr_len = (*env)->GetArrayLength(env, inBuf);
        if ((int64_t)inOffset + (int64_t)inLen > (int64_t)in_arr_len) {
            return AEROVM_OPUS_ERR_INVALID_ARG;
        }
        in_ptr = (*env)->GetByteArrayElements(env, inBuf, NULL);
        if (!in_ptr) return AEROVM_OPUS_ERR_NOMEM;
        in_slice = (const uint8_t *)(in_ptr + inOffset);
        eff_len = (int)inLen;
    } else if (inLen < 0) {
        return AEROVM_OPUS_ERR_INVALID_ARG;
    }

    jshort *pcm_ptr = (*env)->GetShortArrayElements(env, pcmOut, NULL);
    if (!pcm_ptr) {
        if (in_ptr) (*env)->ReleaseByteArrayElements(env, inBuf, in_ptr, JNI_ABORT);
        return AEROVM_OPUS_ERR_NOMEM;
    }

    int rc = aerovm_opus_decoder_decode(
        dec, in_slice, eff_len, (int16_t *)(pcm_ptr + pcmOffset), (int)maxSamplesPerCh);

    if (in_ptr) {
        (*env)->ReleaseByteArrayElements(env, inBuf, in_ptr, JNI_ABORT);
    }
    (*env)->ReleaseShortArrayElements(env, pcmOut, pcm_ptr, rc > 0 ? 0 : JNI_ABORT);
    return (jint)rc;
}

#endif /* OCRISCV_JNI_MEDIA_H */
