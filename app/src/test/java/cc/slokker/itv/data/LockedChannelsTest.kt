package cc.slokker.itv.data

import cc.slokker.itv.data.recording.RecordingLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Um canal bloqueado não se abre sem o PIN, por onde quer que se chegue a ele. */
class LockedChannelsTest {
    private val home = Playlist("home", PlaylistType.M3U, "Home")
    private fun channel(key: String, group: String, i: Int = key.hashCode()) = Channel(uid = i, key = key, num = 1, name = key, logo = null, categoryId = group)

    private val content = PlaylistContent(
        home, listOf(Category("news", "News"), Category("late", "Late")),
        listOf(channel("one", "news"), channel("two", "news"), channel("night", "late")),
        hidden = listOf(channel("one-sd", "news"), channel("night-sd", "late")),
        variants = mapOf("one" to listOf("one-sd"), "night" to listOf("night-sd")),
    )

    private fun catalog(prefs: Prefs, unlocked: Set<String> = emptySet()) = ChannelCatalog(content, prefs, emptyMap(), emptyMap(), unlocked)
    private val locked = Prefs(pinHash = "x", lockedGroups = setOf("home:late"), lockedChannels = setOf("home:two"))

    @Test
    fun `a channel asks for the pin, or its group does`() {
        val c = catalog(locked)
        assertFalse(c.asksPin(content.byKey.getValue("one")))
        assertTrue(c.asksPin(content.byKey.getValue("two")))
        assertTrue(c.asksPin(content.byKey.getValue("night")))
        // Sem PIN posto, nenhum bloqueio conta.
        assertFalse(catalog(locked.copy(pinHash = null)).asksPin(content.byKey.getValue("night")))
    }

    /** Com o PIN certo abre esse canal (senão pedia-o para sempre), e o resto do grupo continua fechado. */
    @Test
    fun `the right pin opens that channel only`() {
        val c = catalog(locked, setOf(RecordingLock.channelUnlockKey("home", "night")))
        assertFalse(c.asksPin(content.byKey.getValue("night")))
        assertTrue(c.isBlocked(content.byKey.getValue("night")))
        assertTrue(c.asksPin(content.byKey.getValue("night-sd")))
        assertFalse(catalog(locked, setOf("home:late")).asksPin(content.byKey.getValue("night-sd")))
    }

    /** Um canal livre que não abre passava à cópia dele da lista de reserva, mesmo que essa estivesse bloqueada. */
    @Test
    fun `a locked copy does not stand in for a free channel`() {
        val spare = PlaylistContent(Playlist("spare", PlaylistType.M3U, "Spare"), listOf(Category("all", "All")), listOf(channel("one", "all"), channel("night", "all")))
        val prefs = locked.copy(lockedChannels = locked.lockedChannels + "spare:one" + "spare:night")
        fun there(unlocked: Set<String> = emptySet()) = ChannelCatalog(spare, prefs, emptyMap(), emptyMap(), unlocked)
        val one = content.byKey.getValue("one")
        assertFalse(catalog(prefs).mayStandIn(spare.byKey.getValue("one"), there(), one))
        // Com o PIN dessa cópia já posto, ou sem bloqueio nenhum, pode.
        val given = setOf(RecordingLock.channelUnlockKey("spare", "one"))
        assertTrue(catalog(prefs, given).mayStandIn(spare.byKey.getValue("one"), there(given), one))
        assertTrue(catalog(prefs).mayStandIn(content.byKey.getValue("one-sd"), catalog(prefs), one))
        // O "night" já pediu o PIN para dar: a cópia dele não o pede outra vez.
        val night = content.byKey.getValue("night")
        val open = setOf(RecordingLock.channelUnlockKey("home", "night"))
        assertTrue(catalog(prefs, open).mayStandIn(spare.byKey.getValue("night"), there(open), night))
    }

    /** No Modo TV Pro os canais já não estão nos grupos da lista: os bloqueados não chegam a entrar. */
    @Test
    fun `tv pro mode is made without the locked channels`() {
        val open = content.withoutLocked(locked)
        assertEquals(listOf("one"), open.channels.map { it.key })
        assertEquals(listOf("one-sd"), open.hidden.map { it.key })
        assertEquals(mapOf("one" to listOf("one-sd")), open.variants)
        assertSame(content, content.withoutLocked(locked.copy(pinHash = null)))
        assertSame(content, content.withoutLocked(Prefs(pinHash = "x")))
    }
}
