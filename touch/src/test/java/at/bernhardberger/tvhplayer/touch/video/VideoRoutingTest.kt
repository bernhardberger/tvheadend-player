@file:OptIn(at.bernhardberger.tvheadend.sdk.playback.ExperimentalTvheadendApi::class)

package at.bernhardberger.tvhplayer.touch.video

import androidx.media3.common.C
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.decoder.VideoDecoderOutputBuffer
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.INTERLACED
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.PROGRESSIVE
import at.bernhardberger.tvheadend.sdk.media3.VideoScanType.UNKNOWN
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode.AUTOMATIC
import at.bernhardberger.tvhplayer.settings.DeinterlaceMode.OFF
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.CRISP
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.DEVICE
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.ENHANCED
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.NATURAL
import at.bernhardberger.tvhplayer.settings.VideoScalingPreset.SHARP
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        val deepColor = ColorInfo.Builder().setLumaBitdepth(10).build()
        val hdr = ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_HLG).build()
        assertFalse(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H264, INTERLACED, true, deepColor))
        assertFalse(usesSoftwareVideoDecoder(AUTOMATIC, MimeTypes.VIDEO_H264, INTERLACED, true, hdr))
        assertFalse(usesSoftwareVideoDecoder(OFF, MimeTypes.VIDEO_H264, INTERLACED, false, deepColor))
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

    @Test
    fun scalingRequiresAKnownSourceAndWindowLargerOnAtLeastOneAxis() {
        assertFalse(scalingApplies(DEVICE, 720, 576, 1920, 1080))
        assertFalse(scalingApplies(NATURAL, 720, 576, 720, 576))
        assertFalse(scalingApplies(NATURAL, 720, 576, 719, 575))
        assertFalse(scalingApplies(NATURAL, 0, 576, 1920, 1080))
        assertFalse(scalingApplies(NATURAL, 720, 576, 1920, 0))
        assertTrue(scalingApplies(NATURAL, 720, 576, 721, 575))
        assertTrue(scalingApplies(NATURAL, 720, 576, 719, 577))
    }

    @Test
    fun hdrAndKnownDeepColorHardwareStayOutOfTheSdrStage() {
        assertFalse(canStageHardware(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_ST2084).build()))
        assertFalse(canStageHardware(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_HLG).build()))
        assertFalse(canStageHardware(ColorInfo.Builder().setLumaBitdepth(10).build()))
        assertFalse(canStageHardware(ColorInfo.Builder().setChromaBitdepth(10).build()))
        assertTrue(canStageHardware(ColorInfo.Builder().setColorTransfer(C.COLOR_TRANSFER_SDR)
            .setLumaBitdepth(8).setChromaBitdepth(8).build()))
        assertTrue(canStageHardware(null))
    }

    @Test
    fun tunneledHardwareStaysOutOfTheStageEvenForSdr() {
        assertFalse(canStageHardware(null, tunneled = true))
    }

    @Test
    fun progressiveScalingKeepsTheStageThroughWindowShrinkUntilDevicePreset() {
        assertFalse(stagesProgressiveHardware(NATURAL, scaled = false, alreadyStaged = false))
        assertTrue(stagesProgressiveHardware(NATURAL, scaled = true, alreadyStaged = false))
        assertTrue(stagesProgressiveHardware(NATURAL, scaled = false, alreadyStaged = true))
        assertFalse(stagesProgressiveHardware(DEVICE, scaled = false, alreadyStaged = true))
    }

    @Test
    fun scalingFallsBackToLanczosThenBilinear() {
        assertEquals(ENHANCED, scalingCandidate(ENHANCED, 1000, 1000, 1300, 1300, false, false, false))
        assertEquals(NATURAL, scalingCandidate(ENHANCED, 1000, 1000, 1299, 1300, false, false, false))
        assertEquals(NATURAL, scalingCandidate(ENHANCED, 1000, 1000, 1300, 1299, false, false, false))
        assertEquals(ENHANCED, scalingCandidate(ENHANCED, 1920, 1079, 2560, 1440, false, false, false))
        assertEquals(NATURAL, scalingCandidate(ENHANCED, 1920, 1080, 2560, 1440, false, false, false))
        assertEquals(NATURAL, scalingCandidate(ENHANCED, 720, 576, 1920, 1080, true, false, false))
        assertEquals(DEVICE, scalingCandidate(ENHANCED, 720, 576, 1920, 1080, true, true, false))
        assertEquals(DEVICE, scalingCandidate(ENHANCED, 720, 576, 1920, 1080, false, true, false))
        assertEquals(CRISP, scalingCandidate(CRISP, 720, 576, 1920, 1080, false, false, false))
        assertEquals(SHARP, scalingCandidate(SHARP, 720, 576, 1920, 1080, false, false, false))
        assertEquals(NATURAL, scalingCandidate(SHARP, 720, 576, 1920, 1080, false, false, true))
        assertEquals(DEVICE, scalingCandidate(CRISP, 720, 576, 1920, 1080, false, true, true))
    }

    @Test
    fun softwareColorPrefersPictureRangeThenFormatThenLimited() {
        fun endpoints(picture: Int, format: Int?): FloatArray {
            val (yOffset, cOffset, yScale, cScale) = planarColorRange(picture, format)
            return floatArrayOf(-yOffset * yScale, (1f - yOffset) * yScale,
                (128f / 255 - cOffset) * cScale, (240f / 255 - cOffset) * cScale)
        }
        val full = floatArrayOf(0f, 1f, 0f, 112f / 255)
        val limited = floatArrayOf(-16f / 219, 239f / 219, 0f, .5f)
        assertArrayEquals(full, endpoints(C.COLOR_RANGE_FULL, C.COLOR_RANGE_LIMITED), 1e-6f)
        assertArrayEquals(limited, endpoints(C.COLOR_RANGE_LIMITED, C.COLOR_RANGE_FULL), 1e-6f)
        assertArrayEquals(full, endpoints(Format.NO_VALUE, C.COLOR_RANGE_FULL), 1e-6f)
        assertArrayEquals(limited, endpoints(Format.NO_VALUE, null), 1e-6f)
    }

    @Test
    fun softwareColorUsesTheDecodedMatrixIncludingBt2020() {
        assertArrayEquals(floatArrayOf(1.402f, -.344136f, -.714136f, 1.772f),
            planarColorMatrix(VideoDecoderOutputBuffer.COLORSPACE_BT601), 1e-6f)
        assertArrayEquals(floatArrayOf(1.5748f, -.187324f, -.468124f, 1.8556f),
            planarColorMatrix(VideoDecoderOutputBuffer.COLORSPACE_BT709), 1e-6f)
        assertArrayEquals(floatArrayOf(1.4746f, -.164553f, -.571353f, 1.8814f),
            planarColorMatrix(VideoDecoderOutputBuffer.COLORSPACE_BT2020), 1e-6f)
    }

    @Test
    fun speedChangeScalesThePictureIntervalNotTheAbsoluteMediaTimeline() {
        val tenMinutesUs = 600_000_000L
        val intervalNs = pictureIntervalNs(tenMinutesUs, tenMinutesUs + 40_400, 1.01f)
        assertEquals(40_000L, intervalNs?.let { (it + 500) / 1000 })
        assertEquals(5_000_000L, pictureIntervalNs(tenMinutesUs, tenMinutesUs + 10_000, 2f))
        assertNull(pictureIntervalNs(tenMinutesUs, tenMinutesUs + 210_000, 2f))
        assertNull(pictureIntervalNs(tenMinutesUs, tenMinutesUs - 40_000, 1f))
    }
}
