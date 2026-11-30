@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import android.content.res.AssetManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RendererConfiguration
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.SampleStream
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelector
import androidx.media3.exoplayer.trackselection.TrackSelectorResult
import androidx.media3.exoplayer.upstream.BandwidthMeter
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.exoplayer.video.VideoRendererEventListener
import at.bernhardberger.tvheadend.sdk.media3.videoScanType
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.PlayerSettings
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset
import at.bernhardberger.tvhplayer.video.ffmpeg.FfmpegVideoDecoder
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Keeps the one touch player's decoder output and the attached PlayerView in sync. */
internal class TouchVideoPipeline {
    private data class SelectionInfo(val delegate: Any?, val stageReady: Boolean, val tunneled: Boolean)
    private data class VideoSelection(val mode: DeinterlaceMode, val stageReady: Boolean)

    private val defaultMode = PlayerSettings().deinterlacing
    @Volatile private var requestedMode: DeinterlaceMode? = null
    private val initialMode = CountDownLatch(1)
    @Volatile private var declaredRate = 0f
    private val stageProbe = CompletableFuture<VideoStage?>()
    @Volatile private var stageFailed = false
    private val stage: VideoStage? get() = stageProbe.getNow(null)
    private val stageUnavailable: Boolean get() = stageFailed || stageProbe.isDone && stage == null

    // Track selection and renderer stream changes are serialized by Media3's playback looper.
    private var selectingVideo: VideoSelection? = null
    private val selectedVideo = LinkedHashMap<Long, VideoSelection>()
    private var warnedInitialMode = false
    private var notifiedSoftwareMode: Triple<Long, Surface, Boolean>? = null

