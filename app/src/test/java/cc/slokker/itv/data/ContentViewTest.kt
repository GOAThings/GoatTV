package cc.slokker.itv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentViewTest {
    private val playlist = Playlist("p", PlaylistType.M3U, "P", url = "https://example.com/list.m3u")
    private fun channel(uid: Int, name: String, group: String) = Channel(uid = uid, key = "k$uid", num = uid, name = name, logo = null, categoryId = group)
    private val raw = PlaylistContent.build(
        playlist, listOf(Category("1", "PT | Desporto"), Category("2", "UK | Sports"), Category("3", "PT | ")),
        listOf(channel(1, "PT: Um", "1"), channel(2, "UK: Two", "2"), channel(3, "Três", "3"), channel(4, "Quatro", "?")),
    )
    private fun view(vararg rules: NameRule, prefs: Prefs = Prefs()) = ContentView.apply(raw, ContentView.options(prefs.copy(groupRules = mapOf("p" to rules.toList())), "p"))

    @Test
    fun `group rules change only the names that are shown`() {
        val shown = view(NameRule("pt | ", ""), NameRule("UK | ", ""))
        assertEquals("Desporto", shown.categoryName("1"))
        assertEquals("Sports", shown.categoryName("2"))
        // Sem nada que sobre, fica como estava; "Outros" é nosso e não muda.
        assertEquals("PT | ", shown.categoryName("3"))
        assertEquals(PlaylistContent.OTHERS, shown.categories.last().name)
        // Os canais ficam como estavam (as regras deles são outras), e os ids também.
        assertEquals("PT: Um", shown.byKey.getValue("k1").name)
        assertEquals(raw.categories.map { it.id }, shown.categories.map { it.id })
    }

    @Test
    fun `the country filter and the uploaded index keep the provider's names`() {
        val shown = view(NameRule("PT | ", ""), NameRule("UK | ", ""))
        assertEquals(raw.categories, shown.listed)
        assertEquals("UK | Sports", shown.listedName("2"))
        val catalog = ChannelCatalog(shown, Prefs(groupCountries = mapOf("p" to listOf("pt"))), emptyMap(), emptyMap(), emptySet())
        assertTrue(catalog.isGroupHidden("2"))
        assertTrue(!catalog.isGroupHidden("1"))
        assertEquals(ChannelIndex.of(raw)?.hash, ChannelIndex.of(shown)?.hash)
    }

    @Test
    fun `without rules it is the same list`() {
        assertSame(raw, ContentView.apply(raw, ContentView.options(Prefs(), "p")))
        assertEquals(raw.categories, raw.listed)
    }
}
