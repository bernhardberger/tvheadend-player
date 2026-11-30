package at.bernhardberger.tvhplayer.video.ffmpeg;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.SimpleDecoder;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import java.nio.ByteBuffer;
import java.util.List;

/** Software H.264 and MPEG-2 decoding for the touch app. */
@UnstableApi
public final class FfmpegVideoDecoder
        extends SimpleDecoder<DecoderInputBuffer, VideoDecoderOutputBuffer, DecoderException> {
    private static final boolean AVAILABLE = loadLibrary();

    /** YUV output carrying the field order of this picture, not the track. */
    public static final class Picture extends VideoDecoderOutputBuffer {
        public boolean interlaced;
        public boolean topFieldFirst;

        private Picture(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }
    }

    private final Format format;
    private final boolean mpeg2;
    // JNI picture metadata: width, height, Y stride, UV stride, PTS (µs), interlaced, TFF.
    private final long[] info;
    private long handle;
    private boolean firstSamplePending;

    public static boolean isAvailable() {
        return AVAILABLE;
    }

    private static boolean loadLibrary() {
        try {
            System.loadLibrary("ffmpegvideo");
            return true;
        } catch (LinkageError | SecurityException error) {
            return false;
        }
    }

    public FfmpegVideoDecoder(Format format, int inputSize, int threadCount) throws DecoderException {
        super(new DecoderInputBuffer[8], new VideoDecoderOutputBuffer[8]);
        boolean opened = false;
        try {
            this.format = format;
            mpeg2 = MimeTypes.VIDEO_MPEG2.equals(format.sampleMimeType);
            if (!mpeg2 && !MimeTypes.VIDEO_H264.equals(format.sampleMimeType)) {
                throw new DecoderException("Unsupported FFmpeg video format");
            }
            if (!AVAILABLE) throw new DecoderException("FFmpeg video library unavailable");
            if (inputSize < 0 || threadCount <= 0) throw new DecoderException("Invalid decoder options");
            info = new long[7];
            handle = nativeOpen(mpeg2, initializationData(format.initializationData), threadCount);
            if (handle == 0) throw new DecoderException("Could not open FFmpeg video decoder");
            setInitialInputBufferSize(inputSize);
            opened = true;
        } catch (LinkageError error) {
            throw new DecoderException("FFmpeg video JNI unavailable", error);
        } finally {
            if (!opened) release();
        }
    }

    @Nullable
    private static byte[] initializationData(List<byte[]> parts) throws DecoderException {
        long size = 0;
        for (byte[] part : parts) size += part.length;
        if (size == 0) return null;
        if (size > Integer.MAX_VALUE) throw new DecoderException("FFmpeg video initialization data too large");
        byte[] data = new byte[(int) size];
        int offset = 0;
        for (byte[] part : parts) {
            System.arraycopy(part, 0, data, offset, part.length);
            offset += part.length;
        }
        return data;
    }

    @Override
    public String getName() {
        return mpeg2 ? "FFmpeg mpeg2video" : "FFmpeg h264";
    }

    @Override
    protected DecoderInputBuffer createInputBuffer() {
        return new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
    }

    @Override
    protected VideoDecoderOutputBuffer createOutputBuffer() {
        return new Picture(this::releaseOutputBuffer);
    }

    @Override
    protected DecoderException createUnexpectedDecodeException(Throwable error) {
        return new DecoderException("Unexpected FFmpeg video decode error", error);
    }

    @Nullable
    @Override
    protected synchronized DecoderException decode(
            DecoderInputBuffer input, VideoDecoderOutputBuffer output, boolean reset) {
        output.shouldBeSkipped = true;
        if (handle == 0) return null;
        if (reset) {
            nativeFlush(handle);
            firstSamplePending = false;
        }
        firstSamplePending |= input.isFirstSample();
        ByteBuffer data = input.data;
        if (data == null || !nativeDecode(handle, data, data.position(), data.remaining(), input.timeUs, info)) {
            return null;
        }

        // Frame threading/reordering means the output may belong to an earlier sample.
        long pts = info[4];
        ByteBuffer[] planes = null;
        boolean copied;
        try {
            if (isAtLeastOutputStartTimeUs(pts)) {
                output.init(pts, C.VIDEO_OUTPUT_MODE_YUV, null);
                if (output.initForYuvFrame((int) info[0], (int) info[1], (int) info[2], (int) info[3],
                        info[1] > 576 ? VideoDecoderOutputBuffer.COLORSPACE_BT709
                                      : VideoDecoderOutputBuffer.COLORSPACE_BT601)) {
                    planes = output.yuvPlanes;
                }
            }
        } finally {
            // Null planes discard the retained native frame instead of copying.
            copied = planes != null
                    ? nativeCopy(handle, planes[0], planes[1], planes[2])
                    : nativeCopy(handle, null, null, null);
        }
        if (!copied) return null;
        Picture picture = (Picture) output;
        picture.interlaced = info[5] != 0;
        picture.topFieldFirst = info[6] != 0;
        output.format = format;
        output.shouldBeSkipped = false;
        if (firstSamplePending) {
            output.addFlag(C.BUFFER_FLAG_FIRST_SAMPLE);
            firstSamplePending = false;
        }
        return null;
    }

    @Override
    public void release() {
        super.release();
        // SimpleDecoder's join can return early on interruption. Wait for any
        // in-flight native calls, even in that case, before freeing the handle.
        synchronized (this) {
            if (handle != 0) {
                nativeClose(handle);
                handle = 0;
            }
        }
    }

    private static native long nativeOpen(boolean mpeg2, @Nullable byte[] extra, int threads);

    private static native void nativeFlush(long handle);

    private static native void nativeClose(long handle);

    private static native boolean nativeDecode(
            long handle, ByteBuffer input, int offset, int size, long timeUs, long[] info);

    private static native boolean nativeCopy(
            long handle, @Nullable ByteBuffer y, @Nullable ByteBuffer u, @Nullable ByteBuffer v);
}
