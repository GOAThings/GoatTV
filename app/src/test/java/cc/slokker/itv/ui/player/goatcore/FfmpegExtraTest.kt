package cc.slokker.itv.ui.player.goatcore

import androidx.media3.common.MimeTypes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class FfmpegExtraTest {
    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test
    fun vorbisBringsBothHeadersWithTheirSizes() {
        val extra = FfmpegParams.extra(MimeTypes.AUDIO_VORBIS, listOf(bytes(1, 2, 3), ByteArray(300) { 7 }))
        assertArrayEquals(bytes(0, 3, 1, 2, 3, 0, 0, 1, 44), extra.copyOf(9))
        assertEquals(3 + 300 + 6, extra.size)
        assertEquals(0, FfmpegParams.extra(MimeTypes.AUDIO_VORBIS, listOf(bytes(1))).size)
    }

    @Test
    fun alacIsPutInItsBox() =
        assertArrayEquals(bytes(0, 0, 0, 14, 0x61, 0x6c, 0x61, 0x63, 0, 0, 0, 0, 9, 8), FfmpegParams.extra(MimeTypes.AUDIO_ALAC, listOf(bytes(9, 8))))

    @Test
    fun opusTakesOnlyItsHeadAndH264AllParameters() {
        assertArrayEquals(bytes(1, 2), FfmpegParams.extra(MimeTypes.AUDIO_OPUS, listOf(bytes(1, 2), bytes(3), bytes(4))))
        assertArrayEquals(bytes(1, 2, 3), FfmpegParams.extra(MimeTypes.VIDEO_H264, listOf(bytes(1, 2), bytes(3))))
        assertEquals(0, FfmpegParams.extra(MimeTypes.VIDEO_VP9, listOf(bytes(1))).size)
        assertEquals(0, FfmpegParams.extra(MimeTypes.AUDIO_AAC, emptyList()).size)
    }

    @Test
    fun everyNameOfTheOldDecoderIsKnown() {
        for (mime in listOf(MimeTypes.VIDEO_H264, MimeTypes.VIDEO_H265, MimeTypes.VIDEO_VP8, MimeTypes.VIDEO_VP9, MimeTypes.VIDEO_MPEG2, MimeTypes.AUDIO_AAC, MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2, MimeTypes.AUDIO_AC3, MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_TRUEHD, MimeTypes.AUDIO_OPUS, MimeTypes.AUDIO_VORBIS, MimeTypes.AUDIO_FLAC))
            assertEquals(mime, true, GoatFfmpeg.nameOf(mime) != null)
    }
}
