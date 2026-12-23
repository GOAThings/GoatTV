package cc.slokker.itv.data

import android.content.Context
import android.os.SystemClock
import android.util.Log
import cc.slokker.itv.data.api.ConfigResponse
import cc.slokker.itv.data.epg.AccountGuide
import cc.slokker.itv.data.epg.PackedProgrammes
import cc.slokker.itv.data.epg.XmltvGuide
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Cache em disco da config da conta e das listas já carregadas, para a app abrir logo no último canal
 * e atualizar por trás. Fica na pasta privada da app (sem backup) e é apagada ao terminar sessão.
 */
class CacheStore(context: Context, private val gson: Gson) {

    private val dir = File(context.filesDir, "cache")

    private class CachedPlaylist(
        val version: Int,
        val playlist: Playlist,
        val categories: List<Category>,
        val channels: List<Channel>,
        val account: XtreamAccount?,
        val guideUrl: String?,
        /** 0 em caches antigas: contam como desatualizadas. */
        val fetchedAt: Long,
    )

    private class CachedReminders(val reminders: List<Reminder>)

    suspend fun loadReminders(): List<Reminder> = read("reminders.json.gz", CachedReminders::class.java)?.reminders.orEmpty().filterNotNull()

    suspend fun saveReminders(reminders: List<Reminder>) = write("reminders.json.gz", CachedReminders(reminders))

    private class CachedGuide(val version: Int, val playlistId: String, val guide: XmltvGuide)

    suspend fun loadConfig(): ConfigResponse? = read("config.json.gz", ConfigResponse::class.java)

    suspend fun saveConfig(config: ConfigResponse) = write("config.json.gz", config)

    /**
     * A lista em cache, só se tiver sido carregada com os mesmos dados (servidor, credenciais, URL). Sai já montada
     * (os grupos, as chaves), fora da thread principal: numa lista grande isso parava o ecrã.
     */
    suspend fun loadPlaylist(playlist: Playlist): PlaylistContent? = timed("Lista guardada", { "${it.channels.size} canais" }) {
        val file = File(dir, packed(fileFor(playlist.id)))
        val packed = CacheFormat.read(file) { at, input -> readPlaylist(playlist, at, input) }
        if (packed != null || file.exists()) return@timed packed
        // De antes deste formato: em JSON.
        val cached = read(fileFor(playlist.id), CachedPlaylist::class.java) ?: return@timed null
        if (cached.version != VERSION || cached.playlist != playlist || cached.channels.isNullOrEmpty()) return@timed null
        PlaylistContent(playlist, cached.categories, cached.channels, cached.account, cached.guideUrl, cached.fetchedAt)
    }

    suspend fun savePlaylist(content: PlaylistContent) = writePacked(fileFor(content.playlist.id), content.fetchedAt) { out ->
        out.text(gson.toJson(content.playlist))
        out.text(content.account?.let(gson::toJson))
        out.text(content.guideUrl)
        out.number(content.categories.size)
        for (c in content.categories) {
            out.word(c.id)
            out.text(c.name)
        }
        out.number(content.channels.size)
        for (c in content.channels) {
            out.number(c.uid)
            out.word(c.key)
            out.signed(c.num.toLong())
            out.text(c.name)
            out.word(c.logo)
            out.word(c.categoryId)
            out.word(c.streamId)
            out.text(c.url)
            out.word(c.epgId)
            out.number(c.archiveDays)
            // O que quase nenhum canal tem vai junto, em JSON.
            val rest = ChannelRest(c.userAgent, c.referrer, c.catchupType, c.catchupSource, c.radio, c.headers, c.drm)
            out.word(if (rest == NO_REST) null else gson.toJson(rest))
        }
    }

    private data class ChannelRest(
        val userAgent: String? = null,
        val referrer: String? = null,
        val catchupType: String? = null,
        val catchupSource: String? = null,
        val radio: Boolean? = null,
        val headers: Map<String, String>? = null,
        val drm: StreamDrm? = null,
    )