    // The remaining state and all ExoPlayer/SurfaceHolder calls belong to the application looper.
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var view: SurfaceView? = null
    private var appliedOutput: Any? = null
    private var ownedStage: VideoStage? = null
    private var rendererEvents: VideoRendererEventListener? = null
    private var softwareActive = false
    private var softwareBwdif: Boolean? = null
    @Volatile private var windowSurface: Surface? = null
    @Volatile private var activeSelection: SelectionInfo? = null
    private var activeMode = defaultMode
    private var format: Format? = null
    private var size = VideoSize.UNKNOWN
    private var scaling = VideoScalingPreset.DEVICE
    private var splitCompare = false
    private var progressiveScalingRetained = false
    private var fixedWidth = 0
    private var fixedHeight = 0
    private var votedSurface: Surface? = null
    private var appliedRate = 0f
    private var stageOwnsRate: Boolean? = null
    private val layoutListener = View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
        if (r - l != oldR - oldL || b - t != oldB - oldT) apply()
    }

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            if (view?.holder !== holder) return
            apply()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            if (view?.holder === holder) apply()
        }

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            if (view?.holder === holder) {
                // EGL must stop using the native window before this callback returns.
                windowSurface = null
                stage?.setOutput(null)
                forgetVote()
            }
        }
    }

    suspend fun observe(settings: PlayerSettingsStore, declaredFrameDuration: StateFlow<Duration?>): Unit =
        coroutineScope {
            // Independent of the application looper, which Media3 may be holding in a surface handoff.
            launch(Dispatchers.IO) {
                settings.playerSettings.collect {
                    requestedMode = it.deinterlacing
                    initialMode.countDown()
                }
            }
            try {
                declaredFrameDuration.collect { duration ->
                    declaredRate = if (duration != null && duration.isFinite() && duration > Duration.ZERO) {
                        1_000_000_000f / duration.inWholeNanoseconds
                    } else 0f
                    apply()
                }
            } finally {
                // SdkRuntimeOwner cancels this scope after releasing the player.
                view?.holder?.removeCallback(holderCallback)
                view?.removeOnLayoutChangeListener(layoutListener)
                stageProbe.complete(null)
                ownedStage?.close()
                ownedStage = null
            }
        }

    fun renderers(base: RenderersFactory) = RenderersFactory { handler, video, audio, text, metadata ->
        rendererEvents = video
        val hardwareEvents = object : VideoRendererEventListener by video {
            override fun onVideoInputFormatChanged(format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
                setInputFormat(format)
                video.onVideoInputFormatChanged(format, decoderReuseEvaluation)
            }

            override fun onRenderedFirstFrame(output: Any, renderTimeMs: Long) {
                if (output !== stage?.inputSurface) video.onRenderedFirstFrame(output, renderTimeMs)
            }

            override fun onVideoDisabled(counters: DecoderCounters) {
                setHardwareInactive()
                video.onVideoDisabled(counters)
            }
        }
        arrayOf(
            SoftwareVideoRenderer(handler, video, this),
            *base.createRenderers(handler, hardwareEvents, audio, text, metadata)
                .map { if (it.trackType == C.TRACK_TYPE_VIDEO) HardwareRenderer(it) else it }
                .toTypedArray(),
        )
    }

    // Media3's MappingTrackSelector maps renderer capabilities before its protected hooks.
    // Snapshot the mode before mapping, not when an application-looper track event arrives.
    inner class VideoTrackSelector(private val delegate: DefaultTrackSelector) : TrackSelector() {
        override fun init(listener: InvalidationListener, bandwidthMeter: BandwidthMeter) {
            super.init(listener, bandwidthMeter)
            delegate.init(listener, bandwidthMeter)
        }

        override fun release() {
            delegate.release()
            super.release()
        }
        override fun getParameters(): TrackSelectionParameters = delegate.parameters
        override fun setParameters(parameters: TrackSelectionParameters) = delegate.setParameters(parameters)
        override fun isSetParametersSupported() = delegate.isSetParametersSupported
        override fun getRendererCapabilitiesListener() = delegate.rendererCapabilitiesListener
        override fun onParametersActivated(parameters: TrackSelectionParameters?) = delegate.onParametersActivated(parameters)
        override fun onSelectionActivated(info: Any?) {
            val selection = info as? SelectionInfo
            delegate.onSelectionActivated(if (selection != null) selection.delegate else info)
            activeSelection = selection
            // Let ExoPlayer finish publishing the selection before sending a new output.
            main.post { apply() }
        }
        override fun setAudioAttributes(audioAttributes: AudioAttributes) =
            delegate.setAudioAttributes(audioAttributes)

        override fun selectTracks(
            rendererCapabilities: Array<RendererCapabilities>,
            trackGroups: TrackGroupArray,
            period: MediaPeriodId,
            timeline: Timeline,
        ): TrackSelectorResult {
            if ((0 until trackGroups.length).none { trackGroups[it].type == C.TRACK_TYPE_VIDEO }) {
                return delegate.selectTracks(rendererCapabilities, trackGroups, period, timeline)
            }
            val sequence = period.windowSequenceNumber
            val mode = selectedVideo[sequence]?.mode ?: run {
                // The touch player installs one item at a time; retain the adjacent sequences too
                // while Media3 retires a playing period and enables one it selected ahead of time.
                if (selectedVideo.size >= 8) selectedVideo.remove(selectedVideo.keys.first())
                if (requestedMode == null) initialMode.await(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                requestedMode ?: defaultMode.also {
                    if (!warnedInitialMode) {
                        warnedInitialMode = true
                        Log.w(TAG, "Initial video settings unavailable; using the default")
                    }
                }
            }
            // Keep the timeout local to this selection, not to the shared GL probe.
            val ready = !stageFailed && try {
                stageProbe.get(PROBE_TIMEOUT_SECONDS, TimeUnit.SECONDS) != null
            } catch (_: TimeoutException) {
                false
            }
            val video = VideoSelection(mode, ready)
            selectingVideo = video
            try {
                val result = delegate.selectTracks(rendererCapabilities, trackGroups, period, timeline)
                selectedVideo[sequence] = video
                val tunneled = rendererCapabilities.indices.any {
                    rendererCapabilities[it].trackType == C.TRACK_TYPE_VIDEO &&
                        result.rendererConfigurations[it]?.tunneling == true
                }
                return TrackSelectorResult(
                    result.rendererConfigurations, result.selections, result.tracks,
                    SelectionInfo(result.info, ready, tunneled),
                )
            } finally {
                selectingVideo = null
            }
        }

        fun routingChanged() = invalidate(parameters)
    }

    fun install(player: ExoPlayer, assets: AssetManager) {
        this.player = player
        setRateOwner(player, staged = false)
        ownedStage = VideoStage.create(
            assets = assets,
            onWindowFailure = { output -> main.post { windowFailed(output) } },
            onSourcePassRefused = { main.post { apply() } },
            onFirstSwap = { output, epoch, atMs ->
                main.post {
                    val stage = stage
                    if (!stageUnavailable && stage != null && appliedOutput === stage.inputSurface &&
                        stage.isCurrent(output, epoch)
                    ) rendererEvents?.onRenderedFirstFrame(stage.inputSurface, atMs)
                }
            },
            onReady = { ready ->
                if (!stageProbe.complete(ready)) ready?.close()
            },
        )
        player.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (!tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    progressiveScalingRetained = false
                    format = null
                    size = VideoSize.UNKNOWN
                    apply()
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val previousWidth = size.width.takeIf { it > 0 } ?: format?.width
                val previousHeight = size.height.takeIf { it > 0 } ?: format?.height
                if (previousWidth != videoSize.width || previousHeight != videoSize.height) progressiveScalingRetained = false
                size = videoSize
                apply()
            }
        })
    }

    private fun windowFailed(output: VideoStage.Output) {
        val failedStage = stage?.takeIf { it.requestedOutput === output && !stageFailed } ?: return
        stageFailed = true
        apply()
        failedStage.close()
        ownedStage = null
        if (softwareActive) (player?.trackSelector as? VideoTrackSelector)?.routingChanged()
    }

    fun attach(surfaceView: SurfaceView) {
        if (view !== surfaceView) {
            view?.let(::detach)
            view = surfaceView
            surfaceView.holder.addCallback(holderCallback)
            surfaceView.addOnLayoutChangeListener(layoutListener)
        }
        // PlayerView has just set the player's output, even if this is the same view.
        appliedOutput = surfaceView
        apply()
    }

    fun detach(surfaceView: SurfaceView) {
        if (view !== surfaceView) return
        view = null
        windowSurface = null
        surfaceView.holder.removeCallback(holderCallback)
        surfaceView.removeOnLayoutChangeListener(layoutListener)
        stage?.setOutput(null)
        clearVote()
        (appliedOutput as? Surface)?.let { player?.clearVideoSurface(it) }
        if (fixedWidth > 0) surfaceView.holder.setSizeFromLayout()
        fixedWidth = 0
        fixedHeight = 0
        appliedOutput = null
    }

    fun updateScaling(preset: VideoScalingPreset, split: Boolean) {
        if (scaling == preset && splitCompare == split) return
        if (scaling != preset) progressiveScalingRetained = false
        scaling = preset
        splitCompare = split
        apply()
    }

    fun modeFor(period: MediaPeriodId): DeinterlaceMode =
        checkNotNull(selectedVideo[period.windowSequenceNumber]).mode

    fun stageReadyFor(period: MediaPeriodId): Boolean =
        checkNotNull(selectedVideo[period.windowSequenceNumber]).stageReady

    fun wantsSoftware(format: Format): Boolean {
        val selection = selectingVideo ?: return false
        val mime = format.sampleMimeType
        if (mime != MimeTypes.VIDEO_MPEG2 && mime != MimeTypes.VIDEO_H264) return false
        if (!canStageHardware(format.colorInfo)) return false
        if (!selection.stageReady || stageUnavailable) return !hasDeviceDecoder(mime)
        val hasDeviceDecoder = selection.mode == DeinterlaceMode.OFF && hasDeviceDecoder(mime)
        return usesSoftwareVideoDecoder(selection.mode, mime, format.videoScanType(), hasDeviceDecoder, format.colorInfo)
    }

    fun cannotPresent(format: Format, stageReady: Boolean): Boolean =
        !canStageHardware(format.colorInfo) ||
            (stageUnavailable || !stageReady) && format.sampleMimeType?.let { !hasDeviceDecoder(it) } == true

    fun cannotPresentDuringSelection(format: Format): Boolean =
        cannotPresent(format, selectingVideo?.stageReady == true)

    private fun hasDeviceDecoder(mime: String): Boolean = try {
        MediaCodecUtil.getDecoderInfos(mime, false, false).isNotEmpty()
    } catch (_: MediaCodecUtil.DecoderQueryException) {
        // An unknown result is not proof that the platform lacks a decoder.
        true
    }

    fun setInputFormat(format: Format) {
        if (this.format != format) {
            progressiveScalingRetained = false
            if (this.format?.width != format.width || this.format?.height != format.height) size = VideoSize.UNKNOWN
        }
        this.format = format
        apply()
    }

    fun setSoftwareActive(active: Boolean) {
        softwareActive = active
        if (!active) {
            setHardwareInactive()
        } else apply()
    }

    private fun setHardwareInactive() {
        progressiveScalingRetained = false
        softwareBwdif = null
        format = null
        size = VideoSize.UNKNOWN
        apply()
    }

    fun resetSoftwarePictures() = stage?.resetPictures()

    fun submitPicture(
        picture: FfmpegVideoDecoder.Picture,
        format: Format,
        mode: DeinterlaceMode,
        releaseTimeNs: Long,
        playbackSpeed: Float,
        rendererOutput: Surface,
    ) {
        val bwdif = deinterlacesVideoPicture(mode, format.sampleMimeType, format.videoScanType(), picture.height,
            picture.interlaced)
        val pictureMode = if (bwdif) VideoStage.Mode.BWDIF else VideoStage.Mode.WEAVE
        val stage = stage
        val surface = windowSurface?.takeIf { it.isValid }
        if (stage == null || stageUnavailable || !canStageHardware(format.colorInfo) ||
            rendererOutput !== stage.inputSurface && rendererOutput !== surface
        ) {
            picture.release()
            return
        }
        val epoch = stage.currentEpoch()
        // Every picture goes to the same GL queue from the playback looper, in decode order.
        stage.submitPlanes(picture, releaseTimeNs, playbackSpeed, epoch, pictureMode,
            streamRate(format) * playbackSpeed, format.colorInfo?.colorRange)
        if (surface == null) {
            notifiedSoftwareMode = null
            return
        }
        val notified = notifiedSoftwareMode
        if (notified?.first == epoch && notified.second === surface && notified.third == bwdif) return
        notifiedSoftwareMode = Triple(epoch, surface, bwdif)
        main.post {
            if (softwareActive && !stageUnavailable && epoch == stage.currentEpoch() &&
                windowSurface === surface && surface.isValid && softwareBwdif != bwdif
            ) {
                softwareBwdif = bwdif
                apply()
            }
        }
    }

    /**
     * Keep the SDK's codec and live preview behaviour. Fence the *released* buffers at the actual
     * playback-thread reset, not at the application-thread seek notification.
     */
    private inner class HardwareRenderer(delegate: Renderer) : ForwardingRenderer(delegate) {
        private var codecStage: VideoStage? = null
        private var playbackSpeed = 1f
        private var metadataListenerInstalled = false
        private var tunneled = false

        override fun handleMessage(messageType: Int, message: Any?) {
            if (messageType == Renderer.MSG_SET_VIDEO_OUTPUT) {
                val next = stage?.takeIf { message === it.inputSurface }
                if (next !== codecStage) {
                    codecStage?.resetPictures()
                    codecStage = next
                }
            }
            val payload = if (messageType == Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER) {
                metadataListenerInstalled = true
                val listener = message as VideoFrameMetadataListener?
                VideoFrameMetadataListener { ptsUs, releaseTimeNs, format, mediaFormat ->
                    // The app-looper format event may not have switched the output yet.
                    codecStage?.takeIf { !stageFailed && canStageHardware(format.colorInfo, tunneled) }
                        ?.expectCodecPicture(releaseTimeNs, ptsUs, playbackSpeed)
                    listener?.onVideoFrameAboutToBeRendered(ptsUs, releaseTimeNs, format, mediaFormat)
                }
            } else message
            super.handleMessage(messageType, payload)
        }

        override fun enable(
            configuration: RendererConfiguration, formats: Array<Format>, stream: SampleStream, positionUs: Long,
            joining: Boolean, mayRenderStartOfStream: Boolean, startPositionUs: Long, offsetUs: Long, period: MediaPeriodId,
        ) {
            tunneled = configuration.tunneling
            if (!metadataListenerInstalled) handleMessage(Renderer.MSG_SET_VIDEO_FRAME_METADATA_LISTENER, null)
            newStream(period)
            super.enable(configuration, formats, stream, positionUs, joining, mayRenderStartOfStream,
                startPositionUs, offsetUs, period)
        }

        override fun replaceStream(
            formats: Array<Format>, stream: SampleStream, startPositionUs: Long, offsetUs: Long, period: MediaPeriodId,
        ) {
            newStream(period)
            super.replaceStream(formats, stream, startPositionUs, offsetUs, period)
        }

        private fun newStream(period: MediaPeriodId) {
            codecStage?.resetPictures()
            val mode = modeFor(period)
            main.post {
                activeMode = mode
                progressiveScalingRetained = false
                apply()
            }
        }

        override fun resetPosition(positionUs: Long, sampleStreamIsResetToKeyFrame: Boolean) {
            codecStage?.resetPictures()
            super.resetPosition(positionUs, sampleStreamIsResetToKeyFrame)
        }

        override fun setPlaybackSpeed(currentPlaybackSpeed: Float, targetPlaybackSpeed: Float) {
            playbackSpeed = currentPlaybackSpeed
            super.setPlaybackSpeed(currentPlaybackSpeed, targetPlaybackSpeed)
        }

        override fun disable() {
            codecStage?.resetPictures()
            super.disable()
        }
    }

    private fun apply() {
        val player = player ?: return
        val view = view ?: return
        val input = format
        val width = size.width.takeIf { it > 0 } ?: input?.width ?: 0
        val height = size.height.takeIf { it > 0 } ?: input?.height ?: 0
        val streamRate = streamRate(input)
        val selection = activeSelection
        val selectionCanStage = selection?.stageReady == true
        val hardwareCanStage = selectionCanStage && input != null &&
            canStageHardware(input.colorInfo, selection?.tunneled == true)
        val softwareCanStage = selectionCanStage && softwareActive && canStageHardware(input?.colorInfo)
        val hardwareBwdif = !softwareActive && hardwareCanStage && input != null &&
            deinterlacesVideoPicture(activeMode, input.sampleMimeType, input.videoScanType(),
                input.height.takeIf { it > 0 } ?: height)
        val holder = view.holder
        val surface = holder.surface.takeIf { it.isValid }
        windowSurface = surface
        val stage = stage
        val deinterlacing = hardwareBwdif || softwareActive && softwareBwdif == true
        val scaled = (softwareCanStage || hardwareCanStage) &&
            (!deinterlacing || stage?.canScaleSource(width, height) != false) &&
            scalingApplies(scaling, width, height, view.width, view.height)
        val progressiveStaged = !softwareActive && hardwareCanStage && !hardwareBwdif &&
            stagesProgressiveHardware(scaling, scaled, progressiveScalingRetained)
        progressiveScalingRetained = !stageUnavailable && stage != null && progressiveStaged
        if (!stageUnavailable && stage != null && (softwareCanStage || hardwareBwdif || progressiveStaged)) {
            stage.setCodecSource(if (softwareActive) null else VideoStage.CodecSource(
                width, height, streamRate, if (hardwareBwdif) VideoStage.Mode.BWDIF else VideoStage.Mode.WEAVE,
            ))
            if (appliedOutput !== stage.inputSurface) {
                // ExoPlayer detaches its codec from the screen before EGL can use the window.
                setRateOwner(player, staged = true)
                player.setVideoSurface(stage.inputSurface)
                appliedOutput = stage.inputSurface
            }
            val fixed = !scaled && width > 0 && height > 0
            val outWidth = if (fixed) width else view.width
            val outHeight = if (fixed) height else view.height
            val frame = holder.surfaceFrame
            // Stop submitting to the old geometry before asking SurfaceView to resize.
            stage.setWindow(
                surface, outWidth, outHeight, frame.width() == outWidth && frame.height() == outHeight,
                if (scaled) scaling else VideoScalingPreset.DEVICE, scaled && splitCompare,
            )
            stage.setOutput(surface)
            val newFixedWidth = if (fixed) width else 0
            val newFixedHeight = if (fixed) height else 0
            if (fixedWidth != newFixedWidth || fixedHeight != newFixedHeight) {
                fixedWidth = newFixedWidth
                fixedHeight = newFixedHeight
                if (fixed) holder.setFixedSize(width, height) else holder.setSizeFromLayout()
            }
            if (surface != null && (!softwareActive || softwareBwdif != null)) {
                vote(surface, if (deinterlacing) streamRate * 2 else streamRate)
            }
        } else {
            stage?.setCodecSource(null)
            stage?.setOutput(null)
            stage?.setWindow(null, 0, 0, false, VideoScalingPreset.DEVICE, false)
            clearVote()
            if (fixedWidth > 0) {
                holder.setSizeFromLayout()
                fixedWidth = 0
                fixedHeight = 0
            }
            if (appliedOutput !== view) {
                player.setVideoSurfaceView(view)
                appliedOutput = view
            }
            setRateOwner(player, staged = false)
        }
    }

    private fun setRateOwner(player: ExoPlayer, staged: Boolean) {
        if (stageOwnsRate == staged) return
        stageOwnsRate = staged
        player.setVideoChangeFrameRateStrategy(
            if (staged) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
    }

    private fun vote(surface: Surface, rate: Float) {
        if (votedSurface !== surface) clearVote()
        if (rate == appliedRate || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (runCatching { surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }.isSuccess) {
            appliedRate = rate
            votedSurface = surface.takeIf { rate > 0f }
        }
    }

    private fun clearVote() {
        votedSurface?.takeIf { it.isValid }?.let { vote(it, 0f) }
        forgetVote()
    }

    private fun forgetVote() {
        votedSurface = null
        appliedRate = 0f
    }

    private fun streamRate(format: Format?): Float =
        format?.frameRate?.takeIf { it.isFinite() && it > 0f } ?: declaredRate

    private companion object {
        const val TAG = "TouchVideoPipeline"
        const val PROBE_TIMEOUT_SECONDS = 2L
    }
}
