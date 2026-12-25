package cc.slokker.itv.ui.state

import android.util.Log
import cc.slokker.itv.data.CacheStore
import cc.slokker.itv.data.EarlyList
import cc.slokker.itv.data.ChannelIndex
import cc.slokker.itv.data.gzipBody
import cc.slokker.itv.data.of
import cc.slokker.itv.data.ContentView
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.ProContent
import cc.slokker.itv.data.ProHealthStore
import cc.slokker.itv.data.SourceHistoryStore
import cc.slokker.itv.data.ProLineup
import cc.slokker.itv.data.ProfileRepository
import cc.slokker.itv.data.Calm
import cc.slokker.itv.data.RefreshPolicy
import cc.slokker.itv.data.SentIndexes
import cc.slokker.itv.data.RefreshTracker
import cc.slokker.itv.data.api.BackendApi
import cc.slokker.itv.ui.i18n.I18n
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Os canais da lista aberta: lê-los da cache ou do fornecedor, renová-los por trás pelo intervalo das definições,
 * mandar o índice à conta, e as listas carregadas só para o segundo canal. Não decide o que se mostra: o ViewModel
 * abre a lista ([show]) e reage aos canais novos ([onRefreshed]). O [content] é a lista como se mostra (nomes limpos e
 * variantes juntas, ver ContentView); a cache e o índice da conta ficam com os canais como vêm do fornecedor.
 */
