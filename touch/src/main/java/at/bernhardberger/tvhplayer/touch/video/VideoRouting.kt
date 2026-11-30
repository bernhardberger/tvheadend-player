@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.VideoDecoderOutputBuffer
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset

@androidx.annotation.OptIn(UnstableApi::class)
internal fun usesSoftwareVideoDecoder(
    mode: DeinterlaceMode,
    mimeType: String?,
    scan: VideoScanType,
    hasDeviceDecoder: Boolean,
    color: ColorInfo? = null,
): Boolean = canStageHardware(color) && when (mode) {
    DeinterlaceMode.AUTOMATIC -> mimeType == MimeTypes.VIDEO_MPEG2 ||
        mimeType == MimeTypes.VIDEO_H264 && scan == VideoScanType.INTERLACED
    DeinterlaceMode.OFF -> !hasDeviceDecoder &&
        (mimeType == MimeTypes.VIDEO_MPEG2 || mimeType == MimeTypes.VIDEO_H264)
}

internal fun deinterlacesVideoPicture(
    mode: DeinterlaceMode,
    mimeType: String?,
    scan: VideoScanType,
    height: Int,
    pictureInterlaced: Boolean? = null,
): Boolean = mode == DeinterlaceMode.AUTOMATIC && (
    pictureInterlaced ?: (scan == VideoScanType.INTERLACED ||
        scan == VideoScanType.UNKNOWN && mimeType == MimeTypes.VIDEO_MPEG2 && height in 1..576)
    )

internal fun scalingApplies(
    preset: VideoScalingPreset, width: Int, height: Int, windowWidth: Int, windowHeight: Int,
): Boolean = preset != VideoScalingPreset.DEVICE && width > 0 && height > 0 &&
    windowWidth > 0 && windowHeight > 0 && (windowWidth > width || windowHeight > height)

@androidx.annotation.OptIn(UnstableApi::class)
internal fun canStageHardware(color: ColorInfo?, tunneled: Boolean = false): Boolean =
    !tunneled && !ColorInfo.isTransferHdr(color) &&
        (color == null || color.lumaBitdepth <= 8 && color.chromaBitdepth <= 8)

internal fun stagesProgressiveHardware(
    preset: VideoScalingPreset, scaled: Boolean, alreadyStaged: Boolean,
): Boolean = preset != VideoScalingPreset.DEVICE && (scaled || alreadyStaged)

internal fun pictureIntervalNs(previousPtsUs: Long, ptsUs: Long, playbackSpeed: Float): Long? =
    (ptsUs - previousPtsUs).takeIf { it in 8_000L..200_000L }?.let { (it * 1000.0 / playbackSpeed).toLong() }

/** DEVICE here means the bilinear draw, not a decoder surface handoff. */
internal fun scalingCandidate(
    preset: VideoScalingPreset, width: Int, height: Int, windowWidth: Int, windowHeight: Int,
    ravuRefused: Boolean, lanczosRefused: Boolean, gsrRefused: Boolean,
): VideoScalingPreset {
    val natural = if (lanczosRefused) VideoScalingPreset.DEVICE else VideoScalingPreset.NATURAL
    return when (preset) {
        VideoScalingPreset.DEVICE -> VideoScalingPreset.DEVICE
        VideoScalingPreset.NATURAL -> natural
        VideoScalingPreset.CRISP, VideoScalingPreset.SHARP -> if (gsrRefused) natural else preset
        VideoScalingPreset.ENHANCED -> if (
            height < 1080 && windowWidth * 10L >= width * 13L && windowHeight * 10L >= height * 13L &&
            !ravuRefused && !lanczosRefused
        ) preset else natural
    }
}

// Offsets for Y and Cb/Cr followed by their scales. Code 128 is neutral in both ranges.
@androidx.annotation.OptIn(UnstableApi::class)
internal fun planarColorRange(picture: Int, format: Int?): FloatArray =
    when (picture) {
        C.COLOR_RANGE_FULL -> FULL_RANGE
        C.COLOR_RANGE_LIMITED -> LIMITED_RANGE
        else -> if (format == C.COLOR_RANGE_FULL) FULL_RANGE else LIMITED_RANGE
    }

@androidx.annotation.OptIn(UnstableApi::class)
internal fun planarColorMatrix(colorspace: Int): FloatArray = when (colorspace) {
    VideoDecoderOutputBuffer.COLORSPACE_BT709 -> BT709
    VideoDecoderOutputBuffer.COLORSPACE_BT2020 -> BT2020
    else -> BT601
}

private val FULL_RANGE = floatArrayOf(0f, 128f / 255, 1f, 1f)
private val LIMITED_RANGE = floatArrayOf(16f / 255, 128f / 255, 255f / 219, 255f / 224)
private val BT601 = chromaCoefficients(0.299, 0.114)
private val BT709 = chromaCoefficients(0.2126, 0.0722)
private val BT2020 = chromaCoefficients(0.2627, 0.0593)

// Non-constant luminance, in shader order: Cr→R, Cb→G, Cr→G, Cb→B.
private fun chromaCoefficients(kr: Double, kb: Double): FloatArray {
    val r = 2 * (1 - kr)
    val b = 2 * (1 - kb)
    val kg = 1 - kr - kb
    return floatArrayOf(r.toFloat(), (-kb * b / kg).toFloat(), (-kr * r / kg).toFloat(), b.toFloat())
}
