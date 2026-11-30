package at.bernhardberger.tvhplayer.touch.video;

import android.os.Handler;
import android.os.SystemClock;
import android.view.Surface;
import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.VideoSize;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.decoder.CryptoConfig;
import androidx.media3.decoder.DecoderException;
import androidx.media3.decoder.VideoDecoderOutputBuffer;
import androidx.media3.exoplayer.DecoderCounters;
import androidx.media3.exoplayer.DecoderReuseEvaluation;
import androidx.media3.exoplayer.ExoPlaybackException;
import androidx.media3.exoplayer.RendererCapabilities;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.video.DecoderVideoRenderer;
import androidx.media3.exoplayer.video.VideoDecoderOutputBufferRenderer;
import androidx.media3.exoplayer.video.VideoRendererEventListener;
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode;
import at.bernhardberger.tvhplayer.video.ffmpeg.FfmpegVideoDecoder;

/** Touch-only software renderer. Media3 schedules YUV buffers; the video stage presents them. */
@UnstableApi
final class SoftwareVideoRenderer extends DecoderVideoRenderer {
    private final TouchVideoPipeline pipeline;
    private DeinterlaceMode mode = DeinterlaceMode.AUTOMATIC;
    private boolean stageReady;
    private long earlyUs = C.TIME_UNSET;
    private long releaseTimeNs;
    private float playbackSpeed = 1f;
    @Nullable private Format streamFormat;
    private Format pictureFormat;

    SoftwareVideoRenderer(Handler handler, VideoRendererEventListener listener, TouchVideoPipeline pipeline) {
        super(5000, handler, new Events(listener, pipeline), 50);
        this.pipeline = pipeline;
    }

    @Override
    public String getName() {
        return "SoftwareVideoRenderer";
    }

