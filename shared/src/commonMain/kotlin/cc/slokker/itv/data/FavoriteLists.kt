package cc.slokker.itv.data

import kotlin.random.Random
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Uma lista de favoritos extra (além dos "Favoritos" de sempre), com os canais por ordem. */
data class FavoriteList(val id: String, val name: String, val keys: List<String>)

/**
 * As várias listas de favoritos (Definições → Canais, desligado por defeito). Os "Favoritos" de sempre continuam no
 * sítio deles (o `favorites` da conta, que as versões antigas e o site leem); as listas extra ficam no `settings`, na
 * chave [Prefs.Key.FAVORITE_LISTS]: playlistId → `[{"id", "name", "keys": [...]}]`. Cada lista é um grupo
 * ([groupId]) a seguir aos Favoritos. As mesmas regras no Android e na Apple.
 */
object FavoriteLists {
    const val GROUP_PREFIX = "favlist:"
    const val MAX_LISTS = 20
    const val MAX_NAME = 40
    private const val MAX_KEYS = 2_000

    fun groupId(listId: String): String = GROUP_PREFIX + listId

    /** O id da lista do grupo [groupId], ou null se não é um grupo de uma lista de favoritos. */
    fun listIdOf(groupId: String): String? = if (groupId.startsWith(GROUP_PREFIX)) groupId.substring(GROUP_PREFIX.length) else null

    fun parse(e: JsonElement?): Map<String, List<FavoriteList>> {
        val obj = e as? JsonObject ?: return emptyMap()
        return obj.mapNotNull { (playlistId, v) ->
            val lists = (v as? JsonArray)?.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                val id = text(o["id"])?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                val name = text(o["name"])?.trim()?.take(MAX_NAME)?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                val keys = (o["keys"] as? JsonArray)?.mapNotNull { text(it)?.takeIf { k -> k.isNotEmpty() } }?.distinct()?.take(MAX_KEYS).orEmpty()
                FavoriteList(id, name, keys)
            }?.distinctBy { it.id }?.take(MAX_LISTS).orEmpty()
            if (lists.isEmpty()) null else playlistId to lists
        }.toMap()
    }

    /** O valor para guardar com Prefs.put (mapa → listas → mapas), sem as listas de canais vazias. */
    fun toSetting(all: Map<String, List<FavoriteList>>): Map<String, List<Map<String, Any>>> =
        all.filterValues { it.isNotEmpty() }.mapValues { (_, lists) -> lists.map { mapOf("id" to it.id, "name" to it.name, "keys" to it.keys) } }

    /** Um id para uma lista nova (único o bastante para as listas de uma pessoa). */
    fun makeId(): String = Random.nextLong().toULong().toString(36)

    /** Junta uma lista com [name] (cortado a [MAX_NAME]); com [MAX_LISTS] já não junta. */
    fun add(lists: List<FavoriteList>, id: String, name: String): List<FavoriteList> {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty() || lists.size >= MAX_LISTS || lists.any { it.id == id }) return lists
        return lists + FavoriteList(id, clean, emptyList())
    }

    fun rename(lists: List<FavoriteList>, id: String, name: String): List<FavoriteList> {
        val clean = name.trim().take(MAX_NAME)
        if (clean.isEmpty()) return lists
        return lists.map { if (it.id == id) it.copy(name = clean) else it }
    }

    fun remove(lists: List<FavoriteList>, id: String): List<FavoriteList> = lists.filter { it.id != id }

    /** Põe ou tira [key] da lista [id]. Devolve as listas e se ficou lá. */
    fun toggle(lists: List<FavoriteList>, id: String, key: String): Pair<List<FavoriteList>, Boolean> {
        val list = lists.firstOrNull { it.id == id } ?: return lists to false
        val added = key !in list.keys
        val keys = if (added) list.keys + key else list.keys - key
        return lists.map { if (it.id == id) it.copy(keys = keys) else it } to added
    }

    /** Move [key] [delta] posições dentro da lista [id] (−1 = para cima). */
    fun move(lists: List<FavoriteList>, id: String, key: String, delta: Int): List<FavoriteList> = lists.map { list ->
        if (list.id != id) return@map list
        val keys = list.keys.toMutableList()
        val from = keys.indexOf(key)
        if (from < 0) return@map list
        val to = (from + delta).coerceIn(0, keys.lastIndex)
        if (to == from) return@map list
        keys.add(to, keys.removeAt(from))
        list.copy(keys = keys)
    }

    /** "Lista 2", "Lista 3"…: o primeiro nome com [base] que ainda não existe. */
    fun nextName(lists: List<FavoriteList>, base: String): String {
        var n = lists.size + 1
        while (lists.any { it.name == "$base $n" }) n++
        return "$base $n"
    }

    private fun text(e: JsonElement?): String? = (e as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
}
