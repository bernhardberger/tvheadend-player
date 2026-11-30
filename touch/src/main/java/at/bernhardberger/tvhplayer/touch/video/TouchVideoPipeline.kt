@file:androidx.media3.common.util.UnstableApi
@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import at.bernhardberger.tvheadend.sdk.media3.videoScanType
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.PlayerSettingsStore
import at.bernhardberger.tvhplayer.video.ffmpeg.FfmpegVideoDecoder
import kotlin.time.Duration
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Keeps the one touch player's decoder output and the attached PlayerView in sync. */
internal class TouchVideoPipeline {
    @Volatile private var requestedMode = DeinterlaceMode.AUTOMATIC
    @Volatile private var declaredRate = 0f
    @Volatile private var stage: VideoStage? = null
    @Volatile private var softwareOutput: Surface? = null
    @Volatile private var softwareBwdif: Boolean? = null

    // The remaining state and all ExoPlayer/SurfaceHolder calls belong to the application looper.
    private val main = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var view: SurfaceView? = null
    private var appliedOutput: Any? = null
    private var stageUnavailable = false
    private var softwareActive = false
    private var selectedVideo = emptyList<Tracks.Group>()
    private var hardwareMode = DeinterlaceMode.AUTOMATIC
    private var format: Format? = null
    private var size = VideoSize.UNKNOWN
    private var fixedWidth = 0
    private var fixedHeight = 0
    private var appliedRate: Float? = null

