package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class GoatCoreFfmpegVideoTest {
    private val sps = byteArrayOf(0, 0, 0, 1, 0x67, 1, 2)
    private val pps = byteArrayOf(0, 0, 0, 1, 0x68, 3)

    @Test fun `h264 parameters joined in one block are split`() {
        val out = GoatCoreFfmpegVideo.parameters("video/avc", listOf(sps + pps))
        assertEquals(2, out.size)
        assertArrayEquals(sps, out[0])
        assertArrayEquals(pps, out[1])
    }

    @Test fun `three byte start codes too`() {
        val out = GoatCoreFfmpegVideo.parameters("video/avc", listOf(byteArrayOf(0, 0, 1, 0x67, 1, 2, 0, 0, 1, 0x68, 3)))
        assertArrayEquals(sps, out[0])
        assertArrayEquals(pps, out[1])
    }

    @Test fun `without parameters there are still two empty blocks`() {
        assertEquals(listOf(0, 0), GoatCoreFfmpegVideo.parameters("video/avc", emptyList()).map { it.size })
        assertEquals(listOf(0), GoatCoreFfmpegVideo.parameters("video/hevc", emptyList()).map { it.size })
    }

    @Test fun `two blocks stay as they are`() {
        val csd = listOf(sps, pps)
        assertEquals(csd, GoatCoreFfmpegVideo.parameters("video/avc", csd))
    }
}
