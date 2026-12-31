package cc.slokker.itv.media

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AudioDriftTest {
    private val rate = 48_000
    private val block = 1_024
    private val blockUs = block * 1_000_000.0 / rate

    /** Os acertos ao tocar [n] blocos, cada um com o tempo que [pts] der ao número dele (o certo, em µs). */
    private fun play(d: AudioDrift, from: Int, n: Int, pts: (Int, Long) -> Long): List<Pair<Int, Long>> =
        (from until from + n).mapNotNull { i ->
            d.next(pts(i, (i * blockUs).toLong()), block, rate)
            d.stepUs.takeIf { it != 0L }?.let { i to it }
        }

    @Test
    fun aSteadyChannelIsNeverTouched() {
        assertEquals(emptyList(), play(AudioDrift(), 0, 20_000) { _, t -> 5_000_000 + t })
        // Os tempos arredondados e a tremer dos fornecedores.
        assertEquals(emptyList(), play(AudioDrift(), 0, 20_000) { i, t -> t + listOf(0, 9_000, -14_000, 31_000, -28_000)[i % 5] })
    }

    @Test
    fun aLostSecondMovesTheClockAtOnce() {
        val d = AudioDrift()
        val steps = play(d, 0, 500) { i, t -> if (i < 100) t else t + 1_000_000 }
        assertEquals(listOf(100), steps.map { it.first })
        assertTrue(steps[0].second in 999_000..1_001_000)
    }

    @Test
    fun aHoleCanTakeSilence() {
        val d = AudioDrift()
        play(d, 0, 100) { _, t -> t }
        val before = d.writtenUs(rate)
        val pts = (100 * blockUs).toLong() + 1_000_000
        assertTrue(d.gapUs(pts, rate) in 999_000..1_001_000)
        assertTrue(d.next(pts, block, rate, fillUs = 700_000))
        assertEquals(700_000, d.silenceUs)
        assertTrue(d.stepUs in 299_000..301_000)
        assertTrue(d.writtenUs(rate) - before in 721_000..722_000)
        // A seguir está tudo certo outra vez, e nunca leva mais silêncio do que o buraco.
        assertEquals(emptyList(), play(d, 101, 500) { _, t -> t + 1_000_000 })
        d.next((601 * blockUs).toLong() + 1_500_000, block, rate, fillUs = 9_000_000)
        assertTrue(d.silenceUs in 499_000..501_000)
        assertEquals(0, d.stepUs)
    }

    @Test
    fun aRepeatedPieceIsSkipped() {
        val d = AudioDrift()
        play(d, 0, 100) { _, t -> t }
        val played = (0 until 100).count { d.next(((100 + it) * blockUs).toLong() - 700_000, block, rate) }
        // 700 ms são 33 blocos; os últimos 200 ms já não chegam para saltar e acertam-se com o relógio.
        assertTrue(played in 67..76, "$played played")
    }

    @Test
    fun timesThatStayBehindDoNotSilenceTheChannel() {
        val d = AudioDrift()
        play(d, 0, 100) { _, t -> t }
        // Um relógio que recua sempre: ao fim de segundo e meio segue-se por ele.
        val played = (0 until 1_000).count { d.next(1_000_000 - it * 10_000L, block, rate) }
        assertTrue(played > 5, "$played played")
    }

    @Test
    fun aSmallLossWaitsUntilItIsSure() {
        // Dois blocos estragados que o descodificador deitou fora (85 ms).
        val steps = play(AudioDrift(), 0, 500) { i, t -> if (i < 100) t else t + 85_000 }
        assertEquals(1, steps.size)
        assertTrue(steps[0].first in 140..150, "at ${steps[0].first}")
        assertTrue(steps[0].second in 84_000..86_000)
    }

    @Test
    fun aFewOddTimesDoNotCount() {
        assertEquals(emptyList(), play(AudioDrift(), 0, 5_000) { i, t -> if (i % 40 < 6) t + 120_000 else t })
        assertEquals(emptyList(), play(AudioDrift(), 0, 5_000) { i, t -> t + if (i % 2 == 0) 90_000 else -90_000 })
    }

    @Test
    fun manySmallLossesNeverAddUp() {
        // Um bloco perdido de 100 em 100: o que fica por acertar nunca passa do que se nota.
        val d = AudioDrift()
        var lost = 0L
        var moved = 0L
        for (i in 0 until 20_000) {
            if (i % 100 == 99) lost += blockUs.toLong()
            d.next((i * blockUs).toLong() + lost, block, rate)
            moved += d.stepUs
            assertTrue(lost - moved < 2 * AudioDrift.SLACK_US, "block $i: ${lost - moved}")
        }
    }

    @Test
    fun blocksWithoutATimeOnlyCount() {
        val d = AudioDrift()
        assertEquals(emptyList(), play(d, 0, 100) { _, t -> t })
        assertEquals(emptyList(), play(d, 100, 100) { _, _ -> -11 })
        assertEquals(emptyList(), play(d, 200, 100) { _, t -> t })
    }

    @Test
    fun aNewOutputStartsAgain() {
        val d = AudioDrift()
        play(d, 0, 100) { _, t -> t }
        d.reset()
        assertTrue(d.next(90_000_000, block, rate))
        assertEquals(0, d.stepUs)
        assertEquals(21_333, d.writtenUs(rate))
    }
}
