package cc.slokker.itv.ui.player.goatcore

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PsAudioStartTest {
    /** MP2, 384 kb/s, 48 kHz: tramas de 1152 bytes. */
    private fun frame() = ByteArray(1152) { 0x22 }.also {
        it[0] = 0xFF.toByte(); it[1] = 0xFD.toByte(); it[2] = 0xE4.toByte(); it[3] = 0
    }

    private fun packet(id: Int, payload: ByteArray) =
        byteArrayOf(0, 0, 1, id.toByte(), 0, 0, 0x80.toByte(), 0, 0) + payload

    /** O fim de uma trama, com uns bytes que parecem um cabeçalho, e mais duas tramas (a última cortada). */
    private fun middle() = ByteArray(201) { 0x22 }.also { it[50] = 0xFF.toByte(); it[51] = 0xE0.toByte() } + frame() + frame().copyOf(600)

    @Test
    fun clearsWhatComesBeforeTheFirstWholeFrameOnlyOnce() {
        val start = PsAudioStart()
        val first = packet(0xC0, middle())
        start.packet(first, 0, first.size)
        assertArrayEquals(ByteArray(201), first.copyOfRange(9, 210))
        assertArrayEquals(frame(), first.copyOfRange(210, 210 + 1152))
        val later = packet(0xC0, middle())
        start.packet(later, 0, later.size)
        assertArrayEquals(packet(0xC0, middle()), later)
        start.reset()
        start.packet(later, 0, later.size)
        assertEquals(0, later[59].toInt())
    }

    @Test
    fun leavesOtherTracksAlone() {
        val start = PsAudioStart()
        for (id in listOf(0xE0, 0xBD)) {
            val p = packet(id, middle())
            start.packet(p, 0, p.size)
            assertArrayEquals(packet(id, middle()), p)
        }
    }

    @Test
    fun givesUpWhenTwoFramesNeverFit() {
        val start = PsAudioStart()
        val short = frame().copyOf(900)
        repeat(16) { packet(0xC0, short).also { p -> start.packet(p, 0, p.size) } }
        val p = packet(0xC0, short)
        start.packet(p, 0, p.size)
        assertArrayEquals(packet(0xC0, short), p)
    }
}
