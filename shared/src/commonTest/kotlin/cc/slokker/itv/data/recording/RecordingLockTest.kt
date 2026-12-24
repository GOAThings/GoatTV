package cc.slokker.itv.data.recording

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecordingLockTest {
    private fun asks(
        hasPin: Boolean = true, channels: Set<String> = emptySet(), groups: Set<String> = emptySet(), unlocked: Set<String> = emptySet(),
        playlist: String? = "home", channel: String? = "kids1", group: String? = "7",
    ) = RecordingLock.asksPin(hasPin, channels, groups, unlocked, playlist, channel, group)

    @Test
    fun aLockedChannelLocksItsRecordings() {
        assertTrue(asks(channels = setOf("home:kids1")))
        // Também sem se saber o grupo (a lista da gravação não é a aberta).
        assertTrue(asks(channels = setOf("home:kids1"), group = null))
        assertFalse(asks())
        assertFalse(asks(group = null))
        // Outro canal, ou o mesmo canal noutra lista.
        assertFalse(asks(channels = setOf("home:news", "work:kids1")))
    }

    @Test
    fun soDoesALockedGroup() {
        assertTrue(asks(groups = setOf("home:7")))
        assertFalse(asks(groups = setOf("home:8", "work:7")))
        assertFalse(asks(groups = setOf("home:7"), unlocked = setOf("home:7")))
    }

    /** De outra lista não se sabe o grupo do canal: pede-se o PIN, se essa lista tem algum bloqueado. */
    @Test
    fun anUnknownGroupCountsAsLocked() {
        assertTrue(asks(groups = setOf("home:7"), group = null))
        assertFalse(asks(groups = setOf("work:7"), group = null))
        assertFalse(asks(groups = setOf("home:7"), group = null, unlocked = setOf("home:7")))
        assertTrue(asks(groups = setOf("home:7", "home:8"), group = null, unlocked = setOf("home:7")))
        assertFalse(asks(groups = setOf("home:7"), group = null, unlocked = setOf(RecordingLock.channelUnlockKey("home", "kids1"))))
    }

    /** Com o PIN certo abre, e continua aberta nesta sessão; um grupo desbloqueado não abre um canal com PIN dele. */
    @Test
    fun thePinOpensIt() {
        val key = RecordingLock.channelUnlockKey("home", "kids1")
        assertFalse(asks(channels = setOf("home:kids1"), unlocked = setOf(key)))
        assertFalse(asks(groups = setOf("home:7"), unlocked = setOf(key)))
        assertTrue(asks(channels = setOf("home:kids1"), unlocked = setOf("home:7")))
        assertTrue(asks(channels = setOf("home:kids1"), unlocked = setOf(RecordingLock.channelUnlockKey("home", "kids2"))))
    }

    /** Sem PIN posto não há bloqueios; uma gravação antiga, sem lista ou sem canal, abre. */
    @Test
    fun withoutAPinOrAChannelNothingIsAsked() {
        assertFalse(asks(hasPin = false, channels = setOf("home:kids1"), groups = setOf("home:7")))
        assertFalse(asks(channels = setOf("home:kids1"), playlist = null))
        assertFalse(asks(channels = setOf("home:kids1"), channel = null))
    }
}
