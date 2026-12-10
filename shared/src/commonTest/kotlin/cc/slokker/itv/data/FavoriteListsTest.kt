package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

class FavoriteListsTest {
    private fun settingsOf(json: String) = Json.parseToJsonElement(json) as JsonObject

    @Test
    fun offByDefault() {
        val p = Prefs.from(settingsOf("{}"))
        assertFalse(p.favoriteListsOn)
        assertTrue(p.favoriteLists.isEmpty())
    }

    @Test
    fun parsesAndDropsBadEntries() {
        val s = settingsOf(
            """{"favorite_lists_on":true,"favorite_lists":{"p1":[
                {"id":"a","name":" Sport ","keys":["k1","k2","k1",""]},
                {"id":"","name":"no id"},
                {"id":"b","name":"  "},
                {"id":"a","name":"dup"}
            ],"p2":[]}}""",
        )
        val p = Prefs.from(s)
        assertTrue(p.favoriteListsOn)
        assertEquals(mapOf("p1" to listOf(FavoriteList("a", "Sport", listOf("k1", "k2")))), p.favoriteLists)
    }

    @Test
    fun roundTripsThroughPrefsPut() {
        val lists = mapOf("p1" to listOf(FavoriteList("a", "Kids", listOf("k2", "k1"))), "p2" to emptyList())
        val s = Prefs.put(JsonObject(emptyMap()), Prefs.Key.FAVORITE_LISTS, FavoriteLists.toSetting(lists))
        assertEquals(mapOf("p1" to listOf(FavoriteList("a", "Kids", listOf("k2", "k1")))), Prefs.from(s).favoriteLists)
    }

    @Test
    fun groupIds() {
        assertEquals("favlist:x1", FavoriteLists.groupId("x1"))
        assertEquals("x1", FavoriteLists.listIdOf("favlist:x1"))
        assertNull(FavoriteLists.listIdOf("Sports"))
    }

    @Test
    fun addRenameToggleMoveRemove() {
        var lists = FavoriteLists.add(emptyList(), "a", "List 1")
        lists = FavoriteLists.add(lists, "b", FavoriteLists.nextName(lists, "List"))
        assertEquals(listOf("List 1", "List 2"), lists.map { it.name })
        // O mesmo id ou um nome vazio não juntam nada.
        assertEquals(lists, FavoriteLists.add(lists, "a", "Again"))
        assertEquals(lists, FavoriteLists.add(lists, "c", "   "))

        lists = FavoriteLists.rename(lists, "b", "  Films  ")
        assertEquals("Films", lists[1].name)
        assertEquals(lists, FavoriteLists.rename(lists, "b", ""))

        val (withK1, added) = FavoriteLists.toggle(lists, "a", "k1")
        assertTrue(added)
        val (withBoth, _) = FavoriteLists.toggle(withK1, "a", "k2")
        assertEquals(listOf("k1", "k2"), withBoth[0].keys)
        assertEquals(listOf("k2", "k1"), FavoriteLists.move(withBoth, "a", "k2", -1)[0].keys)
        val (without, stillIn) = FavoriteLists.toggle(withBoth, "a", "k1")
        assertFalse(stillIn)
        assertEquals(listOf("k2"), without[0].keys)

        assertEquals(listOf("a"), FavoriteLists.remove(lists, "b").map { it.id })
    }

    @Test
    fun capsListCount() {
        var lists = emptyList<FavoriteList>()
        repeat(FavoriteLists.MAX_LISTS + 3) { lists = FavoriteLists.add(lists, "id$it", "L$it") }
        assertEquals(FavoriteLists.MAX_LISTS, lists.size)
    }

    @Test
    fun nextNameSkipsTaken() {
        val lists = listOf(FavoriteList("a", "List 2", emptyList()))
        assertEquals("List 3", FavoriteLists.nextName(lists, "List"))
    }

    @Test
    fun removingAPlaylistDropsItsLists() {
        val s = settingsOf("""{"favorite_lists":{"p1":[{"id":"a","name":"A","keys":[]}],"p2":[{"id":"b","name":"B","keys":[]}]}}""")
        val out = Prefs.removePlaylist(s, "p1")!!
        assertEquals(setOf("p2"), Prefs.from(out).favoriteLists.keys)
    }
}
