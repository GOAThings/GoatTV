package cc.slokker.itv.data.recording

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RecordingKeepTest {
    private val day = RecordingKeep.DAY_MS

    private fun info(end: Long, state: String = RecordingState.DONE, saved: Long? = null) = RecordingInfo(
        id = "a", playlistId = "p", channelKey = "k", channelName = "C", logo = null, title = "T", programmeStartMs = 0, programmeEndMs = end,
        startMs = 0, endMs = end, fileStartMs = 0, fileEndMs = end, mediaStartMs = 0, mediaEndMs = end, bytes = 1, state = state, savedAtMs = saved,
    )

    @Test
    fun offKeepsEverything() {
        assertNull(RecordingKeep.deletesAt(info(0), keepDays = 0, keepSinceMs = 0))
        assertNull(RecordingKeep.deletesAt(info(0, RecordingState.RECORDING), keepDays = 7, keepSinceMs = 0))
    }

    @Test
    fun countsFromTheEndOfTheRecording() {
        assertEquals(17 * day, RecordingKeep.deletesAt(info(10 * day), keepDays = 7, keepSinceMs = 0))
    }

    @Test
    fun turningItOnDeletesNothingAtOnce() {
        val on = RecordingKeep.with(Schedule(), 7, nowMs = 100 * day)
        assertEquals(107 * day, RecordingKeep.deletesAt(info(10 * day), on.keepDays, on.keepSinceMs))
        // Voltar a ver a mesma definição não recomeça a contagem; mudar os dias recomeça.
        assertEquals(on, RecordingKeep.with(on, 7, nowMs = 104 * day))
        assertEquals(104 * day, RecordingKeep.with(on, 14, nowMs = 104 * day).keepSinceMs)
    }

    @Test
    fun anAiredProgrammeCountsFromWhenItWasSaved() {
        // O programa deu há 20 dias; gravou-se hoje.
        assertEquals(107 * day, RecordingKeep.deletesAt(info(80 * day, saved = 100 * day), keepDays = 7, keepSinceMs = 0))
    }

    /** Um disco que volta a ligar-se com gravações antigas: primeiro a lista diz o dia, e só três dias depois é que se apagam. */
    @Test
    fun neverWithoutSayingItFirst() {
        val on = RecordingKeep.with(Schedule(), 7, nowMs = 100 * day)
        val old = info(10 * day)
        assertEquals(on, RecordingKeep.tell(on, listOf(old), nowMs = 103 * day))
        assertEquals(203 * day, RecordingKeep.due(old, on, nowMs = 200 * day))
        val told = RecordingKeep.tell(on, listOf(old), nowMs = 200 * day)
        assertEquals(203 * day, RecordingKeep.due(old, told, nowMs = 202 * day))
        assertEquals(told, RecordingKeep.tell(told, listOf(old), nowMs = 202 * day))
        // Um relógio que esteve adiantado: volta a contar.
        assertEquals(153 * day, RecordingKeep.due(old, RecordingKeep.tell(told, listOf(old), nowMs = 150 * day), nowMs = 150 * day))
        // Avisada a tempo, sai no dia.
        val inTime = RecordingKeep.tell(on, listOf(old), nowMs = 104 * day)
        assertEquals(107 * day, RecordingKeep.due(old, inTime, nowMs = 106 * day))
    }

    @Test
    fun saysTheDayOnlyNearIt() {
        assertFalse(RecordingKeep.soon(10 * day, nowMs = 6 * day))
        assertTrue(RecordingKeep.soon(10 * day, nowMs = 7 * day))
    }
}
