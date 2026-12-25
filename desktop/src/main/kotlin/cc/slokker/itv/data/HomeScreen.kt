package cc.slokker.itv.data

import android.content.Context

/** Um canal nas linhas do ecrã inicial da Android TV. */
class HomeItem(val channel: Channel, val playlistId: String, val now: EpgEntry?, val upcoming: List<EpgEntry>)

/** No Windows não há ecrã inicial com canais. */
@Suppress("UNUSED_PARAMETER")
class HomeScreen(context: Context) {
    suspend fun update(items: List<HomeItem>) {}

    suspend fun clear() {}
}