    private val holderCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            if (view?.holder !== holder) return
            appliedRate = null
            apply()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            if (view?.holder === holder) {
                // EGL must stop using the native window before this callback returns.
                softwareOutput = null
                stage?.setOutput(null)
                appliedRate = null
            }
        }
    }

    suspend fun observe(settings: PlayerSettingsStore, declaredFrameDuration: StateFlow<Duration?>): Unit =
        coroutineScope {
            launch { settings.playerSettings.collect { requestedMode = it.deinterlacing } }
            try {
                declaredFrameDuration.collect { duration ->
                    declaredRate = if (duration != null && duration.isFinite() && duration > Duration.ZERO) {
                        1_000_000_000f / duration.inWholeNanoseconds
                    } else 0f
                    apply()
                }
            } finally {
                // SdkRuntimeOwner cancels this scope after releasing the player.
                softwareOutput = null
                view?.holder?.removeCallback(holderCallback)
                stage?.close()
                stage = null
            }
        }

    fun renderers(base: RenderersFactory) = RenderersFactory { handler, video, audio, text, metadata ->
        arrayOf(
            SoftwareVideoRenderer(handler, video, this),
            *base.createRenderers(handler, video, audio, text, metadata),
        )
    }

    fun install(player: ExoPlayer) {
        this.player = player
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                hardwareMode = requestedMode
                apply()
            }

            override fun onTracksChanged(tracks: Tracks) {
                val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
                if (video == selectedVideo) return
                selectedVideo = video
                if (video.isEmpty()) {
                    format = null
                    size = VideoSize.UNKNOWN
                } else {
                    hardwareMode = requestedMode
                }
                apply()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int,
            ) {
                if (!softwareActive) stage?.reset()
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoInputFormatChanged(
                eventTime: AnalyticsListener.EventTime,
                format: Format,
                decoderReuseEvaluation: DecoderReuseEvaluation?,
            ) {
                this@TouchVideoPipeline.format = format
                apply()
            }

            override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) {
                size = videoSize
                apply()
            }
        })
    }

    fun attach(surfaceView: SurfaceView) {
        if (view !== surfaceView) {
            view?.let(::detach)
            view = surfaceView
            surfaceView.holder.addCallback(holderCallback)
        }
        // PlayerView has just set the player's output, even if this is the same view.
        appliedOutput = surfaceView
        appliedRate = null
        apply()
    }

    fun detach(surfaceView: SurfaceView) {
        if (view !== surfaceView) return
        view = null
        softwareOutput = null
        surfaceView.holder.removeCallback(holderCallback)
        stage?.setOutput(null)
        (appliedOutput as? Surface)?.let { player?.clearVideoSurface(it) }
        if (fixedWidth > 0) surfaceView.holder.setSizeFromLayout()
        fixedWidth = 0
        fixedHeight = 0
        appliedRate = null
        appliedOutput = null
    }

    fun requestedMode(): DeinterlaceMode = requestedMode

    fun wantsSoftware(format: Format): Boolean {
        val mime = format.sampleMimeType
        if (mime != MimeTypes.VIDEO_MPEG2 && mime != MimeTypes.VIDEO_H264) return false
        val mode = requestedMode
        val hasDeviceDecoder = mode == DeinterlaceMode.OFF && try {
            MediaCodecUtil.getDecoderInfos(mime, false, false).isNotEmpty()
        } catch (_: MediaCodecUtil.DecoderQueryException) {
            // An unknown result is not proof that the platform lacks a decoder.
            true
        }
        return usesSoftwareVideoDecoder(mode, mime, format.videoScanType(), hasDeviceDecoder)
    }

    fun setSoftwareActive(active: Boolean) {
        softwareActive = active
        if (!active) {
            softwareOutput = null
            softwareBwdif = null
        }
        apply()
    }

    fun resetSoftwarePictures() = stage?.reset()

    fun softwareFrameOutput(rendererOutput: Surface): Surface {
        // A first buffer can have been rendered against the PlayerView token just before
        // onVideoEnabled installed the stage. It was submitted to this same view's EGL window.
        if (rendererOutput === view?.holder?.surface) softwareOutput?.let { return it }
        return rendererOutput
    }

    fun submitPicture(
        picture: FfmpegVideoDecoder.Picture,
        format: Format,
        mode: DeinterlaceMode,
        releaseTimeNs: Long,
        rendererOutput: Surface,
    ) {
        val bwdif = deinterlacesVideoPicture(mode, format.sampleMimeType, format.videoScanType(), picture.height,
            picture.interlaced)
        val hadBwdif = softwareBwdif
        softwareBwdif = bwdif
        if (hadBwdif != bwdif) main.post { if (softwareActive) apply() }
        val pictureMode = if (bwdif) VideoStage.Mode.BWDIF else VideoStage.Mode.WEAVE
        fun submit(stage: VideoStage) = stage.submitPlanes(picture, releaseTimeNs, pictureMode, streamRate(format))
        val ready = stage
        if (ready != null && softwareOutput === rendererOutput) {
            submit(ready)
        } else if (!main.post {
                // The renderer's enable event is already queued ahead of this submission.
                val output = softwareOutput
                val stage = stage
                if (output != null && stage != null &&
                    (rendererOutput === output || rendererOutput === view?.holder?.surface)
                ) submit(stage) else picture.release()
            }
        ) picture.release()
    }

    private fun apply() {
        val player = player ?: return
        val view = view ?: return
        val input = format
        val width = size.width.takeIf { it > 0 } ?: input?.width ?: 0
        val height = size.height.takeIf { it > 0 } ?: input?.height ?: 0
        val streamRate = streamRate(input)
        val hardwareBwdif = !softwareActive && input != null &&
            deinterlacesVideoPicture(hardwareMode, input.sampleMimeType, input.videoScanType(),
                input.height.takeIf { it > 0 } ?: height)
        val holder = view.holder
        val surface = holder.surface.takeIf { it.isValid }
        if (softwareActive || hardwareBwdif) {
            if (stageUnavailable) return
            val stage = stage ?: VideoStage.create()?.also { stage = it } ?: run {
                stageUnavailable = true
                return
            }
            stage.setCodecSource(
                if (hardwareBwdif) VideoStage.CodecSource(width, height, streamRate) else null,
            )
            if (appliedOutput !== stage.inputSurface) {
                // ExoPlayer detaches its codec from the screen before EGL can use the window.
                player.setVideoSurface(stage.inputSurface)
                appliedOutput = stage.inputSurface
            }
            if (width > 0 && height > 0 && (width != fixedWidth || height != fixedHeight)) {
                holder.setFixedSize(width, height)
                fixedWidth = width
                fixedHeight = height
            }
            stage.setOutput(surface)
            softwareOutput = stage.inputSurface.takeIf { softwareActive && surface != null }
        } else {
            softwareOutput = null
            stage?.setCodecSource(null)
            stage?.setOutput(null)
            if (fixedWidth > 0) {
                holder.setSizeFromLayout()
                fixedWidth = 0
                fixedHeight = 0
            }
            if (appliedOutput !== view) {
                player.setVideoSurfaceView(view)
                appliedOutput = view
            }
        }
        if (surface != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val deinterlacing = hardwareBwdif || softwareActive && softwareBwdif == true
            val rate = if (deinterlacing) streamRate * 2 else streamRate
            if (rate != appliedRate) {
                runCatching { surface.setFrameRate(rate, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
                appliedRate = rate
            }
        }
    }

    private fun streamRate(format: Format?): Float =
        format?.frameRate?.takeIf { it.isFinite() && it > 0f } ?: declaredRate
}
