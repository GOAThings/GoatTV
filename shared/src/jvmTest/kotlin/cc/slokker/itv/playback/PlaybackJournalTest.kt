package cc.slokker.itv.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackJournalTest {
    // 2026-12-10 09:00:00 UTC.
    private val t0 = 1_796_893_200_000L

    @Test
    fun keepsLinesAndSurvivesSaving() {
        val j = PlaybackJournal()
        assertTrue(j.add(t0, "Open \"CMTV HD\""))
        j.add(t0 + 1_000, "Video 1920x1080\twith a tab\nand a newline")
        val back = PlaybackJournal.decode(j.encode(t0 + 2_000), t0 + 2_000)
        assertEquals("12-10 09:00:00  Open \"CMTV HD\"\n12-10 09:00:01  Video 1920x1080 with a tab and a newline", back.report(t0 + 2_000, 0))
        // Num fuso de +1 h, e só a última linha.
        assertEquals("12-10 10:00:01  Video 1920x1080 with a tab and a newline", back.report(t0 + 2_000, 3_600_000, maxLines = 1))
    }

    @Test
    fun stampsCrossDaysAndYears() {
        assertEquals("01-01 00:00:00", PlaybackJournal.stamp(0))
        assertEquals("12-31 23:59:59", PlaybackJournal.stamp(-1_000))
        assertEquals("02-29 12:30:05", PlaybackJournal.stamp(1_709_209_805_000L))
    }

    @Test
    fun repeatsCountOnTheSameLine() {
        val j = PlaybackJournal()
        j.add(t0, "Dropped")
        j.add(t0 + 10_000, "Dropped")
        j.add(t0 + 20_000, "Dropped")
        // Dez minutos depois da última já é outra linha.
        j.add(t0 + 20_000 + PlaybackJournal.REPEAT_MS, "Dropped")
        assertEquals("12-10 09:00:20  Dropped (×3)\n12-10 09:10:20  Dropped", j.report(t0 + 700_000, 0))
        assertEquals(j.report(t0 + 700_000, 0), PlaybackJournal.decode(j.encode(t0 + 700_000), t0 + 700_000).report(t0 + 700_000, 0))
    }

    @Test
    fun aFailingCycleKeepsItsLines() {
        val j = PlaybackJournal()
        j.add(t0, "Open \"Broken\"")
        // Uma hora a falhar, a cada 5 s, sempre as mesmas 3 linhas.
        for (n in 0 until 720) {
            val at = t0 + 1_000 + n * 5_000L
            j.add(at, "Failed \"Broken\": 404 → next format")
            j.add(at + 1, "Failed \"Broken\": 404 → failover")
            j.add(at + 2, "Failed \"Broken\": 404 → give up")
        }
        assertEquals(4, j.lines.size)
        assertEquals(listOf(1, 720, 720, 720), j.lines.map { it.count })
        assertEquals("Failed \"Broken\": 404 → give up", j.lines.last().text)
    }

    @Test
    fun theSameFormatOnTheNextChannelIsItsOwnLine() {
        val j = PlaybackJournal()
        j.add(t0, "Open \"A\"")
        j.add(t0 + 1_000, "Video 1920x1080")
        j.add(t0 + 2_000, "Open \"B\"")
        j.add(t0 + 3_000, "Video 1920x1080")
        assertEquals(listOf("Open \"A\"", "Video 1920x1080", "Open \"B\"", "Video 1920x1080"), j.lines.map { it.text })
        // Abrir o mesmo canal outra vez, logo a seguir, conta na mesma linha.
        j.add(t0 + 4_000, "Open \"C\"")
        j.add(t0 + 5_000, "Open \"C\"")
        assertEquals(2, j.lines.last().count)
    }

    @Test
    fun oldAndExtraLinesGo() {
        val j = PlaybackJournal()
        j.add(t0, "old")
        repeat(PlaybackJournal.MAX) { j.add(t0 + PlaybackJournal.KEEP_MS - 1, "line $it") }
        assertEquals(PlaybackJournal.MAX, j.lines.size)
        assertEquals("line 0", j.lines.first().text)
        assertEquals(2, j.report(t0 + 1, 0, maxLines = 2).lines().size)
        assertEquals("", j.encode(t0 + 2 * PlaybackJournal.KEEP_MS))
    }

    @Test
    fun brokenSavedLinesAreSkipped() {
        val j = PlaybackJournal.decode("x\t1\tbad\n5\t0\tbad\n7\t2\tok\n\n9\tnope", 10)
        assertEquals(1, j.lines.size)
        assertEquals(2, j.lines[0].count)
        assertEquals("", PlaybackJournal.decode(null, 10).encode(10))
    }

    @Test
    fun emptyTextIsIgnored() {
        val j = PlaybackJournal()
        assertEquals(false, j.add(t0, " \n\t"))
        assertEquals("", j.encode(t0))
    }
}
