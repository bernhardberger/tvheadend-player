@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import androidx.media3.common.MimeTypes
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.INTERLACED
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.PROGRESSIVE
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.UNKNOWN
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode.AUTOMATIC
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode.OFF
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoRoutingTest {
    @Test
    fun automaticPrefersSoftwareForMpeg2AndInterlacedAvc() {
        assertTrue(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_MPEG2, PROGRESSIVE, true))
        assertTrue(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H264, INTERLACED, true))
        assertFalse(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H264, PROGRESSIVE, true))
        assertFalse(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H264, UNKNOWN, true))
        assertFalse(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H265, INTERLACED, true))
    }

    @Test
    fun offUsesSoftwareOnlyWhenItCanReplaceAMissingDeviceDecoder() {
        assertFalse(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_MPEG2, UNKNOWN, true))
        assertTrue(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_MPEG2, UNKNOWN, false))
        assertFalse(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_H264, INTERLACED, true))
        assertTrue(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_H264, PROGRESSIVE, false))
        assertFalse(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_H265, INTERLACED, false))
    }

    @Test
    fun hardwareUsesScanTypeWithAnSdMpeg2FallbackInAutomaticOnly() {
        assertTrue(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_H265, INTERLACED, 1080))
        assertTrue(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, UNKNOWN, 576))
        assertFalse(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, UNKNOWN, 1080))
        assertFalse(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, UNKNOWN, -1))
        assertFalse(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, PROGRESSIVE, 576))
        assertFalse(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_H264, UNKNOWN, 576))
        assertFalse(deinterlacesVideoPicture(OFF, MimeTypes.VIDEO_H265, INTERLACED, 1080))
    }

    @Test
    fun softwareUsesPictureFlagsButNeverDeinterlacesWhenOff() {
        assertTrue(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, PROGRESSIVE, 576, true))
        assertFalse(deinterlacesVideoPicture(AUTOMATIC, MimeTypes.VIDEO_MPEG2, UNKNOWN, 576, false))
        assertFalse(deinterlacesVideoPicture(OFF, MimeTypes.VIDEO_MPEG2, INTERLACED, 576, true))
    }
}