class PlaylistController(
    private val scope: CoroutineScope,
    /** Descarrega a lista do fornecedor (AppContainer.loadPlaylist). */
    private val load: suspend (Playlist) -> PlaylistContent,
    private val cache: CacheStore,
    private val backend: BackendApi,
    private val profile: ProfileStore,
    private val repository: () -> ProfileRepository,
    private val tracker: RefreshTracker,
    private val prefs: StateFlow<Prefs>,
    private val toast: (String) -> Unit,
    /** Modo TV Pro: as listas da pessoa, pela ordem, que entram na lista única. */
    private val proMembers: () -> List<Playlist> = { emptyList() },
    /** O que cada uma mostra nele: sem os canais bloqueados (ver [withoutLocked]). */
    private val proOpen: (PlaylistContent) -> PlaylistContent = { it },
    /** Modo TV Pro: as fontes que falharam, guardadas nesta TV (null nos testes). */
    private val proHealth: ProHealthStore? = null,
    /** A fiabilidade de cada fonte (ver SourceHistory): desempata as fontes do Modo TV Pro (null nos testes). */
    private val sourceHistory: SourceHistoryStore? = null,
    /** O que esta TV já mandou do índice de canais de cada lista (null nos testes: manda-se sempre que mude). */
    private val sentIndexes: SentIndexes? = null,
    /** O mesmo que [load], a abrir a lista antes de chegar toda (null: não se abre). */
    private val loadEarly: (suspend (Playlist, EarlyList) -> PlaylistContent)? = null,
    /** Chegaram canais novos da lista aberta ([guideChanged]: o guia dela também mudou). */
    private val onRefreshed: (fresh: PlaylistContent, guideChanged: Boolean) -> Unit,
) {
    private val _content = MutableStateFlow<PlaylistContent?>(null)
    val content: StateFlow<PlaylistContent?> = _content.asStateFlow()

    /** A lista aberta como veio do fornecedor (o [content] é ela com as opções da lista aplicadas). */
    private var raw: PlaylistContent? = null

    /** Listas carregadas só para o segundo canal (a principal está em [content]), como vieram. */
    private val secondContents = HashMap<String, PlaylistContent>()

    /** A última vista de cada lista do segundo canal (ou da reserva), para não a refazer a cada pedido. */
    private val secondViews = HashMap<String, Pair<ContentView.Options, PlaylistContent>>()

    /** As opções com que a lista aberta foi feita. */
    private var shownOptions: ContentView.Options? = null

    /** As definições mudaram: se as opções da lista aberta (juntar variantes, regras, nomes) são outras, ela refaz-se. */
    fun reapplyOptions() {
        val r = raw ?: return
        val options = ContentView.options(prefs.value, r.playlist.id)
        if (options == shownOptions) return
        shownOptions = options
        viewJob?.cancel()
        viewJob = scope.launch {
            val viewed = applied(r, options)
            // Entretanto abriu-se outra lista, ou chegaram canais novos (que já vêm com as opções de agora).
            if (raw !== r || shownOptions != options) return@launch
            _content.value = viewed
            onRefreshed(viewed, false)
        }
    }

    private var viewJob: Job? = null

    /** [loaded] com as opções da lista dele (ver ContentView). */
    suspend fun view(loaded: PlaylistContent): PlaylistContent = applied(loaded, ContentView.options(prefs.value, loaded.playlist.id))

    /** Limpar nomes e juntar variantes de uma lista grande leva tempo: nunca na thread do ecrã. */
    private suspend fun applied(loaded: PlaylistContent, options: ContentView.Options): PlaylistContent =
        if (options.none) loaded else withContext(Dispatchers.Default) { ContentView.apply(loaded, options) }

    private var refreshJob: Job? = null
    private var indexJob: Job? = null

    /**
     * A lista em cache, só se tiver sido carregada com os mesmos dados (servidor, credenciais, URL). A lista Pro faz-se
     * com as listas da pessoa em cache (todas, senão null).
     */
    suspend fun cached(playlist: Playlist): PlaylistContent? =
        if (ProLineup.isPro(playlist.id)) buildPro(playlist, ProLoad.CACHED) else cache.loadPlaylist(playlist)

    /** O mesmo sem a lista Pro, que não está em cache (faz-se com as outras). */
    suspend fun cachedAlone(playlist: Playlist): PlaylistContent? = cache.loadPlaylist(playlist)

    /** Descarrega [playlist] e guarda-a (conta como verificada desde que a app abriu). Os erros saem como exceção. */
    suspend fun download(playlist: Playlist, early: EarlyList? = null): PlaylistContent {
        if (ProLineup.isPro(playlist.id)) {
            return requireNotNull(buildPro(playlist, ProLoad.ANY)).also { tracker.markChecked(RefreshTracker.Slot.PLAYLIST, playlist.id) }
        }
        val loaded = if (early != null && loadEarly != null) loadEarly.invoke(playlist, early) else load(playlist)
        cache.savePlaylist(loaded)
        tracker.markChecked(RefreshTracker.Slot.PLAYLIST, playlist.id)
        return loaded
    }

    /** Chegou o resto da lista que se abriu a meio (ver EarlyList): troca-se como numa renovação, sem parar o que está a dar. */
    suspend fun completed(fresh: PlaylistContent) {
        val options = ContentView.options(prefs.value, fresh.playlist.id)
        val viewed = applied(fresh, options)
        if (_content.value?.playlist != fresh.playlist) return
        show(fresh, viewed)
        onRefreshed(viewed, true)
    }

    /** [loaded] passa a ser a lista aberta, como [viewed] (e o índice dela vai para a conta, se mudou). Sem [whole], ainda falta parte dela. */
    fun show(loaded: PlaylistContent, viewed: PlaylistContent = loaded, whole: Boolean = true) {
        raw = loaded
        shownOptions = ContentView.options(prefs.value, loaded.playlist.id)
        _content.value = viewed
        // Os canais que já estavam guardados mandaram-se quando chegaram: só falta se a conta não tiver nenhum índice.
        if (whole && profile.indexHash(loaded.playlist.id) == null) uploadIndex(loaded)
    }

    /**
     * Volta a descarregar os canais por trás se o intervalo das definições já passou. [settle]: a lista acabou de se
     * abrir com os canais guardados, e o canal está a arrancar: espera um bocado primeiro.
     */
    fun maybeRefresh(content: PlaylistContent, settle: Boolean = false) {
        val id = content.playlist.id
        if (!tracker.isDue(RefreshTracker.Slot.PLAYLIST, id, prefs.value.playlistRefreshHours, content.fetchedAt)) return
        if (refreshJob?.isActive == true) return
        tracker.attempted(RefreshTracker.Slot.PLAYLIST, id)
        refreshInBackground(content.playlist, settleMs = if (settle) RefreshPolicy.SETTLE_MS else 0)
    }

    /**
     * Volta a descarregar [playlist] sem interromper o que está a tocar, e troca os canais (se mudaram: quase sempre o
     * fornecedor dá os mesmos, e trocar, gravar e mandar tudo outra vez eram segundos de trabalho para nada).
     */
    fun refreshInBackground(playlist: Playlist, notify: Boolean = false, settleMs: Long = 0) {
        refreshJob?.cancel()
        refreshJob = scope.launch {
            delay(settleMs)
            val pro = ProLineup.isPro(playlist.id)
            val fresh = try {
                // Com um aviso no fim, há quem esteja à espera.
                if (pro) requireNotNull(buildPro(playlist, ProLoad.FRESH)) else if (notify) load(playlist) else withContext(Calm.dispatcher) { load(playlist) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (notify) toast(I18n.s.playlistLoadFailed(playlist.name, e.message ?: e.javaClass.simpleName))
                return@launch
            }
            if (_content.value?.playlist != playlist || fresh.channels.isEmpty()) return@launch
            val before = raw
            if (!pro && before != null && withContext(Calm.dispatcher) { before.sameAs(fresh) }) {
                Log.i(TAG, "Lista: igual à guardada")
                before.confirmed(fresh.fetchedAt)
                _content.value?.confirmed(fresh.fetchedAt)
                if (!cache.touchPlaylist(playlist.id, fresh.fetchedAt)) cache.savePlaylist(fresh)
                if (notify) toast(I18n.s.playlistUpdated)
                return@launch
            }
            if (!pro) cache.savePlaylist(fresh)
            val options = ContentView.options(prefs.value, playlist.id)
            val viewed = applied(fresh, options)
            if (_content.value?.playlist != playlist) return@launch
            val guideChanged = fresh.guideUrl != _content.value?.guideUrl
            raw = fresh
            shownOptions = options
            _content.value = viewed
            uploadIndex(fresh)
            onRefreshed(viewed, guideChanged)
            if (notify) toast(I18n.s.playlistUpdated)
        }
    }

    /**
     * Manda à conta o índice de grupos e canais de [content] (para o site o poder organizar), se for diferente do
     * que ela tem. Corre por trás e nunca atrapalha a TV: sem rede ou com erro, tenta-se na próxima carga.
     */
    private fun uploadIndex(content: PlaylistContent) {
        if (!repository().uploadsIndex) return
        val playlistId = content.playlist.id
        if (!profile.knowsIndexOf(playlistId)) return // lista que a conta não conhece
        indexJob?.cancel()
        indexJob = scope.launch(Calm.dispatcher) {
            val index = ChannelIndex.of(content) ?: return@launch
            val sent = sentIndexes?.of(playlistId)
            if (!index.worthSending(profile.indexHash(playlistId), sent?.shape, sent?.at ?: 0L, System.currentTimeMillis())) return@launch
            try {
                val res = backend.putPlaylistIndex(playlistId, index.gzipBody().toRequestBody(JSON_MEDIA))
                if (res.isSuccessful) {
                    profile.setIndexHash(playlistId, index.hash)
                    sentIndexes?.remember(playlistId, index.shape, System.currentTimeMillis())
                    Log.i(TAG, "Índice de canais enviado: ${content.channels.size} canais")
                } else {
                    Log.w(TAG, "Índice de canais: HTTP ${res.code()}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Índice de canais: ${e.message}")
            }
        }
    }

    private enum class ProLoad {
        /** Só as listas em cache (abrir já); falta uma, não há lista Pro. */
        CACHED,

        /** As em cache e as outras descarregadas. */
        ANY,

        /** Todas descarregadas de novo (as que falham ficam como estavam na cache). */
        FRESH,
    }

    /**
     * A lista Pro de [playlist] (ver ProContent), feita com as listas da pessoa como se mostram. Sem nenhuma lista que
     * carregue: null em [ProLoad.CACHED], exceção nos outros.
     */
    private suspend fun buildPro(playlist: Playlist, mode: ProLoad): PlaylistContent? {
        val members = proMembers().filterNot { ProLineup.isPro(it.id) }
        val loaded = coroutineScope {
            members.map { m ->
                async {
                    when (mode) {
                        ProLoad.CACHED -> cache.loadPlaylist(m)
                        ProLoad.ANY -> cache.loadPlaylist(m) ?: runCatching { download(m) }.getOrNull()
                        ProLoad.FRESH -> runCatching { download(m) }.getOrNull() ?: cache.loadPlaylist(m)
                    }
                }
            }.awaitAll()
        }
        if (mode == ProLoad.CACHED && (loaded.isEmpty() || loaded.any { it == null })) return null
        val ok = loaded.filterNotNull()
        if (ok.isEmpty()) error(I18n.s.errPlaylistEmpty(playlist.name).title)
        // Cada lista com as opções dela (nomes limpos, variantes juntas), como apareceria sozinha.
        val viewed = ok.map { proOpen(view(it)) }
        return withContext(Dispatchers.Default) { ProContent.build(ProLineup.lineupIdOf(playlist.id), viewed, proHealth, sourceHistory) }
    }

    /** Os nomes dos grupos de cada lista (da cache), para os países do Modo TV Pro: lê-se uma vez por sessão. */
    private val groupNames = java.util.concurrent.ConcurrentHashMap<String, List<String>>()

    /**
     * Os países sem tabela que se podem escolher no Modo TV Pro, pelos grupos das listas da pessoa (só as que estão em
     * cache: não descarrega nada).
     */
    suspend fun proCountries(): List<String> = withContext(Dispatchers.IO) {
        val names = proMembers().filterNot { ProLineup.isPro(it.id) }.flatMap { m ->
            groupNames[m.id] ?: run {
                val c = _content.value?.takeIf { it.playlist.id == m.id } ?: runCatching { cache.loadPlaylist(m) }.getOrNull()
                c?.categories?.map { it.name }?.also { groupNames[m.id] = it }.orEmpty()
            }
        }
        ProLineup.countriesIn(names)
    }

    /** Os canais de [playlist] para escolher o segundo canal (da cache, ou descarregados). */
    suspend fun loadForSecond(playlist: Playlist): PlaylistContent {
        _content.value?.takeIf { it.playlist.id == playlist.id }?.let { return it }
        val loaded = secondContents[playlist.id]
            ?: (cache.loadPlaylist(playlist) ?: load(playlist).also { cache.savePlaylist(it) }).also { secondContents[playlist.id] = it }
        val options = ContentView.options(prefs.value, playlist.id)
        secondViews[playlist.id]?.takeIf { it.first == options && it.second.fetchedAt == loaded.fetchedAt }?.let { return it.second }
        return applied(loaded, options).also { secondViews[playlist.id] = options to it }
    }

    /** A lista [playlistId] foi apagada: o segundo canal esquece-a. */
    fun forget(playlistId: String) {
        secondContents.remove(playlistId)
        secondViews.remove(playlistId)
    }

    /** Para o que está a correr por trás (renovar, mandar o índice). */
    fun cancelJobs() {
        viewJob?.cancel()
        refreshJob?.cancel()
        indexJob?.cancel()
    }

    /** Nada aberto, e as listas do segundo canal (têm credenciais) esquecidas. */
    fun close() {
        secondContents.clear()
        secondViews.clear()
        raw = null
        _content.value = null
    }

    private companion object {
        const val TAG = "GoatTV"
        val JSON_MEDIA = "application/json".toMediaType()
    }
}
