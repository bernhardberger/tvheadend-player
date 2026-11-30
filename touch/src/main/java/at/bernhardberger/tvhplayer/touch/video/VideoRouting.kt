@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import androidx.media3.common.MimeTypes
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode

internal fun usesSoftwareVideoDecoder(
    mode: DeinterlaceMode,
    mimeType: String?,
    scan: VideoScanType,
    hasDeviceDecoder: Boolean,
): Boolean = when (mode) {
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
