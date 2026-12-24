package cc.slokker.itv.playback

import kotlin.math.roundToLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A cadência medida pelas imagens, nos canais que não a dizem. */
class FpsEstimatorTest {
    /** [n] imagens a [fps], com os tempos em 90 kHz como no TS (arredondados a µs, como os leitores os dão). */
    private fun pictures(fps: Double, n: Int = 40, start: Long = 10_000_000L): List<Long> {
        val ticks = 90_000.0 / fps
        return (0 until n).map { start + ((it * ticks).roundToLong() * 1_000_000.0 / 90_000).roundToLong() }
    }

    /** A primeira medida que sai destas imagens; -1 se não sai nenhuma. */
    private fun measure(times: List<Long>): Double {
        val e = FpsEstimator()
        return times.map(e::add).firstOrNull { it > 0 } ?: -1.0
    }

    @Test
    fun knowsTheRatesOfTv() {
        for ((fps, expected) in listOf(25.0 to 25.0, 50.0 to 50.0, 30_000 / 1001.0 to 29.97, 60_000 / 1001.0 to 59.94, 24_000 / 1001.0 to 23.976)) {
            assertEquals(expected, measure(pictures(fps)), "$fps")
        }
    }

    @Test
    fun waitsForEnoughPictures() {
        assertEquals(-1.0, measure(pictures(25.0, n = FpsEstimator.FRAMES - 1)))
        assertEquals(25.0, measure(pictures(25.0, n = FpsEstimator.FRAMES)))
    }

    /** Pela ordem em que se descodificam: a P antes das duas ou três B que se mostram antes dela. */
    @Test
    fun picturesMayComeOutOfOrder() {
        for (b in 1..3) {
            val shown = pictures(25.0, n = 60)
            val decoded = shown.chunked(b + 1).flatMap { group -> listOf(group.last()) + group.dropLast(1) }
            assertEquals(25.0, measure(decoded), "$b B")
        }
    }

    @Test
    fun droppedPicturesAndJumpsDoNotFoolIt() {
        // Uma imagem largada a cada 7 (o intervalo dobra) continua a dar 25.
        assertEquals(25.0, measure(pictures(25.0, n = 60).filterIndexed { i, _ -> i % 7 != 3 }))
        // Três imagens largadas seguidas (120 ms sem nenhuma) também não.
        assertEquals(25.0, measure(pictures(25.0, n = 60).filterIndexed { i, _ -> i !in 20..22 }))
        // O programa anterior a 50 e depois um salto para outro a 25: conta só o novo.
        assertEquals(25.0, measure(pictures(50.0, n = 10) + pictures(25.0, n = 40, start = 900_000_000L)))
    }

    /** Um formato com as horas em milissegundos (33, 33, 34): 29,97 e 30 não se separam, mas são da mesma família. */
    @Test
    fun timesInMilliseconds() {
        val times = (0 until 40).map { (it * 1000 / 29.97).roundToLong() * 1000 }
        assertTrue(measure(times) in 29.9..30.05)
    }

    @Test
    fun ratesNobodyUsesStayAsTheyAre() {
        assertEquals(15.0, FrameRates.snap(15.0))
        assertEquals(25.0, FrameRates.snap(25.1))
    }
}
