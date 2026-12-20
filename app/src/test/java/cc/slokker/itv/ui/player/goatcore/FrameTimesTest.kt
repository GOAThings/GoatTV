package cc.slokker.itv.ui.player.goatcore

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameTimesTest {
    @Test fun keepsTheTimesOfTheContainer() {
        // As horas de mostrar, entradas pela ordem de descodificar (I P B B), com as imagens a sair pela ordem certa.
        val t = FrameTimes(8)
        listOf(0L, 120L, 40L, 80L).forEach(t::queued)
        assertEquals(listOf(0L, 40L, 80L, 120L), listOf(0L, 40L, 80L, 120L).map(t::shown))
    }

    @Test fun decodeOrderTimesNeverStayBackwards() {
        // O ASF: a hora é a da ordem de descodificar (I=0 P=40 B=80 B=120), e as imagens saem I B B P.
        val t = FrameTimes(8)
        val out = ArrayList<Long>()
        var at = 0L
        t.queued(at)
        out += t.shown(0)
        repeat(20) {
            val p = at + 40; val b1 = at + 80; val b2 = at + 120
            listOf(p, b1, b2).forEach(t::queued)
            listOf(b1, b2, p).forEach { out += t.shown(it) }
            at += 120
        }
        // Depois da primeira que anda para trás, é sempre para a frente e sem se atrasar.
        val rest = out.drop(4)
        assertEquals(rest.sorted(), rest)
        assertEquals(at, out.last())
    }

    @Test fun lostFramesDoNotDelayTheRest() {
        val t = FrameTimes(4)
        (0L until 50L).forEach { t.queued(it * 40) }
        assertEquals(46L * 40, t.shown(46L * 40))
    }

    @Test fun lengthsBecomeStartCodes() {
        assertArrayEquals(
            byteArrayOf(0, 0, 0, 1, 7, 8, 0, 0, 0, 1, 9),
            FfmpegExtractor.annexB(byteArrayOf(0, 0, 0, 2, 7, 8, 0, 0, 0, 1, 9), 4),
        )
        assertNull(FfmpegExtractor.annexB(byteArrayOf(0, 9, 1), 2))
    }
}
