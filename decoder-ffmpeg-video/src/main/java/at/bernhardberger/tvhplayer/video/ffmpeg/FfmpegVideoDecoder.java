package at.bernhardberger.tvhplayer.video.ffmpeg;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.Decoder;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.DecoderInputBuffer;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.Executor;

/** Software H.264 and MPEG-2 decoding for the touch app. */
@UnstableApi
public final class FfmpegVideoDecoder
        implements Decoder<DecoderInputBuffer, FfmpegVideoDecoder.Picture, DecoderException> {
    private static final boolean AVAILABLE = loadLibrary();
    private static final int BUFFER_COUNT = 8;
    // Keep these results in sync with nativeDecode and nativeDrain.
    private static final int NATIVE_ERROR = -1;
    private static final int PICTURE = 1;
    private static final int SKIPPED = 2;
    private static final int DRAIN_END = 4;
    private static final int INPUT_SKIPPED = 8;

    /** YUV output carrying the field order of this picture, not the track. */
    public static final class Picture extends VideoDecoderOutputBuffer {
        public boolean interlaced;
        public boolean topFieldFirst;
        /** Signalled Media3 colour range, or {@link Format#NO_VALUE}. */
        public int colorRange = Format.NO_VALUE;
        /** Signalled Media3 matrix, or {@link Format#NO_VALUE}; {@link #colorspace} has the fallback. */
        public int colorSpace = Format.NO_VALUE;

        private Picture(Owner<VideoDecoderOutputBuffer> owner) {
            super(owner);
        }
    }

    private final Format format;
    private final boolean mpeg2;
    private final long handle;
    private final Thread decodeThread;

    // The renderer and decode thread exchange only pooled buffers under this lock.
    private final Object lock = new Object();
    private final ArrayDeque<DecoderInputBuffer> freeInputs = new ArrayDeque<>(BUFFER_COUNT);
    private final ArrayDeque<DecoderInputBuffer> queuedInputs = new ArrayDeque<>(BUFFER_COUNT);
    private final ArrayDeque<Picture> freeOutputs = new ArrayDeque<>(BUFFER_COUNT);
    private final ArrayDeque<Picture> queuedOutputs = new ArrayDeque<>(BUFFER_COUNT);
    @Nullable private DecoderInputBuffer dequeuedInput;
    @Nullable private DecoderException failure;
    @Nullable private Callback callback;
    @Nullable private Executor callbackExecutor;
    private long outputStartTimeUs = C.TIME_UNSET;
    private boolean resetPending;
    private boolean released;

    // Worker-owned, including all native calls after construction.
    // JNI picture metadata: width, height, Y stride, UV stride, PTS (µs), interlaced, TFF, range, matrix.
    private final long[] info = new long[9];
    private boolean firstSamplePending;
    private int pendingInputCount;
    private int skippedOutputBufferCount;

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
        this.format = format;
        mpeg2 = MimeTypes.VIDEO_MPEG2.equals(format.sampleMimeType);
        if (!mpeg2 && !MimeTypes.VIDEO_H264.equals(format.sampleMimeType)) {
            throw new DecoderException("Unsupported FFmpeg video format");
        }
        if (!AVAILABLE) throw new DecoderException("FFmpeg video library unavailable");
        if (inputSize < 0 || threadCount <= 0) throw new DecoderException("Invalid decoder options");
        for (int i = 0; i < BUFFER_COUNT; i++) {
            DecoderInputBuffer input = new DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_DIRECT);
            input.ensureSpaceForWrite(inputSize);
            freeInputs.addLast(input);
            freeOutputs.addLast(new Picture(this::releaseOutputBuffer));
        }
        decodeThread = new Thread(this::run, "FFmpegVideoDecoder");
        try {
            handle = nativeOpen(mpeg2, initializationData(format.initializationData), threadCount);
        } catch (LinkageError error) {
            throw new DecoderException("FFmpeg video JNI unavailable", error);
        }
        if (handle == 0) throw new DecoderException("Could not open FFmpeg video decoder");
        try {
            decodeThread.start();
        } catch (RuntimeException | Error error) {
            nativeClose(handle);
            throw error;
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
    public void setOutputStartTimeUs(long outputStartTimeUs) {
        synchronized (lock) {
            if (freeInputs.size() != BUFFER_COUNT && !resetPending) {
                throw new IllegalStateException("Set output start time before queuing input");
            }
            this.outputStartTimeUs = outputStartTimeUs;
        }
    }

    @Override
    public void setCallback(@Nullable Callback callback, @Nullable Executor executor) {
        synchronized (lock) {
            this.callback = callback;
            callbackExecutor = executor;
        }
    }

    private boolean isRegistered(Callback listener, Executor executor) {
        synchronized (lock) {
            return !released && callback == listener && callbackExecutor == executor;
        }
    }

    private void notifyBufferAvailable(@Nullable Callback listener, @Nullable Executor executor, boolean input) {
        if (listener == null || executor == null || !isRegistered(listener, executor)) return;
        executor.execute(() -> {
            if (!isRegistered(listener, executor)) return;
            if (input) listener.onInputBufferAvailable();
            else listener.onOutputBufferAvailable();
        });
    }

    @Nullable
    @Override
    public DecoderInputBuffer dequeueInputBuffer() throws DecoderException {
        synchronized (lock) {
            if (failure != null) throw failure;
            if (dequeuedInput != null) throw new IllegalStateException("Input already dequeued");
            dequeuedInput = freeInputs.pollFirst();
            return dequeuedInput;
        }
    }

    @Override
    public void queueInputBuffer(DecoderInputBuffer input) throws DecoderException {
        synchronized (lock) {
            if (failure != null) throw failure;
            if (input != dequeuedInput) throw new IllegalArgumentException("Input was not dequeued");
            queuedInputs.addLast(input);
            dequeuedInput = null;
            lock.notifyAll();
        }
    }

    @Nullable
    @Override
    public Picture dequeueOutputBuffer() throws DecoderException {
        synchronized (lock) {
            Picture output = queuedOutputs.pollFirst();
            if (output == null && failure != null) throw failure;
            return output;
        }
    }

    private void releaseOutputBuffer(VideoDecoderOutputBuffer output) {
        synchronized (lock) {
            output.clear();
            if (!released) {
                freeOutputs.addLast((Picture) output);
                lock.notifyAll();
            }
        }
    }

    // Called with lock held.
    private void recycleInput(DecoderInputBuffer input) {
        input.clear();
        freeInputs.addLast(input);
    }

    @Override
    public void flush() {
        synchronized (lock) {
            resetPending = true;
            if (dequeuedInput != null) {
                recycleInput(dequeuedInput);
                dequeuedInput = null;
            }
            while (!queuedInputs.isEmpty()) recycleInput(queuedInputs.removeFirst());
            while (!queuedOutputs.isEmpty()) queuedOutputs.removeFirst().release();
        }
    }

    private void run() {
        try {
            while (decodeNext()) {
                // One packet or one drain step per turn.
            }
        } catch (InterruptedException | RuntimeException | OutOfMemoryError | LinkageError error) {
            Callback listener;
            Executor executor;
            synchronized (lock) {
                if (released) return;
                failure = new DecoderException("Unexpected FFmpeg video decode error", error);
                listener = callback;
                executor = callbackExecutor;
            }
            notifyBufferAvailable(listener, executor, false);
        } finally {
            nativeClose(handle);
        }
    }

    private boolean decodeNext() throws InterruptedException {
        DecoderInputBuffer input;
        Picture output;
        boolean eos;
        boolean reset;
        long startTimeUs;
        synchronized (lock) {
            while (!released && (queuedInputs.isEmpty() || freeOutputs.isEmpty())) lock.wait();
            if (released) return false;
            // Keep EOS at the head until EOF so every picture gets its own pool
            // buffer and the renderer can consume them before the EOS output.
            eos = queuedInputs.getFirst().isEndOfStream();
            input = eos ? null : queuedInputs.removeFirst();
            output = freeOutputs.removeFirst();
            reset = resetPending;
            resetPending = false;
            startTimeUs = outputStartTimeUs;
        }

        boolean ready = false;
        DecoderException decodeFailure = null;
        try {
            if (reset) {
                nativeFlush(handle);
                firstSamplePending = false;
                pendingInputCount = 0;
                skippedOutputBufferCount = 0;
            }
            ready = input == null ? drain(output, startTimeUs) : decode(input, output, startTimeUs);
        } catch (DecoderException error) {
            decodeFailure = error;
        } catch (RuntimeException | OutOfMemoryError | LinkageError error) {
            decodeFailure = new DecoderException("Unexpected FFmpeg video decode error", error);
        }

        Callback listener;
        Executor executor;
        boolean inputAvailable = input != null;
        synchronized (lock) {
            if (released) return false;
            if (input != null) recycleInput(input);
            // A concurrent flush may have removed the queued EOS and enqueued
            // new input. Neither consume it nor publish the old output or error.
            if (resetPending) {
                decodeFailure = null;
                output.release();
                ready = false;
            } else if (!ready) {
                if (decodeFailure != null) failure = decodeFailure;
                output.release();
            } else {
                if (eos && output.isEndOfStream()) {
                    recycleInput(queuedInputs.removeFirst());
                    inputAvailable = true;
                }
                output.skippedOutputBufferCount = skippedOutputBufferCount;
                skippedOutputBufferCount = 0;
                queuedOutputs.addLast(output);
            }
            listener = callback;
            executor = callbackExecutor;
        }
        if (ready || decodeFailure != null) notifyBufferAvailable(listener, executor, false);
        if (decodeFailure != null) return false;
        if (inputAvailable) notifyBufferAvailable(listener, executor, true);
        return true;
    }

    private boolean decode(DecoderInputBuffer input, Picture output, long startTimeUs) throws DecoderException {
        firstSamplePending |= input.isFirstSample();
        // A packet without immediate output is not a skip: its picture may be
        // delayed until a later input or EOS.
        pendingInputCount++;
        ByteBuffer data = input.data;
        int result = data == null ? SKIPPED
                : nativeDecode(handle, data, data.position(), data.remaining(), input.timeUs, info,
                        DecoderException.class);
        if (result == NATIVE_ERROR) throw new DecoderException("Could not decode FFmpeg video packet");
        if ((result & INPUT_SKIPPED) != 0) accountPicture(false);
        if ((result & SKIPPED) != 0) accountPicture(false);
        return (result & PICTURE) != 0 && takePicture(output, startTimeUs);
    }

    private boolean drain(Picture output, long startTimeUs) throws DecoderException {
        switch (nativeDrain(handle, info, DecoderException.class)) {
            case PICTURE:
                return takePicture(output, startTimeUs);
            case SKIPPED:
                accountPicture(false);
                return false;
            case DRAIN_END:
                // Only at EOF do unmatched inputs count as skips.
                skippedOutputBufferCount += pendingInputCount;
                pendingInputCount = 0;
                output.addFlag(C.BUFFER_FLAG_END_OF_STREAM);
                return true;
            default:
                throw new DecoderException("Could not drain FFmpeg video decoder");
        }
    }

    private void accountPicture(boolean copied) {
        if (pendingInputCount > 0) {
            pendingInputCount--;
            if (!copied) skippedOutputBufferCount++;
        }
    }

    private boolean takePicture(Picture output, long startTimeUs) {
        // Frame threading/reordering means the output may belong to an earlier sample.
        long pts = info[4];
        ByteBuffer[] planes = null;
        boolean copied;
        try {
            if (startTimeUs == C.TIME_UNSET || pts >= startTimeUs) {
                output.init(pts, C.VIDEO_OUTPUT_MODE_YUV, null);
                output.colorRange = (int) info[7];
                output.colorSpace = (int) info[8];
                int matrix = switch (output.colorSpace) {
                    case C.COLOR_SPACE_BT709 -> VideoDecoderOutputBuffer.COLORSPACE_BT709;
                    case C.COLOR_SPACE_BT601 -> VideoDecoderOutputBuffer.COLORSPACE_BT601;
                    case C.COLOR_SPACE_BT2020 -> VideoDecoderOutputBuffer.COLORSPACE_BT2020;
                    default -> info[1] > 576 ? VideoDecoderOutputBuffer.COLORSPACE_BT709
                                           : VideoDecoderOutputBuffer.COLORSPACE_BT601;
                };
                if (output.initForYuvFrame((int) info[0], (int) info[1], (int) info[2], (int) info[3], matrix)) {
                    planes = output.yuvPlanes;
                }
            }
        } finally {
            // Null planes discard the retained native frame instead of copying.
            copied = planes != null
                    ? nativeCopy(handle, planes[0], planes[1], planes[2])
                    : nativeCopy(handle, null, null, null);
        }
        accountPicture(copied);
        if (!copied) return false;
        output.interlaced = info[5] != 0;
        output.topFieldFirst = info[6] != 0;
        output.format = format;
        if (firstSamplePending) {
            output.addFlag(C.BUFFER_FLAG_FIRST_SAMPLE);
            firstSamplePending = false;
        }
        return true;
    }

    @Override
    public void release() {
        synchronized (lock) {
            released = true;
            dequeuedInput = null;
            queuedInputs.clear();
            queuedOutputs.clear();
            freeInputs.clear();
            freeOutputs.clear();
            callback = null;
            callbackExecutor = null;
            lock.notifyAll();
        }
        // An inline callback can release on the worker itself. Its finally block
        // still owns native close; joining the current thread would deadlock.
        if (Thread.currentThread() == decodeThread) return;
        boolean interrupted = false;
        while (true) {
            try {
                decodeThread.join();
                break;
            } catch (InterruptedException error) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
    }

    private static native long nativeOpen(boolean mpeg2, @Nullable byte[] extra, int threads);

    private static native void nativeFlush(long handle);

    private static native void nativeClose(long handle);

    // Pass the exception class instead of looking it up by name in JNI (R8 can rename it).
    private static native int nativeDecode(long handle, ByteBuffer input, int offset, int size, long timeUs,
            long[] info, Class<DecoderException> exceptionClass) throws DecoderException;

    private static native int nativeDrain(long handle, long[] info, Class<DecoderException> exceptionClass)
            throws DecoderException;

    private static native boolean nativeCopy(
            long handle, @Nullable ByteBuffer y, @Nullable ByteBuffer u, @Nullable ByteBuffer v);
}
