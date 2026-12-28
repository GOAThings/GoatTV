package cc.slokker.itv.data.recording

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AiredRecordingTest {
    private val minute = 60_000L

    @Test
    fun theWindowStopsAtWhatTheServerHas() {
        // Acabou há uma hora: as margens todas.
        assertEquals(RecordingPlan.Window(99 * minute, 165 * minute), AiredRecording.window(100 * minute, 160 * minute, 1, 5, nowMs = 220 * minute))
        // Acabou agora mesmo: ainda não há mais do que o programa.
        assertEquals(160 * minute, AiredRecording.window(100 * minute, 160 * minute, 1, 5, nowMs = 161 * minute).toMs)
        assertEquals(162 * minute, AiredRecording.window(100 * minute, 160 * minute, 1, 5, nowMs = 164 * minute).toMs)
    }

    @Test
    fun aFewMissingSecondsAreFine() {
        assertTrue(AiredRecording.complete(59 * minute + 20_000, 60 * minute))
        assertFalse(AiredRecording.complete(50 * minute, 60 * minute))
        assertTrue(AiredRecording.complete(177 * minute, 180 * minute))
        // Num programa muito curto a folga não o come todo.
        assertFalse(AiredRecording.complete(10_000, minute))
        assertFalse(AiredRecording.complete(0, 5_000))
    }

    @Test
    fun givesUpAfterAWhileWithoutProgress() {
        assertEquals(listOf(1_000L, 3_000L, 10_000L, 30_000L), (0..3).map { AiredRecording.retryMs(it) })
        assertNull(AiredRecording.retryMs(4))
    }

    @Test
    fun oneConnectionWaitsUntilNobodyIsWatching() {
        assertEquals(AiredRecording.ROOM_ALONE, AiredRecording.room(watching = false, others = 0, limit = 1))
        assertEquals(AiredRecording.ROOM_NONE, AiredRecording.room(watching = true, others = 0, limit = 1))
        assertEquals(AiredRecording.ROOM_NONE, AiredRecording.room(watching = true, others = 0, limit = null))
        assertEquals(AiredRecording.ROOM_BESIDE, AiredRecording.room(watching = true, others = 0, limit = 2))
        assertEquals(AiredRecording.ROOM_NONE, AiredRecording.room(watching = true, others = 1, limit = 2))
        assertEquals(AiredRecording.ROOM_BESIDE, AiredRecording.room(watching = false, others = 1, limit = 2))
    }

    @Test
    fun jumpsInTheClockDoNotCount() {
        val span = MediaSpan()
        for (t in listOf(1_000L, 1_040, 1_080)) span.onTime(t)
        assertEquals(80, span.ms)
        // Outra ligação: o relógio recomeça noutro sítio, para trás ou muito para a frente.
        span.onTime(500)
        span.onTime(540)
        span.onTime(9_000_000)
        span.onTime(9_000_100)
        assertEquals(80 + 40 + 100, span.ms)
    }

    /** Faltam cinco minutos no arquivo: contam como passados, se as imagens seguirem daí. Uma hora perdida no meio, não. */
    @Test
    fun aHoleInTheArchiveCounts() {
        val span = MediaSpan()
        for (t in listOf(1_000L, 1_040, 301_040, 301_080)) span.onTime(t)
        assertEquals(300_080, span.ms)
        for (t in listOf(900_000L, 301_120, 301_160)) span.onTime(t)
        assertEquals(300_120, span.ms)
    }

    @Test
    fun percentNeverSaysDoneBeforeItIs() {
        val p = AiredProgramme("a", "p", "k", "C", null, "T", 0, 100, 0, 100, savedMs = 100)
        assertEquals(99, p.percent)
        assertEquals(0, p.copy(savedMs = 0).percent)
    }
}
