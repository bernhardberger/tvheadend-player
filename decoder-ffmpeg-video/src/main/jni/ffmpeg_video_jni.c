#include <android/log.h>
#include <jni.h>
#include <limits.h>
#include <pthread.h>
#include <string.h>

#include "libavcodec/avcodec.h"
#include "libavutil/log.h"
#include "libavutil/mem.h"

#define JNI_METHOD(result, name) \
    JNIEXPORT result JNICALL Java_at_bernhardberger_tvhplayer_video_ffmpeg_FfmpegVideoDecoder_##name
#define INFO_LENGTH 7

typedef struct Decoder {
    AVCodecContext *codec;
    AVPacket *packet;
    AVFrame *frame;
    unsigned warnings;
    jlong id;
    struct Decoder *next;
} Decoder;

// Java's decoder thread owns decode/flush/copy; release joins it before close.
// Use opaque IDs so zero, bogus, and closed handles cannot dereference pointers.
static pthread_mutex_t registry_lock = PTHREAD_MUTEX_INITIALIZER;
static Decoder *decoders;
static jlong last_id;

static Decoder *find_decoder(jlong id) {
    if (id <= 0) return NULL;
    pthread_mutex_lock(&registry_lock);
    Decoder *decoder = decoders;
    while (decoder && decoder->id != id) decoder = decoder->next;
    pthread_mutex_unlock(&registry_lock);
    return decoder;
}

static void free_decoder(Decoder *decoder) {
    avcodec_free_context(&decoder->codec);
    av_packet_free(&decoder->packet);
    av_frame_free(&decoder->frame);
    av_free(decoder);
}

static void warn(Decoder *decoder, const char *message) {
    if (decoder->warnings < 8) {
        ++decoder->warnings;
        __android_log_write(ANDROID_LOG_WARN, "FfmpegVideoDecoder", message);
    }
}

static void quiet_ffmpeg(void) {
    // This copy of FFmpeg is private to this .so; the audio decoder is unaffected.
    av_log_set_level(AV_LOG_QUIET);
}

JNI_METHOD(jlong, nativeOpen)(JNIEnv *env, jclass clazz, jboolean mpeg2,
                              jbyteArray extra, jint threads) {
    static pthread_once_t log_setup = PTHREAD_ONCE_INIT;
    pthread_once(&log_setup, quiet_ffmpeg);
    if (threads <= 0) return 0;
    const AVCodec *codec = avcodec_find_decoder(mpeg2 ? AV_CODEC_ID_MPEG2VIDEO : AV_CODEC_ID_H264);
    if (!codec) return 0;
    Decoder *decoder = av_mallocz(sizeof(*decoder));
    if (!decoder) return 0;

    decoder->codec = avcodec_alloc_context3(codec);
    decoder->packet = av_packet_alloc();
    decoder->frame = av_frame_alloc();
    if (!decoder->codec || !decoder->packet || !decoder->frame) goto fail;
    decoder->codec->thread_count = threads;
    decoder->codec->thread_type = FF_THREAD_FRAME;
    decoder->codec->pkt_timebase = (AVRational){1, 1000000};
    jint size = extra ? (*env)->GetArrayLength(env, extra) : 0;
    if (size > INT_MAX - AV_INPUT_BUFFER_PADDING_SIZE) goto fail;
    if (size > 0) {
        decoder->codec->extradata = av_mallocz(size + AV_INPUT_BUFFER_PADDING_SIZE);
        if (!decoder->codec->extradata) goto fail;
        decoder->codec->extradata_size = size;
        (*env)->GetByteArrayRegion(env, extra, 0, size, (jbyte *)decoder->codec->extradata);
        if ((*env)->ExceptionCheck(env)) goto fail;
    }
    if (avcodec_open2(decoder->codec, codec, NULL) < 0) goto fail;

    pthread_mutex_lock(&registry_lock);
    if (last_id == INT64_MAX) {
        pthread_mutex_unlock(&registry_lock);
        goto fail;
    }
    decoder->id = ++last_id;
    decoder->next = decoders;
    decoders = decoder;
    pthread_mutex_unlock(&registry_lock);
    return decoder->id;

fail:
    free_decoder(decoder);
    return 0;
}

JNI_METHOD(void, nativeFlush)(JNIEnv *env, jclass clazz, jlong id) {
    Decoder *decoder = find_decoder(id);
    if (!decoder) return;
    avcodec_flush_buffers(decoder->codec);
    av_frame_unref(decoder->frame);
}

JNI_METHOD(void, nativeClose)(JNIEnv *env, jclass clazz, jlong id) {
    pthread_mutex_lock(&registry_lock);
    Decoder **entry = &decoders;
    while (*entry && (*entry)->id != id) entry = &(*entry)->next;
    Decoder *decoder = *entry;
    if (decoder) *entry = decoder->next;
    pthread_mutex_unlock(&registry_lock);
    if (decoder) free_decoder(decoder);
}

