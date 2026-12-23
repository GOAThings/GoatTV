package cc.slokker.itv.data

import android.content.Context

/** O último índice de canais que esta TV mandou à conta, por lista (ver ChannelIndex.worthSending). */
class SentIndexes(context: Context) {
    class Sent(val shape: String, val at: Long)

    private val store = context.getSharedPreferences("sent_indexes", Context.MODE_PRIVATE)

    fun of(playlistId: String): Sent? {
        val saved = store.getString(playlistId, null) ?: return null
        return Sent(saved.substringBefore('|'), saved.substringAfter('|').toLongOrNull() ?: return null)
    }

    fun remember(playlistId: String, shape: String, at: Long) = store.edit().putString(playlistId, "$shape|$at").apply()
}