    private fun readPlaylist(playlist: Playlist, fetchedAt: Long, input: CacheIn): PlaylistContent? {
        if (gson.fromJson(input.text(), Playlist::class.java) != playlist) return null
        val account = input.text()?.let { gson.fromJson(it, XtreamAccount::class.java) }
        val guideUrl = input.text()
        val categories = List(input.count()) { Category(input.word()!!, input.text()!!) }
        val rests = HashMap<String, ChannelRest>()
        val channels = List(input.count()) {
            val uid = input.int()
            val key = input.word()!!
            val num = input.signed().toInt()
            val name = input.text()!!
            val logo = input.word()
            val category = input.word()!!
            val stream = input.word()
            val url = input.text()
            val epg = input.word()
            val archive = input.int()
            val rest = input.word()?.let { json -> rests.getOrPut(json) { gson.fromJson(json, ChannelRest::class.java) } } ?: NO_REST
            Channel(uid, key, num, name, logo, category, stream, url, rest.userAgent, rest.referrer, epg, archive, rest.catchupType, rest.catchupSource, rest.radio, rest.headers, rest.drm)
        }
        if (channels.isEmpty()) return null
        return PlaylistContent(playlist, categories, channels, account, guideUrl, fetchedAt)
    }

    /** A lista foi verificada agora e está igual à gravada: muda só a hora. false se ainda não está neste formato. */
    suspend fun touchPlaylist(playlistId: String, fetchedAt: Long): Boolean = Calm.io {
        synchronized(writeLock) { CacheFormat.touch(File(dir, packed(fileFor(playlistId))), fetchedAt) }
    }

    /** O guia XMLTV guardado da lista, só se vier do mesmo URL. */
    suspend fun loadGuide(playlistId: String, url: String): XmltvGuide? = timed("Guia guardado", { "${it.programmes.size} canais" }) {
        val file = File(dir, packed(guideFile(playlistId)))
        val packed = CacheFormat.read(file) { at, input ->
            if (input.text() != url) return@read null
            val names = HashMap<String, String>()
            repeat(input.count()) { names[input.text()!!] = input.word()!! }
            XmltvGuide(url, at, PackedProgrammes.read(input), names)
        }
        if (packed != null || file.exists()) return@timed packed
        val cached = read(guideFile(playlistId), CachedGuide::class.java) ?: return@timed null
        if (cached.version != VERSION || cached.playlistId != playlistId || cached.guide?.url != url) return@timed null
        cached.guide.takeIf { it.programmes != null && it.names != null }?.let { g -> XmltvGuide(g.url, g.fetchedAt, PackedProgrammes.of(g.programmes), g.names) }
            // Passa já para o formato de agora: o guia só se volta a gravar quando se renova, e até lá lia-se devagar.
            ?.also { saveGuide(playlistId, it) }
    }

    suspend fun saveGuide(playlistId: String, guide: XmltvGuide) = writePacked(guideFile(playlistId), guide.fetchedAt) { out ->
        out.text(guide.url)
        out.number(guide.names.size)
        for ((name, id) in guide.names) {
            out.text(name)
            out.word(id)
        }
        PackedProgrammes.of(guide.programmes).write(out)
    }

    private class CachedAccountGuide(val version: Int, val guide: AccountGuide)

    /** O guia da conta guardado da lista (canais associados a um canal de guia). */
    suspend fun loadAccountGuide(playlistId: String): AccountGuide? = timed("Guia da conta guardado", { "${it.programmes.size} canais" }) {
        val file = File(dir, packed(accountGuideFile(playlistId)))
        val packed = CacheFormat.read(file) { at, input ->
            if (input.text() != playlistId) return@read null
            AccountGuide(playlistId, input.text(), at, PackedProgrammes.read(input))
        }
        if (packed != null || file.exists()) return@timed packed
        val cached = read(accountGuideFile(playlistId), CachedAccountGuide::class.java) ?: return@timed null
        if (cached.version != VERSION || cached.guide?.playlistId != playlistId || cached.guide.programmes == null) return@timed null
        cached.guide.let { g -> AccountGuide(g.playlistId, g.etag, g.fetchedAt, PackedProgrammes.of(g.programmes)) }.also { saveAccountGuide(it) }
    }