static int receive(Decoder *decoder) {
    int result = avcodec_receive_frame(decoder->codec, decoder->frame);
    if (result < 0 && result != AVERROR(EAGAIN) && result != AVERROR_EOF) {
        warn(decoder, "Skipping invalid decoded data");
    }
    return result;
}

static int half_rounded_up(int value) {
    return value / 2 + value % 2;
}

static int plane_stride(const AVFrame *frame, int plane) {
    int stride = frame->linesize[plane];
    return stride == INT_MIN ? 0 : FFABS(stride);
}

JNI_METHOD(jboolean, nativeDecode)(JNIEnv *env, jclass clazz, jlong id, jobject input,
                                   jint offset, jint size, jlong time_us, jlongArray info) {
    Decoder *decoder = find_decoder(id);
    if (!decoder) return JNI_FALSE;
    AVFrame *frame = decoder->frame;
    av_frame_unref(frame);
    if (!input || offset < 0 || size <= 0 || size > INT_MAX - AV_INPUT_BUFFER_PADDING_SIZE
            || !info || (*env)->GetArrayLength(env, info) < INFO_LENGTH) return JNI_FALSE;
    const uint8_t *data = (*env)->GetDirectBufferAddress(env, input);
    if (!data || (*env)->GetDirectBufferCapacity(env, input) < (jlong)offset + size) return JNI_FALSE;

    // FFmpeg requires zeroed padding beyond the packet and can retain a ref on send.
    AVPacket *packet = decoder->packet;
    if (av_new_packet(packet, size) < 0) {
        warn(decoder, "Could not allocate video packet");
        return JNI_FALSE;
    }
    memcpy(packet->data, data + offset, size);
    packet->pts = time_us;
    int result = avcodec_send_packet(decoder->codec, packet);
    int got_picture = 0;
    if (result == AVERROR(EAGAIN)) {
        got_picture = receive(decoder) == 0;
        result = avcodec_send_packet(decoder->codec, packet);
    }
    av_packet_unref(packet);
    if (result < 0) warn(decoder, "Skipping unaccepted video packet");
    if (!got_picture && receive(decoder) != 0) return JNI_FALSE;

    int y_stride = plane_stride(frame, 0);
    int uv_stride = plane_stride(frame, 1);
    int chroma_width = half_rounded_up(frame->width);
    int64_t pts = frame->pts != AV_NOPTS_VALUE ? frame->pts : frame->best_effort_timestamp;
    if ((frame->format != AV_PIX_FMT_YUV420P && frame->format != AV_PIX_FMT_YUVJ420P)
            || (frame->flags & AV_FRAME_FLAG_CORRUPT) || frame->decode_error_flags
            || frame->width <= 0 || frame->height <= 0 || pts == AV_NOPTS_VALUE
            || !frame->data[0] || !frame->data[1] || !frame->data[2]
            || y_stride < frame->width || uv_stride < chroma_width
            || plane_stride(frame, 2) < chroma_width) {
        warn(decoder, "Skipping unsupported or damaged video picture");
        av_frame_unref(frame);
        return JNI_FALSE;
    }
    jlong values[INFO_LENGTH] = {frame->width, frame->height, y_stride, uv_stride, pts,
                                 frame->interlaced_frame, frame->top_field_first};
    (*env)->SetLongArrayRegion(env, info, 0, INFO_LENGTH, values);
    if ((*env)->ExceptionCheck(env)) {
        av_frame_unref(frame);
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNI_METHOD(jboolean, nativeCopy)(JNIEnv *env, jclass clazz, jlong id,
                                 jobject y, jobject u, jobject v) {
    Decoder *decoder = find_decoder(id);
    if (!decoder) return JNI_FALSE;
    AVFrame *frame = decoder->frame;
    jboolean copied = JNI_FALSE;
    if (!frame->data[0] || !y || !u || !v) goto done;
    jobject planes[] = {y, u, v};
    uint8_t *dest[3];
    for (int i = 0; i < 3; i++) {
        int rows = i ? half_rounded_up(frame->height) : frame->height;
        int stride = plane_stride(frame, i ? 1 : 0);
        dest[i] = (*env)->GetDirectBufferAddress(env, planes[i]);
        if (!dest[i] || (*env)->GetDirectBufferCapacity(env, planes[i]) < (jlong)rows * stride) {
            goto done;
        }
    }
    for (int i = 0; i < 3; i++) {
        int rows = i ? half_rounded_up(frame->height) : frame->height;
        int width = i ? half_rounded_up(frame->width) : frame->width;
        int stride = plane_stride(frame, i ? 1 : 0);
        for (int row = 0; row < rows; row++) {
            uint8_t *out = dest[i] + (size_t)row * stride;
            memcpy(out, frame->data[i] + (ptrdiff_t)row * frame->linesize[i], width);
            memset(out + width, 0, stride - width);
        }
    }
    copied = JNI_TRUE;
done:
    av_frame_unref(frame);
    return copied;
}
