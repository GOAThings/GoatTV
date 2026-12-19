package cc.slokker.itv.recording

import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.ProviderConnection
import cc.slokker.itv.data.hasProviderRoom
import cc.slokker.itv.data.recording.RecordingPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingConnectionWaitTest {
    private val target = Playlist("recording", PlaylistType.XTREAM, "Fixture", "http://example.invalid", "viewer")
    private val extra = ProviderConnection(target.copy(id = "extra"), 1)
    private val wait = RecordingConnectionWait()

    @Test fun fullAccountDefersTheRecordingUntilTheSecondaryLeaves() {
        assertFalse(wait.admit("programme", target.hasProviderRoom(1, listOf(extra))))
        assertTrue(wait.admit("programme", target.hasProviderRoom(1, emptyList())))
        assertNull(wait.expiryReason("programme"))
    }

    @Test fun replacementOfThePrimaryCanUseTheSecondSlot() {
        assertTrue(wait.admit("programme", target.hasProviderRoom(2, listOf(extra.copy(limit = 2)))))
        assertNull(wait.expiryReason("programme"))
    }

    @Test fun recordingBlockedUntilTheWindowEndsReportsTheConnectionLimitOnce() {
        assertFalse(wait.admit("programme", hasRoom = false))
        assertEquals(RecordingPlan.SKIP_CONNECTION_LIMIT, wait.expiryReason("programme"))
        assertNull(wait.expiryReason("programme"))
    }

    @Test fun removingACancelledRecordingClearsItsWaitState() {
        assertFalse(wait.admit("cancelled", hasRoom = false))
        assertFalse(wait.admit("stillScheduled", hasRoom = false))
        wait.retain(setOf("stillScheduled"))
        assertNull(wait.expiryReason("cancelled"))
        assertEquals(RecordingPlan.SKIP_CONNECTION_LIMIT, wait.expiryReason("stillScheduled"))
    }
}