    suspend fun saveAccountGuide(guide: AccountGuide) = writePacked(accountGuideFile(guide.playlistId), guide.fetchedAt) { out ->
        out.text(guide.playlistId)
        out.text(guide.etag)
        PackedProgrammes.of(guide.programmes).write(out)
    }

    suspend fun removeAccountGuide(playlistId: String) = withContext(Dispatchers.IO) { delete(accountGuideFile(playlistId)) }

    /** Quantas vezes se limpou: uma gravação que começou antes de limpar já não escreve. */
    private val clearCount = AtomicInteger()
    private val writeLock = Any()

    suspend fun clear() {
        clearCount.incrementAndGet()
        withContext(Dispatchers.IO) { synchronized(writeLock) { dir.deleteRecursively() } }
    }

    /** Esquece os canais e os guias (o da lista, o extra e o da conta) de uma lista apagada. */
    suspend fun removePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        delete(fileFor(playlistId))
        delete(guideFile(playlistId))
        delete(guideFile(playlistId + EXTRA_GUIDE_SUFFIX))
        delete(accountGuideFile(playlistId))
    }

    private fun delete(name: String) {
        File(dir, name).delete()
        File(dir, packed(name)).delete()
    }

    /** O nome do mesmo ficheiro no formato de agora (o [name] é o de antes, em JSON). */
    private fun packed(name: String) = name.removeSuffix(".json.gz") + ".bin"

    private fun fileFor(playlistId: String) = "playlist_" + playlistId.filter { it.isLetterOrDigit() } + ".json.gz"

    private fun guideFile(playlistId: String) = "epg_" + playlistId.filter { it.isLetterOrDigit() } + ".json.gz"

    private fun accountGuideFile(playlistId: String) = "epg_account_" + playlistId.filter { it.isLetterOrDigit() } + ".json.gz"

    /** O registo diz quanto demorou: num relatório de "arranca aos soluços" é o que falta saber. */
    private suspend fun <T : Any> timed(what: String, size: (T) -> String, read: suspend () -> T?): T? = withContext(Dispatchers.IO) {
        val from = SystemClock.elapsedRealtime()
        read()?.also { Log.i(TAG, "$what: ${size(it)} em ${SystemClock.elapsedRealtime() - from} ms") }
    }

    private suspend fun <T> read(name: String, type: Class<T>): T? = withContext(Dispatchers.IO) {
        val file = File(dir, name)
        if (!file.exists()) return@withContext null
        // Cache estragada ou de outra versão: ignora-se e volta-se a pedir à rede.
        runCatching { GZIPInputStream(file.inputStream()).bufferedReader().use { gson.fromJson(it, type) } }.getOrNull()
    }

    private suspend fun write(name: String, value: Any) = replace(name) { tmp -> GZIPOutputStream(tmp.outputStream()).bufferedWriter().use { gson.toJson(value, it) } }

    /** Os ficheiros grandes, no [CacheFormat]; o de antes (em JSON) sai. */
    private suspend fun writePacked(name: String, fetchedAt: Long, body: (CacheOut) -> Unit) {
        replace(packed(name)) { tmp -> CacheFormat.write(tmp, fetchedAt, body) }
        Calm.io { File(dir, name).delete() }
    }

    private suspend fun replace(name: String, write: (File) -> Unit) {
        // O lock só dentro do IO: quem chama pode estar na thread principal, e uma gravação grande demora.
        val startedAt = clearCount.get()
        Calm.io {
            synchronized(writeLock) {
                if (startedAt != clearCount.get()) return@synchronized
                runCatching {
                    dir.mkdirs()
                    // Escreve para um ficheiro temporário e troca: nunca fica meio escrito.
                    val tmp = File(dir, "$name.tmp")
                    write(tmp)
                    tmp.renameTo(File(dir, name))
                }
            }
        }
    }

    companion object {
        private const val TAG = "GoatTV"

        /** Sobe quando o formato dos modelos mudar, para não ler caches antigas. */
        private const val VERSION = 1

        private val NO_REST = ChannelRest()

        /** Junta-se ao id da lista no ficheiro do guia extra (epg_<id>extra.json.gz). */
        const val EXTRA_GUIDE_SUFFIX = "extra"
    }
}