    @Override
    public int supportsFormat(Format format) {
        if (!MimeTypes.isVideo(format.sampleMimeType)) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_TYPE);
        }
        if (!pipeline.wantsSoftware(format)
                || (!FfmpegVideoDecoder.isAvailable() && !pipeline.cannotPresentDuringSelection(format))) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE);
        }
        if (format.drmInitData != null) {
            return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_DRM);
        }
        return RendererCapabilities.create(C.FORMAT_HANDLED, ADAPTIVE_NOT_SEAMLESS, TUNNELING_NOT_SUPPORTED);
    }

    @Override
    public void handleMessage(int messageType, @Nullable Object message) throws ExoPlaybackException {
        if (messageType == MSG_SET_VIDEO_OUTPUT) {
            // Keep the player's real output identity for first-frame reporting, but request YUV.
            setOutput(message instanceof Surface ? new Planes((Surface) message) : null);
        } else {
            super.handleMessage(messageType, message);
        }
    }

    @Override
    protected void onStreamChanged(
            Format[] formats, long startPositionUs, long offsetUs, MediaSource.MediaPeriodId mediaPeriodId)
            throws ExoPlaybackException {
        mode = pipeline.modeFor(mediaPeriodId);
        stageReady = pipeline.stageReadyFor(mediaPeriodId);
        streamFormat = formats[0];
        pipeline.resetSoftwarePictures();
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId);
    }

    @Override
    protected void onPositionReset(long positionUs, boolean joining, boolean sampleStreamIsResetToKeyFrame)
            throws ExoPlaybackException {
        pipeline.resetSoftwarePictures();
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame);
        earlyUs = C.TIME_UNSET;
    }

    @Override
    protected void onDisabled() {
        pipeline.resetSoftwarePictures();
        streamFormat = null;
        pictureFormat = null;
        super.onDisabled();
    }

    @Override
    public void render(long positionUs, long elapsedRealtimeUs) throws ExoPlaybackException {
        Format format = pictureFormat != null ? pictureFormat : streamFormat;
        if (format != null && pipeline.cannotPresent(format, stageReady)) {
            throw createRendererException(
                    new IllegalStateException("Video output is unavailable for software decoding"),
                    format, PlaybackException.ERROR_CODE_VIDEO_FRAME_PROCESSING_FAILED);
        }
        earlyUs = C.TIME_UNSET;
        super.render(positionUs, elapsedRealtimeUs);
    }

    @Override
    public void setPlaybackSpeed(float currentPlaybackSpeed, float targetPlaybackSpeed) {
        playbackSpeed = currentPlaybackSpeed;
    }

    @Override
    protected boolean shouldDropOutputBuffer(long earlyUs, long elapsedRealtimeUs) {
        // DecoderVideoRenderer's hook receives the difference in media time.
        this.earlyUs = (long) (earlyUs / (double) playbackSpeed)
                - (SystemClock.elapsedRealtimeNanos() / 1000 - elapsedRealtimeUs);
        return super.shouldDropOutputBuffer(earlyUs, elapsedRealtimeUs);
    }

    @Override
    protected void renderOutputBuffer(VideoDecoderOutputBuffer buffer, long presentationTimeUs, Format format)
            throws DecoderException {
        releaseTimeNs = System.nanoTime() + (earlyUs == C.TIME_UNSET ? 0 : earlyUs * 1000);
        earlyUs = C.TIME_UNSET;
        pictureFormat = format;
        super.renderOutputBuffer(buffer, presentationTimeUs, format);
    }

    @Override
    protected void renderOutputBufferToSurface(VideoDecoderOutputBuffer buffer, Surface surface) {
        buffer.release(); // Only YUV output through Planes is configured above.
    }

    @Override
    protected FfmpegVideoDecoder createDecoder(Format format, @Nullable CryptoConfig cryptoConfig)
            throws DecoderException {
        int inputSize = format.maxInputSize != Format.NO_VALUE ? format.maxInputSize : 1024 * 1024;
        int threads = MimeTypes.VIDEO_MPEG2.equals(format.sampleMimeType) ? 1 : 2;
        return new FfmpegVideoDecoder(format, inputSize, threads);
    }

    @Override
    protected void setDecoderOutputMode(int outputMode) {
        // FFmpeg only produces planar YUV.
    }

    private final class Planes implements VideoDecoderOutputBufferRenderer {
        final Surface playerOutput;

        Planes(Surface playerOutput) {
            this.playerOutput = playerOutput;
        }

        @Override
        public void setOutputBuffer(VideoDecoderOutputBuffer buffer) {
            pipeline.submitPicture(
                    (FfmpegVideoDecoder.Picture) buffer, pictureFormat, mode, releaseTimeNs, playbackSpeed, playerOutput);
        }
    }

    private static final class Events implements VideoRendererEventListener {
        private final VideoRendererEventListener target;
        private final TouchVideoPipeline pipeline;
        private float pixelRatio = 1f;

        Events(VideoRendererEventListener target, TouchVideoPipeline pipeline) {
            this.target = target;
            this.pipeline = pipeline;
        }

        @Override
        public void onVideoEnabled(DecoderCounters counters) {
            pipeline.setSoftwareActive(true);
            target.onVideoEnabled(counters);
        }

        @Override
        public void onVideoDecoderInitialized(String name, long atMs, long durationMs) {
            target.onVideoDecoderInitialized(name, atMs, durationMs);
        }

        @Override
        public void onVideoInputFormatChanged(Format format, @Nullable DecoderReuseEvaluation evaluation) {
            pixelRatio = format.pixelWidthHeightRatio > 0 ? format.pixelWidthHeightRatio : 1f;
            pipeline.setInputFormat(format);
            target.onVideoInputFormatChanged(format, evaluation);
        }

        @Override
        public void onDroppedFrames(int count, long elapsedMs) {
            target.onDroppedFrames(count, elapsedMs);
        }

        @Override
        public void onVideoSizeChanged(VideoSize size) {
            target.onVideoSizeChanged(new VideoSize(size.width, size.height, pixelRatio));
        }

        // DecoderVideoRenderer reports first frame when it hands the picture to Planes. The
        // pipeline dispatches this event only after the stage swaps the current window.

        @Override
        public void onVideoDecoderReleased(String name) {
            target.onVideoDecoderReleased(name);
        }

        @Override
        public void onVideoDisabled(DecoderCounters counters) {
            pipeline.setSoftwareActive(false);
            target.onVideoDisabled(counters);
        }

        @Override
        public void onVideoCodecError(Exception error) {
            target.onVideoCodecError(error);
        }
    }
}
