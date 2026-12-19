package cc.slokker.itv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderConnectionsTest {
    private val main = Playlist("main", PlaylistType.XTREAM, "Main", "http://example.invalid/", "viewer")
    private val alias = main.copy(id = "alias", server = "http://EXAMPLE.invalid")
    private val otherAccount = main.copy(id = "other", username = "other")

    @Test fun oneConnectionBlocksAnotherWindowOnTheSameAccount() {
        val open = listOf(ProviderConnection(main, 1))
        assertFalse(alias.hasProviderRoom(null, open))
        assertTrue(otherAccount.hasProviderRoom(1, open))
        assertTrue(main.hasProviderRoom(1, emptyList()))
    }

    @Test fun twoConnectionsAllowASecondWindowOrAReplacement() {
        val primary = ProviderConnection(main, 2)
        val secondary = ProviderConnection(alias, 2)
        assertTrue(alias.hasProviderRoom(2, listOf(primary)))
        val bothWindows = listOf(primary, secondary)
        assertFalse(alias.hasProviderRoom(2, bothWindows))
        assertTrue(alias.hasProviderRoom(2, bothWindows - secondary))
    }

    @Test fun loadedLimitIsStillUsedWhenExistingConnectionHasNoLimit() {
        val open = listOf(ProviderConnection(main, null))
        assertTrue(alias.hasProviderRoom(null, open))
        assertFalse(alias.hasProviderRoom(1, open))
        assertFalse(main.hasProviderRoom(null, listOf(ProviderConnection(main, 0), ProviderConnection(alias, 2))))
    }

    @Test fun recordingOnThePrimaryRingDoesNotSpendASecondConnection() {
        val primary = ProviderConnection(main, 2, "shared-ring")
        val sharedRecording = ProviderConnection(main, null, "shared-ring")
        val independentRecording = ProviderConnection(alias, null, "separate-ring")
        val sameChannelInAnotherTile = ProviderConnection(main, 2)
        assertTrue(alias.hasProviderRoom(2, listOf(primary, sharedRecording)))
        assertFalse(alias.hasProviderRoom(2, listOf(primary, independentRecording)))
        assertFalse(alias.hasProviderRoom(2, listOf(primary, sharedRecording, sameChannelInAnotherTile)))
    }

    @Test fun conflictingPositiveLimitsUseTheSmallerBudget() {
        val open = listOf(ProviderConnection(main, 1))
        assertFalse(alias.hasProviderRoom(2, open))
    }

    @Test fun whenThePrimaryLeavesItsRecordingStillUsesTheRing() {
        val recording = ProviderConnection(main, null, "shared-ring")
        assertFalse(alias.hasProviderRoom(1, listOf(recording)))
    }

    @Test fun portalWithASingleConnectionDoesNotNeedReportedQuota() {
        val portal = Playlist("portal", PlaylistType.STALKER, "Portal")
        assertFalse(portal.hasProviderRoom(null, listOf(ProviderConnection(portal, null))))
    }
}
