package cc.slokker.itv.ui

import cc.slokker.itv.ui.player.SLEEP_WARNING_MS
import cc.slokker.itv.data.GroupCountries
import cc.slokker.itv.data.SubscriptionRules
import cc.slokker.itv.data.recording.RecordingResumeRules
import java.util.Locale
import cc.slokker.itv.data.SportsSource
import cc.slokker.itv.data.SportsHubResult
import cc.slokker.itv.data.SportsMemory
import cc.slokker.itv.data.SportsHub
import cc.slokker.itv.data.SportsGame
import cc.slokker.itv.data.AppRelease
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.CatchupRules
import cc.slokker.itv.data.Category
import cc.slokker.itv.data.HomeItem
import cc.slokker.itv.data.PhoneChannelList
import cc.slokker.itv.data.PhoneGuideItem
import cc.slokker.itv.data.PhoneRules
import cc.slokker.itv.data.PinAttempts
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.data.SafeInput
import cc.slokker.itv.data.Updater
import cc.slokker.itv.IPTV_USER_AGENT
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.common.ErrorInfo
import cc.slokker.itv.data.api.EpgResult
import cc.slokker.itv.ui.state.GuideController
import cc.slokker.itv.ui.state.ParentalControl
import cc.slokker.itv.ui.state.PlaybackState
import cc.slokker.itv.ui.state.PlaylistController
import cc.slokker.itv.ui.state.ProfileStore
import cc.slokker.itv.ui.state.Reminders
import cc.slokker.itv.ui.common.explainPlaylistError
import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import cc.slokker.itv.ItvApp
import cc.slokker.itv.data.Audience
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.ChannelMatch
import cc.slokker.itv.data.entry
import cc.slokker.itv.data.ProviderOutage
import cc.slokker.itv.data.ProContent
import cc.slokker.itv.data.ProSet
import cc.slokker.itv.data.ProLineup
import cc.slokker.itv.data.SendRequest
import cc.slokker.itv.data.SendToTv
import cc.slokker.itv.playback.IdleWatch
import cc.slokker.itv.playback.SleepEnd
import cc.slokker.itv.playback.SleepRules
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.playback.SourceHistory
import cc.slokker.itv.playback.SourceReliability
import cc.slokker.itv.playback.SourceStats
import cc.slokker.itv.ui.player.engine.BackupStream
import cc.slokker.itv.ui.player.engine.PlaybackRequest
import kotlinx.coroutines.withTimeoutOrNull
import cc.slokker.itv.data.ChannelCatalog
import cc.slokker.itv.data.GroupNames
import cc.slokker.itv.data.EarlyList
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.ProviderConnection
import cc.slokker.itv.data.hasProviderRoom
import cc.slokker.itv.data.kind
import cc.slokker.itv.data.sharesConnectionsWith
import cc.slokker.itv.data.AccountProfile
import cc.slokker.itv.data.LiveWait
import cc.slokker.itv.data.LocalProfile
import cc.slokker.itv.data.FavoriteList
import cc.slokker.itv.data.FavoriteLists
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.ProfileRepository
import cc.slokker.itv.data.TestModeProfile
import cc.slokker.itv.data.ProfileKeys.string
import cc.slokker.itv.data.RefreshTracker
import cc.slokker.itv.data.SessionStore
import cc.slokker.itv.data.SpecialCategory
import cc.slokker.itv.data.api.BackendDevice
import cc.slokker.itv.data.api.BackendUser
import cc.slokker.itv.data.api.ConfigResponse
import cc.slokker.itv.data.api.EpgCountryInfo
import cc.slokker.itv.data.api.EpgCountryResult
import cc.slokker.itv.data.api.EpgGuideChannel
import cc.slokker.itv.data.api.EpgMapping
import cc.slokker.itv.ui.player.NetMonitor
import cc.slokker.itv.ui.player.engine.PortalLinks
import cc.slokker.itv.ui.player.engine.StalkerLinks
import cc.slokker.itv.data.api.accountBody
import cc.slokker.itv.data.api.toPlaylist
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlin.random.Random
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.util.Log
import cc.slokker.itv.BuildConfig
import cc.slokker.itv.data.BugReport
import retrofit2.HttpException
import java.io.IOException
import cc.slokker.itv.data.at
import cc.slokker.itv.data.after
import cc.slokker.itv.data.isOn
import cc.slokker.itv.data.withoutLocked
import cc.slokker.itv.data.recording.AiredProgramme
import cc.slokker.itv.data.recording.AiredRecording
import cc.slokker.itv.data.recording.RecordingInfo
import cc.slokker.itv.data.recording.RecordingLock
import cc.slokker.itv.data.recording.RecordingPlan
import cc.slokker.itv.data.recording.RecordingReason
import cc.slokker.itv.data.recording.RecordingState
import cc.slokker.itv.data.recording.Schedule
import cc.slokker.itv.data.recording.ScheduledRecording
import cc.slokker.itv.data.recording.SeriesRule
import cc.slokker.itv.recording.AiredSource
import cc.slokker.itv.recording.RecordingManager
import cc.slokker.itv.ui.player.ChannelFeed
import java.io.File

/** Estado das atualizações da app. */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: AppRelease) : UpdateState
    data class Downloading(val release: AppRelease, val progress: Float) : UpdateState

    /** Descarregada, à espera de se dizer que sim. */
    data class Ready(val release: AppRelease, val file: File) : UpdateState
    data class Installing(val release: AppRelease, val file: File) : UpdateState
    data class Failed(val message: String) : UpdateState
}

/** O envio de um relatório (Definições → Conta). */
sealed interface ReportState {
    data object Idle : ReportState
    data object Sending : ReportState
    data class Sent(val id: String) : ReportState
    data class Failed(val message: String) : ReportState
}

sealed interface Screen {
    data object Starting : Screen
    /** Primeira vez: conta GOAT (recomendada) ou listas só nesta TV. */
    data object Welcome : Screen
    data object Activation : Screen
    data class Loading(val message: String, val error: ErrorInfo? = null) : Screen
    data object Player : Screen
    data object Settings : Screen
}

/**
 * Estado da app e fluxo entre ecrãs: Boas-vindas → Ativação (conta) ou listas nesta TV → Carregar → Player
 * (com painéis de canais e grupos).
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val c = (app as ItvApp).container

    /** A ligação do canal a tocar (página Ligação, gráfico no vídeo e aviso de paragens). */
    val net = NetMonitor(app)

    /** "Testar este canal" e "Testar esta lista" (os painéis das definições, na TV e no telemóvel). */
    val channelProbe = cc.slokker.itv.ui.player.ChannelProbe(viewModelScope, net)
    val listProbe = cc.slokker.itv.data.ListProbe(viewModelScope, c.iptvHttp)

    private val _screen = MutableStateFlow<Screen>(Screen.Starting)
    val screen: StateFlow<Screen> = _screen.asStateFlow()

    private val _email = MutableStateFlow<String?>(null)
    val email: StateFlow<String?> = _email.asStateFlow()

    /** O nome desta TV na conta (thegoat.systems/conta → Dispositivos). */
    private val _deviceName = MutableStateFlow<String?>(null)
    val deviceName: StateFlow<String?> = _deviceName.asStateFlow()
    private var userId: String? = null

    /**
     * Sem conta: listas, favoritos e definições ficam só nesta TV (LocalStore), e as listas gerem-se aqui.
     * Com conta (false), vêm de thegoat.systems e são iguais em todos os dispositivos.
     */
    private val _local = MutableStateFlow(false)
    val local: StateFlow<Boolean> = _local.asStateFlow()

    /** As Definições abrem já no formulário de lista nova (primeira lista sem conta). */
    var settingsStartAtNewPlaylist = false
        private set

    /** Definições e favoritos desta TV, a passar para a conta que se acabou de ligar (ver adoptLocalProfile). */
    private var pendingLocalProfile: ConfigResponse? = null

    /** Listas, favoritos, recentes e definições, e a gravação deles (ver ProfileStore). */
    private val profile = ProfileStore(
        viewModelScope, c.gson,
        repository = ::repository,
        generation = { sessionGeneration },
        onSaveFailed = { code -> showToast(if (code == null) I18n.s.saveOffline else I18n.s.saveFailed(code), NoticeMark.WARNING) },
        onLanguage = Strings::apply,
    )

    val playlists: StateFlow<List<Playlist>> = profile.playlists

    private val localProfile = LocalProfile(c.local)
    private val accountProfile = AccountProfile(c.backend, c.cache)
    private val testModeProfile = TestModeProfile(c.backend, c.cache)

    /**
     * Onde vive o perfil agora. Sem conta, ou ainda sem sessão (a primeira lista nas boas-vindas): nesta TV. Com conta:
     * na conta, ou, no modo de teste, numa conta só de leitura.
     */
    private fun repository(): ProfileRepository = when {
        _local.value || c.token == null -> localProfile
        c.testMode || c.readOnly -> testModeProfile
        else -> accountProfile
    }

    /** Listas e guias já verificados desde que a app abriu, e a última tentativa de cada (ver RefreshTracker). */
    private val refreshes = RefreshTracker()

    /** Os canais da lista aberta, a renovação por trás e as listas do segundo canal (ver PlaylistController). */
    private val lists = PlaylistController(
        viewModelScope, { c.loadPlaylist(it) }, c.cache, c.backend, profile, ::repository, refreshes, profile.prefs, ::showToast,
        loadEarly = { playlist, early -> c.loadPlaylist(playlist, early) },
        onRefreshed = { fresh, guideChanged ->
            if (guideChanged) guide.open(fresh)
            playback.onContentRefreshed(fresh)
        },
        proMembers = { playlists.value.filterNot { it.id in prefs.value.proSkip } },
        proOpen = { it.withoutLocked(prefs.value) },
        proHealth = c.proHealth,
        sourceHistory = c.sourceHistory,
        sentIndexes = c.sentIndexes,
    )

    val content: StateFlow<PlaylistContent?> = lists.content

    /** `favorites` da conta: playlistId → channelKeys. */
    val favorites: StateFlow<Map<String, List<String>>> = profile.favorites

    /** O formato que funcionou nas Xtream (null = Auto). */
    val streamFormat: StateFlow<String?> = profile.streamFormat

    val prefs: StateFlow<Prefs> = profile.prefs

    /** Textos na língua da app (a escolhida, ou a do sistema). Mudam quando a língua muda. */
    val strings: StateFlow<Strings> = prefs
        .map { Strings.of(getApplication()).also { s -> I18n.s = s } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, I18n.s)

    init {
        // Preferências que vivem fora do Compose: User-Agent dos pedidos e cópia local do arranque automático.
        viewModelScope.launch {
            prefs.collect { p ->
                c.userAgent = SafeInput.headerSafe(p.userAgent).ifBlank { IPTV_USER_AGENT }
                if (content.value != null) c.session.setAutoStart(p.autoStart)
                // Juntar variantes, regras ou nomes da lista aberta mudaram (aqui ou noutro sítio): ela refaz-se.
                lists.reapplyOptions()
            }
        }
    }

    /** Grupos bloqueados já desbloqueados com o PIN nesta sessão. */
    val unlocked: StateFlow<Set<String>> get() = parental.unlocked

    /** O canal a tocar, o grupo do zapping, o anterior, o catch-up e o segundo canal (ver PlaybackState). */
    private val playback = PlaybackState(::catalog, ::catalogFor, onTuned = ::scheduleSaveLast)

    /** Grupo do canal a ver: é por ele que CH+/CH− navegam e é o que o painel de canais abre. */
    val selectedCategory: StateFlow<String> = playback.selectedCategory

    val playing: StateFlow<Channel?> = playback.playing

    /** Últimos canais vistos (`settings.recent_channels`): playlistId → channelKeys, o mais recente primeiro. */
    val recents: StateFlow<Map<String, List<String>>> = profile.recents

    /** Programa a ver em catch-up (null = em direto). */
    val catchup: StateFlow<Catchup?> = playback.catchup

    /** Hora a que o temporizador para a app (null = desligado). Só nesta TV, até a app fechar. */
    private val _sleepAt = MutableStateFlow<Long?>(null)
    val sleepAt: StateFlow<Long?> = _sleepAt.asStateFlow()

    /** O programa até ao fim do qual ele espera ([SleepEnd.id]); null = os minutos que se escolheram, ou desligado. */
    private val _sleepUntil = MutableStateFlow<String?>(null)
    val sleepUntil: StateFlow<String?> = _sleepUntil.asStateFlow()
    private var sleepFollow: Job? = null

    /**
     * "Ouvir em segundo plano" ligado ou desligado no leitor do telemóvel, só até a app fechar; null = o das definições
     * (Prefs.backgroundAudio).
     */
    private val _backgroundAudioSession = MutableStateFlow<Boolean?>(null)
    val backgroundAudioSession: StateFlow<Boolean?> = _backgroundAudioSession.asStateFlow()

    fun setBackgroundAudioSession(on: Boolean) {
        _backgroundAudioSession.value = on
    }

    /** Lembretes de programas (só nesta TV). */
    private val reminderList = Reminders(viewModelScope, c.cache, { content.value?.playlist?.id }, ::notify, ::logoOf) { cc.slokker.itv.data.ReminderAlarm.arm(getApplication(), it) }
    val reminders: StateFlow<List<Reminder>> = reminderList.reminders

    /** Segundo canal no ecrã (imagem na imagem / dividido). Pode ser de outra lista (outro fornecedor). */
    /** Os canais extra no ecrã com o principal (2, 3 ou 4 ao todo). */
    val extras: StateFlow<List<PlaybackState.SecondView>> = playback.extras

    private val _update = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val update: StateFlow<UpdateState> = _update.asStateFlow()

    /** Versão nova encontrada sozinha, por avisar: na TV um cartão no player, no telemóvel um aviso curto. */
    private val _updateNotice = MutableStateFlow<AppRelease?>(null)
    val updateNotice: StateFlow<AppRelease?> = _updateNotice.asStateFlow()
    private var lastUpdateCheck = 0L

    private val _report = MutableStateFlow<ReportState>(ReportState.Idle)
    val report: StateFlow<ReportState> = _report.asStateFlow()

    /** Canal pedido por um link do ecrã inicial, à espera de a lista carregar: (playlistId, channelKey). */
    private var pendingLink: Pair<String, String>? = null

    /**
     * Um canal aberto de fora (notificação, voz, link): o telemóvel sai do ecrã inicial para o mostrar. Fica ligado
     * até o ecrã o tratar (ao arrancar pela notificação, o telemóvel ainda não está a ouvir).
     */
    private val _openedFromOutside = MutableStateFlow(false)
    val openedFromOutside: StateFlow<Boolean> = _openedFromOutside.asStateFlow()
    fun openedFromOutsideHandled() { _openedFromOutside.value = false }

    /** Canal pedido por voz ("Ok Google, põe a RTP 1 na GoatTV") à espera de a lista carregar: o nome dito. */
    private var pendingVoice: String? = null

    /** O PIN, os grupos desbloqueados nesta sessão e as Definições desbloqueadas (ver ParentalControl). */
    private val parental = ParentalControl(
        prefs, profile::setPref,
        attempts = {
            val store = getApplication<Application>().getSharedPreferences("pin_attempts", Context.MODE_PRIVATE)
            PinAttempts(store.getInt("failures", 0), store.getLong("last_failure_at", 0L)) { failures, at ->
                store.edit { putInt("failures", failures).putLong("last_failure_at", at) }
            }
        },
        onLocksChanged = { publishHome(locksChanged = true) },
    )

    /** O guia: XMLTV da lista e o extra, o da conta e as associações, o desvio horário e os logótipos (ver GuideController). */
    private val guide = GuideController(viewModelScope, c.epg, c.backend, content, prefs, ::repository, refreshes, ::showToast)

    /** Canais da lista atual associados a um canal de guia da conta (channelKey → associação). */
    val epgMappings: StateFlow<Map<String, EpgMapping>> = guide.mappings

    /** Os logótipos que substituem os da lista (channelKey → URL), na lista em uso (ver GuideController.channelLogos). */
    val channelLogos: StateFlow<Map<String, String>> = guide.channelLogos

    /** Muda quando chega guia novo: a grelha e as listas voltam a ler. */
    val epgVersion: StateFlow<Int> get() = guide.version

    private val _notices = kotlinx.coroutines.channels.Channel<AppNotice>(kotlinx.coroutines.channels.Channel.BUFFERED)

    /** Os avisos curtos, um a um, para a ilha (os que chegarem antes de ela existir esperam). */
    val notices: Flow<AppNotice> = _notices.receiveAsFlow()

    private var retryAction: () -> Unit = { startLoading(resume = true) }
    private var loadJob: Job? = null
    private var saveLastJob: Job? = null
    /** Sobe ao terminar sessão: o que ainda vinha a caminho vê que já não é desta sessão e não grava nada. */
    private var sessionGeneration = 0

    private var startedOnce = false

    /** Último canal à espera de ser gravado: (playlistId, channelKey). */
    private var pendingLast: Pair<String, String>? = null

    init {
        viewModelScope.launch {
            c.sessionEnded.collect {
                // Modo de teste: segue com a cache (a sessão de teste é falsa e o servidor recusa-a).
                if (_screen.value != Screen.Activation && !c.testMode) {
                    resetToActivation()
                    showToast(I18n.s.sessionEnded, NoticeMark.WARNING)
                }
            }
        }
        // Com a app aberta horas a fio, as listas e o guia também se renovam pelo intervalo escolhido.
        // Uma instalação que o Android recusou: fica o motivo nas Definições (e dá para tentar outra vez).
        viewModelScope.launch {
            c.updater.installFailures.collect { reason -> if (reason == null) installCancelled() else updateFailed(reason) }
        }
        // Atualizações da app: pouco depois de abrir e depois de 12 em 12 horas.
        viewModelScope.launch {
            delay(UPDATE_FIRST_CHECK_MS)
            while (true) {
                if (System.currentTimeMillis() - lastUpdateCheck >= UPDATE_INTERVAL_MS) checkForUpdate(manual = false)
                delay(REFRESH_TICK_MS)
            }
        }
        viewModelScope.launch {
            while (true) {
                delay(REFRESH_TICK_MS)
                val content = content.value ?: continue
                if (_screen.value == Screen.Player || _screen.value == Screen.Settings) {
                    lists.maybeRefresh(content)
                    guide.open(content)
                }
            }
        }
        viewModelScope.launch {
            reminderList.load()
        }
        viewModelScope.launch {
            val session = c.session.load()
            when {
                session != null -> {
                    c.token = session.token
                    userId = session.userId
                    _email.value = session.email
                    startLoading(resume = true)
                }
                c.session.isLocal() -> {
                    _local.value = true
                    startLoading(resume = true)
                }
                else -> _screen.value = Screen.Welcome
            }
        }
    }

    // ---- Ativação e carregamento -------------------------------------------------------------

    fun onActivated(token: String, user: BackendUser?, device: BackendDevice?) {
        val id = user?.id ?: return
        val deviceId = device?.id ?: return
        viewModelScope.launch {
            if (_local.value) leaveLocal()
            c.session.save(SessionStore.Session(token, id, user.email, deviceId))
            _deviceName.value = device.name
            c.token = token
            userId = id
            _email.value = user.email
            startLoading(resume = true)
        }
    }

    fun retry() = retryAction()

    /** Boas-vindas → "Conta GOAT": mostra o código para ativar esta TV. */
    fun chooseAccount() {
        _screen.value = Screen.Activation
    }

    /** Sem conta → "Ligar conta": ativa a TV; as definições desta TV passam para a conta. */
    fun connectAccount() {
        flushLastChannel()
        _screen.value = Screen.Activation
    }

    /** Voltar na ativação: regressa às listas desta TV (se as havia) ou às boas-vindas. */
    fun leaveActivation() {
        when {
            !_local.value -> _screen.value = Screen.Welcome
            content.value != null && playback.playing.value != null -> _screen.value = Screen.Player
            else -> startLoading(resume = true)
        }
    }

    /**
     * Boas-vindas → "Listas nesta TV": se já há listas guardadas nesta TV (usou-se sem conta antes), abre-as;
     * senão abre o formulário da primeira lista.
     */
    fun chooseLocal() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val stored = c.local.load()
            if (stored.playlists.orEmpty().isNotEmpty()) {
                enterLocal()
                startLocal(stored, resume = true)
            } else {
                settingsStartAtNewPlaylist = true
                _screen.value = Screen.Settings
            }
        }
    }

    /** Passa a usar listas desta TV (sem conta). */
    private suspend fun enterLocal() {
        _local.value = true
        c.session.setLocal(true)
    }

    /**
     * A TV sem conta liga-se a uma conta: guarda o perfil desta TV para a conta e esquece o estado das listas
     * locais (ficam no LocalStore, para voltar a elas se se terminar a sessão).
     */
    private suspend fun leaveLocal() {
        cancelBackgroundJobs()
        pendingLocalProfile = profile.snapshot() ?: c.local.load()
        c.session.setLocal(false)
        resetState(Reset.PROFILE)
    }

    private fun startLoading(resume: Boolean) {
        retryAction = { startLoading(resume) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (_local.value) {
                // Em memória se já foi lida (acabou de se gravar uma lista), senão do disco.
                startLocal(profile.lastConfig ?: c.local.load(), resume)
                return@launch
            }
            // Arranque rápido: com a config e a lista em cache, abre logo e atualiza por trás.
            if (resume && startFromCache()) return@launch

            _screen.value = Screen.Loading(I18n.s.loadingSession)
            try {
                if (!renewToken()) return@launch

                _screen.value = Screen.Loading(I18n.s.loadingPlaylists)
                val config = fetchConfig(null) ?: return@launch
                c.cache.saveConfig(config)
                applyAccountConfig(config, keepSettingsIfMissing = false)

                val playlists = playlists.value
                if (playlists.isEmpty()) {
                    _screen.value = Screen.Loading("", I18n.s.errNoPlaylists())
                    return@launch
                }
                loadPlaylist(lastPlaylist(), resume)
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                if (e.code() != 401) {
                    _screen.value = Screen.Loading("", I18n.s.errBackend(e.code()))
                }
                // 401: o interceptor já avisou e voltamos à ativação.
            } catch (e: Exception) {
                _screen.value = Screen.Loading("", I18n.s.errBackendOffline())
            }
        }
    }

    /** Sem conta: abre a última lista desta TV; sem nenhuma, volta às boas-vindas. */
    private suspend fun startLocal(config: ConfigResponse, resume: Boolean) {
        applyConfig(config)
        if (playlists.value.isEmpty()) {
            _screen.value = Screen.Welcome
            return
        }
        loadPlaylist(lastPlaylist(), resume)
    }

    /**
     * Acabou de se ligar a conta numa TV que estava sem conta. As definições desta TV passam para a conta
     * se a conta ainda não tiver nenhumas; os favoritos passam para as listas da conta que são as mesmas
     * (mesmo servidor e utilizador, ou mesmo URL) e ainda não têm favoritos. As listas em si não passam sozinhas
     * (o login da TV pode criá-las na conta, mas só quando a pessoa as adiciona).
     */
    private fun adoptLocalProfile(local: ConfigResponse) {
        if (profile.adoptLocalProfile(local)) showToast(I18n.s.localProfileMoved)
    }

    /** Abre com a config e a lista guardadas; a sessão e a config renovam-se por trás. */
    private suspend fun startFromCache(): Boolean {
        val config = c.cache.loadConfig() ?: return false
        applyConfig(config)
        if (playlists.value.isEmpty()) return false
        val playlist = lastPlaylist()
        // Lê-se uma vez só: numa lista grande são segundos, e era aqui que se esperava pelo canal.
        val cached = lists.cachedAlone(playlist) ?: return false
        openCached(playlist, cached, resume = true)
        viewModelScope.launch {
            if (renewToken()) syncConfig()
        }
        return true
    }

    /**
     * Renova o token (dura 90 dias; cada refresh renova-o). Sempre ao arrancar.
     * Devolve false só se a sessão foi terminada (401); sem rede segue com o token que há.
     */
    private suspend fun renewToken(): Boolean {
        val generation = sessionGeneration
        try {
            val token = c.backend.authRefresh().token
            if (generation != sessionGeneration) return false
            token?.let {
                c.token = it
                c.session.updateToken(it)
            }
        } catch (e: HttpException) {
            if (generation != sessionGeneration) return false
            when (e.code()) {
                401 -> return false // o interceptor já mandou para a ativação
                // O dispositivo já não existe na conta (desligado no site, ou "Terminar todas as sessões").
                404 -> {
                    if (_screen.value != Screen.Activation && !c.testMode) {
                        resetToActivation()
                        showToast(I18n.s.sessionEnded, NoticeMark.WARNING)
                    }
                    return false
                }
            }
        } catch (e: IOException) {
            // Sem rede agora; o pedido seguinte decide.
        }
        return generation == sessionGeneration
    }

    /** A config da conta; null quando [etag] ainda é o atual (304). Erros HTTP saem como HttpException. */
    private suspend fun fetchConfig(etag: String?): ConfigResponse? {
        val generation = sessionGeneration
        val res = c.backend.config(etag)
        if (generation != sessionGeneration) return null
        if (res.code() == 304) {
            Log.i(TAG, "Config: sem alterações (304)")
            return null
        }
        val config = res.body() ?: throw HttpException(res)
        profile.configEtag = res.headers()["ETag"]
        return config
    }

    /**
     * Passa a usar [config]: a conta (utilizador, nome desta TV) e o perfil. O mesmo ao arrancar e ao reler a conta
     * ([keepSettingsIfMissing], ver ProfileStore.applyConfig); com o bloqueio mudado, o ecrã inicial atualiza-se.
     */
    private fun applyConfig(config: ConfigResponse, keepSettingsIfMissing: Boolean = false) {
        config.user?.id?.let { userId = it }
        config.user?.email?.let { _email.value = it }
        config.device?.name?.let { _deviceName.value = it }
        if (profile.applyConfig(config, keepSettingsIfMissing)) publishHome(locksChanged = true)
    }

    /**
     * Uma config que acabou de chegar da conta. Se a TV acabou de passar de sem conta para conta, o perfil desta TV
     * junta-se agora, venha a config do arranque ou de reler a conta (o arranque pela cache só relê).
     */
    private fun applyAccountConfig(config: ConfigResponse, keepSettingsIfMissing: Boolean) {
        applyConfig(config, keepSettingsIfMissing)
        pendingLocalProfile?.let { localProfile ->
            pendingLocalProfile = null
            adoptLocalProfile(localProfile)
        }
    }

    /** O canal mudou aqui depois do que a conta diz (a gravação não chegou, ou a config é antiga): vale o daqui. */
    private suspend fun adoptNewerLastChannel() {
        val at = c.session.lastAt()
        val saved = profile.lastChannelAt
        val playlistId = c.session.lastPlaylist()
        val channelKey = c.session.lastChannel()
        if (at <= saved || playlistId == null || channelKey == null) return
        profile.setLastChannel(playlistId, channelKey, at)
    }

    /** A lista a abrir da próxima vez, neste aparelho (e na conta, para um aparelho novo). */
    private fun rememberPlaylist(id: String) {
        c.session.choosePlaylist(id, viewModelScope)
        profile.setLastPlaylist(id)
    }

    private suspend fun lastPlaylist(): Playlist {
        // Um link do ecrã inicial manda na lista a abrir (se ainda existir).
        pendingLink?.first?.let { id -> playlists.value.firstOrNull { it.id == id }?.let { return it } }
        adoptNewerLastChannel()
        // Modo TV Pro: abre sempre a lista única (as listas da pessoa ficam por trás dela).
        prefs.value.proLineup?.let { return ProContent.playlist(it) }
        // A deste aparelho: ver uma coisa no telemóvel não muda onde a TV abre (nem o contrário).
        val lastId = c.session.lastPlaylist() ?: profile.lastPlaylistId
        return playlists.value.firstOrNull { it.id == lastId } ?: playlists.value.first()
    }

    /**
     * Mostra [playlist]. Se estiver em cache abre logo e atualiza os canais por trás;
     * senão mostra "A carregar" enquanto a descarrega.
     */
    private suspend fun loadPlaylist(playlist: Playlist, resume: Boolean) {
        retryAction = { loadJob = viewModelScope.launch { loadPlaylist(playlist, resume) } }
        lists.cached(playlist)?.let { return openCached(playlist, it, resume) }
        _screen.value = Screen.Loading(I18n.s.loadingPlaylist(playlist.name))
        var open = false
        val loaded = try {
            if (c.opensEarly) downloadEarly(playlist, resume) { open = true } else lists.download(playlist)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // O que já se abriu fica: só falta o resto da lista.
            if (open) showToast(I18n.s.playlistLoadFailed(playlist.name, e.message ?: e.javaClass.simpleName))
            else _screen.value = Screen.Loading("", explainPlaylistError(I18n.s, playlist.name, e))
            return
        }
        if (open) lists.completed(loaded) else showContent(loaded, resume)
    }

    /** Descarrega [playlist] e, se ela demorar, abre-a já com os primeiros canais ([opened]); até lá diz quantos chegaram. */
    private suspend fun downloadEarly(playlist: Playlist, resume: Boolean, opened: () -> Unit): PlaylistContent = coroutineScope {
        val first = CompletableDeferred<PlaylistContent?>()
        val early = EarlyList(
            wanted = if (resume) lastChannelOf(playlist) else null,
            progress = { n -> if (!first.isCompleted) _screen.value = Screen.Loading("${I18n.s.loadingPlaylist(playlist.name)}\n${I18n.s.groupChannels(n)}") },
        ) { first.complete(it) }
        val all = async {
            try {
                lists.download(playlist, early)
            } finally {
                first.complete(null)
            }
        }
        first.await()?.let {
            opened()
            showContent(it, resume, whole = false)
        }
        all.await()
    }

    /** O canal onde se ficou em [playlist], se foi a última que se viu. */
    private suspend fun lastChannelOf(playlist: Playlist): String? =
        if (c.session.lastPlaylist() == playlist.id) c.session.lastChannel() else profile.lastChannelKey.takeIf { profile.lastPlaylistId == playlist.id }

    /** Abre já [playlist] com os canais guardados, e renova-os por trás depois de o canal arrancar. */
    private suspend fun openCached(playlist: Playlist, cached: PlaylistContent, resume: Boolean) {
        retryAction = { loadJob = viewModelScope.launch { loadPlaylist(playlist, resume) } }
        showContent(cached, resume)
        lists.maybeRefresh(cached, settle = true)
    }

    /** Guia XMLTV extra de [playlistId] ([url] vazio ou null tira-o); na lista em uso, descarrega-se já. */
    fun setExtraEpg(playlistId: String, url: String?) {
        val clean = url?.trim()?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
        val current = prefs.value.extraEpg
        setPref(Prefs.Key.EXTRA_EPG, if (clean == null) current - playlistId else current + (playlistId to clean))
        content.value?.takeIf { it.playlist.id == playlistId }?.let { guide.openExtra(it, force = true) }
    }

    /** "Juntar versões do mesmo canal" na lista [playlistId] (ver ContentView). */
    fun setMergeVariants(playlistId: String, on: Boolean) {
        val current = prefs.value.mergeVariants.associateWith { true }
        setPref(Prefs.Key.MERGE_VARIANTS, if (on) current + (playlistId to true) else current - playlistId)
    }

    /** O nome de [channel] escolhido à mão na lista aberta, ou null (o da lista, com as regras dela). */
    fun channelNameChoice(channel: Channel): String? {
        val playlistId = content.value?.playlist?.id ?: return null
        return prefs.value.channelNames["$playlistId:${channel.key}"]
    }

    /** Muda o nome de [channel] na lista aberta; vazio (ou null) volta ao da lista. */
    fun setChannelName(channel: Channel, name: String?) {
        val playlistId = content.value?.playlist?.id ?: return
        val key = "$playlistId:${channel.key}"
        val clean = name?.trim()?.takeIf { it.isNotEmpty() }
        val current = prefs.value.channelNames
        setPref(Prefs.Key.CHANNEL_NAMES, if (clean == null) current - key else current + (key to clean))
    }

    /** A app voltou ao primeiro plano: conta como "abrir a app" para as atualizações. */
    fun onAppStart() {
        if (!startedOnce) {
            startedOnce = true
            return
        }
        refreshes.clearChecked()
        guide.forgetMappings() // as associações podem ter mudado noutra TV
        val content = content.value ?: return
        if (loadJob?.isActive == true) return
        lists.maybeRefresh(content)
        guide.open(content)
    }

    /** As listas cuja assinatura a acabar já se avisou nesta sessão da app (uma vez chega). */
    private val subscriptionWarned = HashSet<String>()

    /** Na última semana da assinatura (ver SubscriptionRules), avisa uma vez ao abrir a lista. */
    private fun warnSubscription(content: PlaylistContent) {
        val ends = content.account?.expiresAtMs ?: return
        if (!SubscriptionRules.endsSoon(ends, System.currentTimeMillis())) return
        if (!subscriptionWarned.add(content.playlist.id)) return
        showToast(I18n.s.subscriptionEnds(content.playlist.name, I18n.s.date(ends)), NoticeMark.WARNING)
    }

    private suspend fun showContent(raw: PlaylistContent, resume: Boolean, whole: Boolean = true) {
        // A lista como se mostra (nomes limpos, variantes juntas): é esta que se abre daqui para a frente.
        val loaded = lists.view(raw)
        val playlist = loaded.playlist
        // A lista principal passou a ser a da conta de canais extra: ficam só os que cabem no plano dela.
        loaded.account?.maxConnections?.takeIf { it > 0 }?.let { limit ->
            var users = 1
            val before = playback.extras.value.size
            playback.closeExtras { sv -> sv.content.playlist.sharesConnectionsWith(playlist) && ++users > limit }
            if (playback.extras.value.size < before) showToast(I18n.s.secondClosedSameAccount, NoticeMark.WARNING)
        }
        guide.clearShort()
        // (O guia escolhe-se pelos canais: espera pela lista toda.)
        if (whole) guide.open(loaded)
        lists.show(raw, loaded, whole)
        playback.clearForNewContent()
        warnSubscription(loaded)
        if (loaded.channels.isEmpty()) {
            _screen.value = Screen.Loading("", I18n.s.errPlaylistEmpty(playlist.name))
            return
        }

        // Aberta de fora (um link do ecrã inicial, a voz): vai para esse canal. Se ele pede o PIN, o teclado precisa do leitor: abre-se por baixo o canal do
        // costume, e o teclado fica por cima, à espera.
        val before = _channelPin.value
        if (openAsked(playlist, loaded) && _channelPin.value === before) return
        val asked = _channelPin.value.takeIf { it !== before }
        openUsual(playlist, loaded, resume)
        if (asked != null) _channelPin.value = asked
    }

    /** O canal que se pediu de fora com a app a arrancar; false se não se pediu nenhum (ou não o há). */
    private fun openAsked(playlist: Playlist, loaded: PlaylistContent): Boolean {
        pendingLink?.takeIf { it.first == playlist.id }?.let { (_, key) ->
            pendingLink = null
            // (O de um grupo bloqueado também pede o PIN, em vez de não acontecer nada.)
            loaded.byKey[key]?.let { channel ->
                play(channel, channel.categoryId)
                consumeReminderOpened(key)
                _openedFromOutside.value = true
                return true
            }
        }
        val name = pendingVoice ?: return false
        pendingVoice = null
        return playByVoice(name)
    }

    /** Ninguém disse que canal: o que uma gravação já está a usar, o último que se viu, ou o primeiro. */
    private suspend fun openUsual(playlist: Playlist, loaded: PlaylistContent, resume: Boolean) {
        // Uma gravação deste canal a decorrer (a app foi aberta a meio): abre nele, que é a ligação que já está aberta. (Sem PIN por dizer.)
        activeRecordings.value.firstOrNull { it.playlistId == playlist.id }?.channelKey?.let { loaded.byKey[it] }?.takeUnless { catalog().isBlocked(it) }?.let { channel ->
            playback.playIn(channel, channel.categoryId)
            _screen.value = Screen.Player
            return
        }

        if (resume) {
            val channel = lastChannelOf(playlist)?.let { loaded.byKey[it] }?.takeIf { !catalog().isBlocked(it) }
            if (channel != null) {
                playback.openPanelOnStart(prefs.value.startup == Prefs.Startup.LIST)
                play(channel, channel.categoryId)
                return
            }
        }
        // Nada para retomar: começa pelo primeiro canal e mostra a lista para escolher.
        val first = catalog().let { cat -> cat.firstOfAll()?.takeIf { !cat.isBlocked(it) } ?: loaded.channels.firstOrNull { !cat.isBlocked(it) } }
        if (first == null) {
            // Tudo bloqueado: nunca abre um canal assim. As Definições (com o PIN) ou outra lista resolvem.
            _screen.value = Screen.Loading("", I18n.s.errAllLocked(playlist.name))
            return
        }
        playback.openPanelOnStart(true)
        play(first, SpecialCategory.ALL)
    }

    // ---- Listas ----------------------------------------------------------------------------
    // Com conta, as listas são da conta (iguais em todas as TVs): gerem-se no site (recomendado) ou aqui.
    // Sem conta, gerem-se aqui e ficam nesta TV.

    /**
     * Cria ([id] null) ou altera uma lista: na conta, ou nesta TV sem conta. Devolve a mensagem a mostrar
     * (campo em falta, ou erro ao gravar na conta), ou null se gravou.
     */
    suspend fun savePlaylist(id: String?, form: PlaylistForm): String? {
        form.problem()?.let { return it }
        val account = repository() as? AccountProfile
        if (account == null) {
            saveLocalPlaylist(id, form)
            return null
        }
        account.refusal?.let { return it }
        // Só a UI escondia o Stalker com conta: aqui também não passa (ver PlaylistKind.supportsAccount).
        if (!form.type.kind.supportsAccount) return I18n.s.playlistRejected
        val saved = try {
            val body = form.toPlaylist(id.orEmpty()).accountBody()
            if (id == null) account.createPlaylist(body) else account.updatePlaylist(id, body)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return playlistError(e)
        }
        val playlist = saved.toPlaylist() ?: return I18n.s.playlistRejected
        // Lê as listas da conta (uma editada em uso recarrega com os dados novos; ver syncConfig).
        syncConfig()
        when {
            content.value == null -> {
                rememberPlaylist(playlist.id)
                startLoading(resume = false)
            }
            // A lista nova passa a ser a que se vê.
            id == null -> switchPlaylist(playlist)
        }
        return null
    }

    /** Apaga uma lista: da conta (em todas as TVs) ou desta TV. Devolve o erro a mostrar, ou null. */
    suspend fun deletePlaylist(playlist: Playlist): String? {
        val account = repository() as? AccountProfile
        if (account == null) {
            deleteLocalPlaylist(playlist)
            return null
        }
        account.refusal?.let { return it }
        try {
            account.deletePlaylist(playlist.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            if (e.code() != 404) return playlistError(e) // 404: já não existia
        } catch (e: Exception) {
            return playlistError(e)
        }
        c.cache.removePlaylist(playlist.id)
        lists.forget(playlist.id)
        syncConfig()
        // Era a última: mostra o aviso de conta sem listas (com o botão para adicionar).
        if (playlists.value.isEmpty()) {
            resetState(Reset.PLAYLISTS)
            startLoading(resume = false)
        }
        return null
    }

    /** A mensagem para um erro ao gravar uma lista na conta, pelo `code`/`params` do servidor (que vem em inglês). */
    private fun playlistError(e: Exception): String {
        if (e !is HttpException) return I18n.s.saveOffline
        val s = I18n.s
        val body = runCatching { e.response()?.errorBody()?.string()?.let { JsonParser.parseString(it).asJsonObject } }.getOrNull()
        val code = body?.string("code")
        val params = body?.get("params") as? JsonObject
        return when {
            code == "playlist_invalid" -> when (params?.string("reason")) {
                "username_required" -> s.missingUsername
                "password_required" -> s.missingPassword
                "m3u_required" -> s.missingUrl
                "server_invalid" -> s.playlistServerInvalid
                "m3u_invalid" -> s.playlistUrlInvalid
                "epg_invalid" -> s.playlistEpgInvalid
                "name_too_long" -> s.playlistNameTooLong
                "type_change" -> s.playlistTypeChange
                else -> s.playlistRejected
            }
            code == "address_blocked" -> s.playlistAddressBlocked
            code == "playlist_limit" -> s.playlistLimit(params?.get("max")?.takeIf { it.isJsonPrimitive }?.asInt ?: 20)
            e.code() == 404 -> s.playlistGone
            e.code() == 403 -> s.playlistForbidden
            e.code() == 429 -> s.tooManyRequests
            else -> s.saveFailed(e.code())
        }
    }

    /** Conta sem listas: abre já o formulário da primeira (o botão do aviso "Ainda não tens listas"). */
    fun openAddPlaylist() {
        settingsStartAtNewPlaylist = true
        _screen.value = Screen.Settings
    }

    /**
     * Sem conta: cria ([id] null) ou altera uma lista desta TV. A primeira lista põe a TV em modo sem conta e abre-a.
     */
    private fun saveLocalPlaylist(id: String?, form: PlaylistForm) {
        val playlist = form.toPlaylist(id ?: newLocalId())
        val first = !_local.value || content.value == null
        if (first) _screen.value = Screen.Loading(I18n.s.loadingPlaylist(playlist.name))
        viewModelScope.launch {
            if (!_local.value || profile.lastConfig == null) {
                // Definições e favoritos de quando já se usou a TV sem conta continuam lá.
                applyConfig(c.local.load())
                enterLocal()
            }
            profile.upsertPlaylist(playlist)
            when {
                first -> {
                    rememberPlaylist(playlist.id)
                    startLoading(resume = false)
                }
                // A lista nova passa a ser a que se vê; a editada em uso recarrega com os dados novos.
                id == null -> switchPlaylist(playlist)
                id == content.value?.playlist?.id -> switchPlaylist(playlist, force = true)
            }
        }
    }

    /**
     * Sem conta: apaga uma lista desta TV (e os favoritos, os recentes, as definições e os guias dela). Sem listas,
     * volta às boas-vindas.
     */
    private fun deleteLocalPlaylist(playlist: Playlist) {
        val remaining = profile.removeLocalPlaylist(playlist.id)
        lists.forget(playlist.id)
        viewModelScope.launch { c.cache.removePlaylist(playlist.id) }
        when {
            remaining.isEmpty() -> {
                resetState(Reset.PLAYLISTS)
                _screen.value = Screen.Welcome
            }
            playlist.id == content.value?.playlist?.id -> switchPlaylist(remaining.first())
            else -> {
                playback.closeExtras { it.content.playlist.id == playlist.id }
                // A lista única tinha canais dela.
                if (proMode) reloadPlaylist()
            }
        }
    }

    /** Esquece o guia em cache; os programas são pedidos de novo. */
    fun refreshEpg() = guide.refresh()

    /** Volta a descarregar a lista atual (ex.: o fornecedor mudou canais). */
    fun reloadPlaylist() {
        val playlist = content.value?.playlist ?: return
        lists.refreshInBackground(playlist, notify = true)
    }

    /** true uma única vez depois de carregar sem canal para retomar. */
    fun consumeOpenPanelOnStart(): Boolean = playback.consumeOpenPanelOnStart()

    /**
     * Volta a ler a config da conta (listas, favoritos, definições) sem recarregar a lista atual.
     * Chamado ao voltar à app e ao abrir as Definições, para apanhar listas novas do site.
     */
    fun refreshConfig() {
        if (_local.value || content.value == null || loadJob?.isActive == true) return
        viewModelScope.launch { syncConfig() }
    }

    /** A espera longa por mudanças na conta (ver [startLiveConfig]). */
    private var liveJob: Job? = null

    /**
     * Com a app à frente: espera por mudanças na conta (`/api/goattv/wait`) e relê a config logo que o site ou outra TV
     * muda alguma coisa, sem esperar que a pessoa volte à app. [stopLiveConfig] para (a app saiu da frente).
     */
    fun startLiveConfig() {
        if (liveJob?.isActive == true) return
        liveJob = viewModelScope.launch { liveConfigLoop() }
    }

    fun stopLiveConfig() {
        liveJob?.cancel()
        liveJob = null
    }

    private suspend fun liveConfigLoop() {
        var failures = 0
        while (true) {
            val etag = profile.configEtag
            // Sem conta (só nesta TV), sem sessão, ou a config ainda não foi lida: volta a ver daqui a pouco.
            if (_local.value || c.token == null || c.testMode || etag == null) {
                delay(LIVE_IDLE_MS)
                continue
            }
            val token = c.token
            val status = try {
                c.backendWait.configWait(etag).code()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                -1 // sem rede, ou o servidor não respondeu a tempo
            }
            if (status != 204) Log.i(TAG, "Config: wait $status")
            when (LiveWait.next(status)) {
                LiveWait.CHANGED -> {
                    failures = 0
                    onAccountChanged()
                    // A config não se leu agora (ex.: a carregar uma lista): o servidor responderia logo outra vez.
                    if (profile.configEtag == etag) delay(LiveWait.retryDelayMs(1, Random.nextDouble()))
                }
                LiveWait.AGAIN -> failures = 0
                LiveWait.STOP -> {
                    // 404: servidor antigo, fica como antes (relê ao voltar à app). 401/403: até haver outra sessão.
                    if (status == 404) return
                    while (c.token == token) delay(LIVE_IDLE_MS)
                }
                else -> delay(LiveWait.retryDelayMs(++failures, Random.nextDouble()))
            }
        }
    }

    /** A conta mudou (ver [liveConfigLoop]). */
    private suspend fun onAccountChanged() {
        Log.i(TAG, "Config: a conta mudou")
        when {
            loadJob?.isActive == true -> Unit // a carregar: a config lê-se no fim
            // O aviso de conta sem listas (ou um erro ao carregar): talvez já haja listas.
            content.value == null && _screen.value is Screen.Loading -> startLoading(resume = false)
            else -> syncConfig()
        }
    }

    /** Lê a config da conta e reage a listas apagadas ou alteradas no site. */
    private suspend fun syncConfig() {
        val generation = sessionGeneration
        val config = try {
            fetchConfig(profile.configEtag) ?: return // 304: nada mudou na conta
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return // sem rede: fica o que já havia
        }
        if (generation != sessionGeneration) return
        c.cache.saveConfig(config)
        if (generation != sessionGeneration) return
        val before = profile.playlists.value
        applyAccountConfig(config, keepSettingsIfMissing = true)
        val playlists = profile.playlists.value
        // Listas que saíram da conta (apagadas no site, ou já não são desta TV): a cópia delas sai também.
        val gone = before.map { it.id }.toSet() - playlists.map { it.id }.toSet()
        for (id in gone) {
            c.cache.removePlaylist(id)
            lists.forget(id)
        }
        // A conta ficou sem listas para esta TV: fecha a que está aberta e mostra o aviso de conta sem listas (com o
        // botão para adicionar), em vez de continuar com a cópia guardada.
        if (playlists.isEmpty()) {
            if (content.value != null) {
                resetState(Reset.PLAYLISTS)
                startLoading(resume = false)
            }
            return
        }
        val current = content.value?.playlist ?: return
        // Modo TV Pro: ligado ou desligado noutra TV, ou mudaram as listas por trás da lista única.
        val pro = prefs.value.proLineup
        if (pro != null || ProLineup.isPro(current.id)) {
            when {
                pro == null -> playlists.firstOrNull()?.let { switchPlaylist(it) }
                current.id != ProLineup.playlistId(pro) -> switchPlaylist(ProContent.playlist(pro))
                before != playlists -> lists.refreshInBackground(current)
            }
            return
        }
        val updated = playlists.firstOrNull { it.id == current.id }
        when {
            // A lista atual foi apagada no site: abre outra.
            updated == null && playlists.isNotEmpty() ->
                switchPlaylist(playlists.first())
            // Mudaram o servidor/credenciais/URL: recarrega.
            updated != null && updated != current ->
                switchPlaylist(updated, force = true)
        }
    }

    /**
     * Abre [playlist]. Com o Modo TV Pro ligado, só [leavePro] (a pessoa escolheu "Usar esta lista") o desliga; as
     * outras vezes (uma lista criada ou alterada) a lista única refaz-se com as listas novas.
     */
    fun switchPlaylist(playlist: Playlist, force: Boolean = false, leavePro: Boolean = false) {
        if (prefs.value.proLineup != null && !ProLineup.isPro(playlist.id)) {
            if (!leavePro) return reloadPlaylist()
            setPref(Prefs.Key.PRO_LINEUP, null)
        }
        if (!force && playlist.id == content.value?.playlist?.id) {
            if (_screen.value == Screen.Settings) closeSettings()
            return
        }
        // Outra lista abre outro canal: com uma gravação a decorrer, pergunta primeiro.
        if (!force && activeRecordings.value.isNotEmpty() && _switchPrompt.value == null) {
            return guarded(null) { switchPlaylist(playlist, force = true) }
        }
        rememberPlaylist(playlist.id)
        loadJob?.cancel()
        loadJob = viewModelScope.launch { loadPlaylist(playlist, resume = false) }
    }

    /** Modo TV Pro: liga com a tabela [lineup] ("pt": abre a lista única) ou desliga (null: volta à última lista da pessoa). */
    /** Os países sem tabela que se podem escolher no Modo TV Pro (ver [scanProCountries]). */
    private val _proCountries = MutableStateFlow<List<String>>(emptyList())
    val proCountries: StateFlow<List<String>> = _proCountries.asStateFlow()

    /** Vê, pelas listas em cache, que países sem tabela há (as Definições chamam-no ao abrir as listas). */
    fun scanProCountries() {
        viewModelScope.launch { _proCountries.value = lists.proCountries() }
    }

    /**
     * As escolhas do Modo TV Pro: o país do aparelho, as tabelas, e depois os países sem tabela das listas da pessoa,
     * pelo nome (o que está escolhido fica sempre, mesmo que a lista dele já não esteja em cache).
     */
    fun proLineupChoices(countries: List<String>): List<String> {
        val tables = ProLineup.LINEUPS.map { it.id }
        val others = (countries + listOfNotNull(prefs.value.proLineup)).distinct().filter { it !in tables }
        val all = tables + others.sortedBy { ProContent.lineupName(it).lowercase() }
        // O país das definições do aparelho vem primeiro (se houver canais dele).
        val home = java.util.Locale.getDefault().country.lowercase()
        return all.filter { it == home } + all.filter { it != home }
    }

    fun setProLineup(lineup: String?) {
        if (prefs.value.proLineup == lineup) return
        setPref(Prefs.Key.PRO_LINEUP, lineup)
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val target = lineup?.let { ProContent.playlist(it) }
                ?: playlists.value.firstOrNull { it.id == (c.session.lastPlaylist() ?: profile.lastPlaylistId) } ?: playlists.value.firstOrNull() ?: return@launch
            loadPlaylist(target, resume = true)
        }
    }

    /** A fonte do Modo TV Pro que falhou, à espera de saber se outra deu no lugar dela (ver [backupStreams]). */
    private var proPendingDemote: Triple<ProSet, PlaylistContent, Channel>? = null

    /**
     * Um failover começou a dar: no Modo TV Pro, a fonte que falhou passa para o fim (ver ProHealth). Devolve-a como
     * aparece no aviso ("SIC ᴴᴰ (PrincipalTV)"), ou null se não havia nenhuma à espera.
     */
    fun proBackupPlaying(): String? {
        val (pro, member, channel) = proPendingDemote ?: return null
        proPendingDemote = null
        pro.demote(member, channel)
        return "${channel.name} (${member.playlist.name})"
    }

    /** Uma fonte de um canal do Modo TV Pro (ver [proSources]): [down] se a lista dela esteve em baixo há pouco. */
    class ProSource(val index: Int, val playlistName: String, val channelName: String, val quality: Int, val down: Boolean, val history: SourceStats? = null)

    /** As fontes de [channel] no Modo TV Pro, da melhor para a pior; vazia fora dele. */
    fun proSources(channel: Channel): List<ProSource> {
        val pro = content.value?.pro ?: return emptyList()
        return pro.resolve(channel.key).mapIndexed { i, (m, c) ->
            ProSource(i, m.playlist.name, c.name, ChannelMatch.parse(c.name).quality, providerOutage.isDown(m.playlist.id) || pro.isDown(m, c), pro.stats(m, c))
        }
    }

    /** A fiabilidade de cada fonte (as quedas, as aberturas falhadas e o tempo a ver), só neste aparelho (ver SourceHistory). */
    internal val sourceHistory get() = c.sourceHistory

    /**
     * "Limpar failovers" (Definições): esquece as fontes que falharam, no histórico de cada fonte e no Modo TV Pro. Os
     * canais voltam a abrir primeiro pela lista principal (o que está a dar continua onde está).
     */
    fun clearFailovers() {
        c.sourceHistory.clear()
        c.proHealth.clear()
        showToast(I18n.s.failoversCleared, NoticeMark.DONE)
    }

    /**
     * A reprodução do canal principal (o player da TV ou do telemóvel), enquanto está no ecrã: "Informação do stream"
     * lê daqui as religações e a fonte que está a dar. null fora do player.
     */
    internal var mainPlayback: cc.slokker.itv.ui.player.engine.ChannelPlayback? = null

    /** O teletexto está aberto por cima do player da TV (abre-se em Canal atual → Teletexto). */
    internal val teletextOpen = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** O débito a rolar de "Informação do stream" (o painel lê-o de segundo a segundo enquanto está aberto). */
    internal val streamStats = cc.slokker.itv.ui.player.StreamStatsMeter()

    /** O que a fonte [key] (SourceHistory.key) somou esta semana; null sem nada. */
    internal fun sourceStats(key: String): SourceStats? = sourceHistory.history.stats(key, System.currentTimeMillis())

    /**
     * A fonte de [request] tem um historial claramente mau e falhou há pouco (SourceHistory.skipFirst), e a própria lista
     * tem outra versão do canal (Juntar variantes) para dar no lugar dela: o player abre essa primeiro (ver ChannelPlayback).
     * Fora do Modo TV Pro, que já ordena as fontes pelo mesmo historial.
     */
    internal fun sourceUnreliable(data: PlaylistContent, request: PlaybackRequest): Boolean =
        data.pro == null && request.source.isNotEmpty() && data.variants[request.shownKey].orEmpty().isNotEmpty() &&
            sourceHistory.history.skipFirst(request.source, System.currentTimeMillis())

    /**
     * Os failovers automáticos [list] (ChannelMatch.failovers) pela fiabilidade: entre os da mesma qualidade, o mais
     * fiável primeiro; os de historial claramente mau no fim (nunca de fora). Sem historial, a mesma ordem. [main] é
     * a lista principal (os failovers dela têm ChannelMatch.MAIN_PREFIX) e [backup] a reserva.
     */
    internal fun orderFailovers(list: List<String>, main: PlaylistContent?, backup: PlaylistContent?): List<String> = SourceReliability.order(
        list, sourceHistory.history, System.currentTimeMillis(),
        tier = { f -> ChannelMatch.mainKeyOf(f)?.let { main?.byKey?.get(it)?.name }?.let { ChannelMatch.parse(it).quality } ?: -1 },
        key = { f -> failoverSourceKey(f, main, backup) },
    )

    /** A chave no historial do failover [f] ([orderFailovers]); null se a lista dele não está à mão. */
    internal fun failoverSourceKey(f: String, main: PlaylistContent?, backup: PlaylistContent?): String? =
        ChannelMatch.mainKeyOf(f)?.let { k -> main?.let { SourceHistory.key(it.playlist.id, k) } } ?: backup?.takeIf { ChannelMatch.mainKeyOf(f) == null }?.let { SourceHistory.key(it.playlist.id, f) }

    /** A lista [playlistId] entra ([on]) ou não na lista única do Modo TV Pro; com ele ligado, a lista única refaz-se. */
    fun setProMember(playlistId: String, on: Boolean) {
        val skip = prefs.value.proSkip
        if ((playlistId !in skip) == on) return
        setPref(Prefs.Key.PRO_SKIP, (if (on) skip - playlistId else skip + playlistId).toList())
        if (proMode) reloadPlaylist()
    }

    /** O Modo TV Pro está ligado (a lista aberta é a única, feita com as da pessoa). */
    val proMode: Boolean get() = content.value?.pro != null

    // ---- Canais e grupos ---------------------------------------------------------------------------

    /** O que se vê da lista aberta neste momento (ver ChannelCatalog). */
    private fun catalog() = catalogFor(content.value)

    /** O mesmo para outra lista (a do segundo canal): as definições, favoritos e desbloqueios são os mesmos. */
    private fun catalogFor(content: PlaylistContent?) = ChannelCatalog(content, prefs.value, favorites.value, recents.value, parental.unlocked.value)

    private fun groupNames() = I18n.s.let { GroupNames(it.favoritesStar, it.recents, it.all, it.others) }

    fun channelsOf(categoryId: String): List<Channel> =
        if (categoryId == SpecialCategory.ALL) allChannels() else catalog().channelsOf(categoryId)

    /**
     * "Todos" da lista aberta, guardado enquanto a lista, as definições e os desbloqueios forem os mesmos: a lista de
     * canais e a contagem dos grupos pedem-no a cada vez que se abrem, e numa lista grande custava um frame. Prepara-se
     * também fora da thread da UI quando um destes muda (ver o init em baixo).
     */
    private class AllChannels(val content: PlaylistContent, val prefs: Prefs, val unlocked: Set<String>, val channels: List<Channel>)

    @Volatile
    private var allChannels: AllChannels? = null

    private fun allChannels(): List<Channel> {
        val content = content.value ?: return emptyList()
        return allChannelsFor(content, prefs.value, parental.unlocked.value)
    }

    private fun allChannelsFor(content: PlaylistContent, prefs: Prefs, unlocked: Set<String>): List<Channel> {
        allChannels?.takeIf { it.content === content && it.prefs === prefs && it.unlocked === unlocked }?.let { return it.channels }
        // "Todos" não depende dos favoritos nem dos recentes.
        val channels = ChannelCatalog(content, prefs, emptyMap(), emptyMap(), unlocked).channelsOf(SpecialCategory.ALL)
        allChannels = AllChannels(content, prefs, unlocked, channels)
        return channels
    }

    init {
        viewModelScope.launch(Dispatchers.Default) {
            combine(content, prefs, parental.unlocked) { c, p, u -> Triple(c, p, u) }.collectLatest { (c, p, u) ->
                if (c != null) allChannelsFor(c, p, u)
            }
        }
    }

    // ---- Canais: esconder e reordenar (por grupo) --------------------------------------------

    fun isChannelHidden(channel: Channel): Boolean = catalog().isChannelHidden(channel)

    private fun channelOrderKey(groupId: String): String? = catalog().channelOrderKey(groupId)

    fun hasChannelOrder(groupId: String): Boolean = catalog().hasChannelOrder(groupId)

    fun orderedChannels(groupId: String, includeHidden: Boolean): List<Channel> = catalog().orderedChannels(groupId, includeHidden)

    fun setChannelHidden(channel: Channel, hidden: Boolean) {
        val playlistId = content.value?.playlist?.id ?: return
        val key = "$playlistId:${channel.key}"
        val current = prefs.value.hiddenChannels
        setPref(Prefs.Key.HIDDEN_CHANNELS, (if (hidden) current + key else current - key).toList())
    }

    /** Move um canal [delta] posições dentro do grupo (−1 = para cima). */
    fun moveChannel(groupId: String, channelKey: String, delta: Int) {
        val orderKey = channelOrderKey(groupId) ?: return
        val keys = orderedChannels(groupId, includeHidden = true).map { it.key }.toMutableList()
        val from = keys.indexOf(channelKey)
        val to = (from + delta).coerceIn(0, keys.lastIndex)
        if (from < 0 || from == to) return
        keys.add(to, keys.removeAt(from))
        setPref(Prefs.Key.CHANNEL_ORDER, prefs.value.channelOrder + (orderKey to keys))
    }

    /** O grupo volta à ordem da lista. */
    fun resetChannelOrder(groupId: String) {
        val orderKey = channelOrderKey(groupId) ?: return
        if (orderKey !in prefs.value.channelOrder) return
        setPref(Prefs.Key.CHANNEL_ORDER, prefs.value.channelOrder - orderKey)
    }

    /** Os grupos voltam à ordem da lista. */
    fun resetGroupOrder() {
        val playlistId = content.value?.playlist?.id ?: return
        if (playlistId !in prefs.value.groupOrder) return
        setPref(Prefs.Key.GROUP_ORDER, prefs.value.groupOrder - playlistId)
    }

    // ---- Grupos: esconder e reordenar ------------------------------------------------------

    fun isGroupHidden(groupId: String): Boolean = catalog().isGroupHidden(groupId)

    fun orderedGroups(includeHidden: Boolean): List<Category> = catalog().orderedGroups(includeHidden)

    fun guideGroups(): List<Category> = catalog().guideGroups(groupNames())

    /** Os grupos à vista nos tablets (o menu e a lista ao lado do vídeo): os bloqueados também, no lugar deles; abrir um pede o PIN. */
    fun groupsWithLocked(): List<Category> = catalog().groups(groupNames(), includeLocked = true)

    /** Os países dos grupos da lista aberta, com quantos grupos cada um (guardados até a lista mudar). */
    fun groupCountryCounts(): List<Pair<String, Int>> {
        val c = content.value ?: return emptyList()
        countryCounts?.let { (from, counts) -> if (from === c) return counts }
        return GroupCountries.count(c.listed).also { countryCounts = c to it }
    }

    private var countryCounts: Pair<PlaylistContent, List<Pair<String, Int>>>? = null

    /** Os países escolhidos no filtro da lista aberta; vazio = sem filtro. */
    fun groupCountries(): Set<String> {
        val playlistId = content.value?.playlist?.id ?: return emptySet()
        return prefs.value.groupCountries[playlistId].orEmpty().toSet()
    }

    fun setGroupCountry(code: String, on: Boolean) {
        val current = groupCountries()
        saveGroupCountries(if (on) current + code else current - code)
    }

    /** Sem filtro: todos os países à vista. */
    fun clearGroupCountries() = saveGroupCountries(emptySet())

    private fun saveGroupCountries(codes: Set<String>) {
        val playlistId = content.value?.playlist?.id ?: return
        val map = prefs.value.groupCountries
        setPref(Prefs.Key.GROUP_COUNTRIES, if (codes.isEmpty()) map - playlistId else map + (playlistId to codes.sorted()))
    }

    fun setGroupHidden(groupId: String, hidden: Boolean) {
        val playlistId = content.value?.playlist?.id ?: return
        val key = "$playlistId:$groupId"
        val current = prefs.value.hiddenGroups
        setPref(Prefs.Key.HIDDEN_GROUPS, (if (hidden) current + key else current - key).toList())
    }

    /** Move um grupo [delta] posições (−1 = para cima). */
    fun moveGroup(groupId: String, delta: Int) {
        val playlistId = content.value?.playlist?.id ?: return
        val ids = orderedGroups(includeHidden = true).map { it.id }.toMutableList()
        val from = ids.indexOf(groupId)
        val to = (from + delta).coerceIn(0, ids.lastIndex)
        if (from < 0 || from == to) return
        ids.add(to, ids.removeAt(from))
        setPref(Prefs.Key.GROUP_ORDER, prefs.value.groupOrder + (playlistId to ids))
    }

    fun isGroupLockedSetting(groupId: String): Boolean = catalog().isGroupLockedSetting(groupId)

    fun isGroupLocked(groupId: String): Boolean = catalog().isGroupLocked(groupId)

    /** Confere o PIN; se estiver certo, desbloqueia [groupId] até a app fechar. */
    fun unlockGroup(groupId: String, pin: String): Boolean = parental.unlockGroup(content.value?.playlist?.id, groupId, pin)

    /** Quando o leitor deixou de estar à vista (elapsedRealtime); 0 = está, ou continua a dar por trás (a rádio, só o som). */
    private var hiddenAt = 0L

    /** O leitor estava aberto quando se saiu da app (e não fechado antes, no X de um telemóvel). */
    private var leftOpen = false

    /** Ver [ParentalControl.resets]. */
    val pinResets: StateFlow<Int> get() = parental.resets

    /**
     * A app voltou ao ecrã, antes de o leitor voltar a ligar. Ao fim de [RELOCK_MS] sem ela à vista (a TV em standby de um dia para o outro) o que se
     * desbloqueou volta a pedir o PIN: o Android não fecha a app, e "até ela fechar" podiam ser dias.
     */
    fun cameBack() {
        val away = if (hiddenAt == 0L) 0L else idleClock() - hiddenAt
        if (away >= RELOCK_MS) relock()
    }

    /** Tudo volta a pedir o PIN; se for o caso do canal que está a dar, fica outro no lugar dele, com o teclado por cima. */
    private fun relock() {
        if (parental.unlocked.value.isEmpty() && parental.settingsNeedPin() == prefs.value.settingsPin) return
        parental.reset()
        // Uma gravação de um canal com PIN não continua: fica o canal que estava por baixo dela.
        val file = playback.catchup.value?.recording
        if (file != null && recordingList.value.any { recordings.files.videoFile(it.id).toURI().toString() == file && recordingLocked(it) }) playback.exitCatchup()
        val playing = playback.playing.value ?: return
        if (!catalog().asksPin(playing)) return
        val open = catalog().let { cat -> cat.firstOfAll()?.takeIf { !cat.isBlocked(it) } ?: content.value?.channels?.firstOrNull { !cat.isBlocked(it) } } ?: return
        playback.playIn(open, SpecialCategory.ALL)
        // (Também no "Ver outra vez", com o leitor ainda à frente.)
        if (leftOpen || playerVisible) _channelPin.value = ChannelPin(playing, playing.categoryId)
    }

    /** Botão lateral "Bloquear outra vez": os grupos desbloqueados com o PIN (e as Definições) voltam a pedi-lo. */
    fun lockAgain() {
        parental.reset()
        showToast(I18n.s.sideLockedAgain, NoticeMark.DONE)
    }

    /**
     * Botão lateral "Abrir um grupo" de outra lista: (lista, grupo) a abrir quando ela chegar. Fica aqui porque o
     * player sai do ecrã enquanto uma lista sem cópia se descarrega.
     */
    var pendingSideGroup: Pair<String, String>? = null

    /** O nome do grupo [groupId] de [playlistId], se essa lista estiver aberta (botões laterais "Abrir um grupo"). */
    fun sideGroupName(playlistId: String, groupId: String): String? {
        val data = content.value?.takeIf { it.playlist.id == playlistId } ?: return null
        return data.categoryName(groupId)
    }

    /** Os botões laterais da coluna dos grupos, de cima para baixo (ver Prefs.SideButtons). */
    fun setSideButtons(actions: List<String>) {
        val clean = Prefs.SideButtons.clean(actions)
        setPref(Prefs.Key.SIDE_BUTTONS, clean.ifEmpty { null })
    }

    fun checkPin(pin: String): Boolean = parental.checkPin(pin)

    /** O que dizer quando o PIN não entrou: [wrong], ou quanto falta para se poder tentar outra vez. */
    fun pinRejected(wrong: String = I18n.s.wrongPin): String = parental.pinRejected(wrong)

    /** Terminar sessão pede o PIN, quando há um (é por aí que se saía para as listas desta TV sem ele). */
    fun logoutNeedsPin(): Boolean = parental.logoutNeedsPin()

    /** Define (ou remove, com null) o PIN parental. Sem PIN não há grupos bloqueados. */
    fun setPin(pin: String?) = parental.setPin(pin)

    fun toggleGroupLock(groupId: String) {
        val playlistId = content.value?.playlist?.id ?: return
        parental.toggleGroupLock(playlistId, groupId)
    }

    /** O canal está marcado para pedir o PIN (com ou sem PIN definido: é a definição). */
    fun isChannelLockedSetting(channel: Channel): Boolean {
        val playlistId = content.value?.playlist?.id ?: return false
        return prefs.value.isChannelMarkedLocked(playlistId, channel.key)
    }

    /** O canal pede o PIN para abrir agora (desbloqueado nesta sessão já não). */
    fun isChannelLocked(channel: Channel): Boolean = catalog().isChannelLocked(channel)

    /** Com "Juntar variantes", as outras cópias do canal (SD, HD…) vão com ele: separadas outra vez, abriam sem o PIN. */
    fun toggleChannelLock(channel: Channel) {
        val content = content.value ?: return
        parental.toggleChannelLock(content.playlist.id, channel.key, content.variants[channel.key].orEmpty())
    }

    /** Os canais desta lista que pedem o PIN, pela ordem da lista (Controlo parental → Canais bloqueados). */
    fun lockedChannels(): List<Channel> {
        val content = content.value ?: return emptyList()
        val prefs = prefs.value
        return content.channels.filter { prefs.isChannelMarkedLocked(content.playlist.id, it.key) }.distinctBy { it.key }
    }

    /**
     * Um canal com PIN à espera do PIN para abrir: o ecrã mostra o teclado do PIN e responde com [unlockChannel].
     * [playlistId]: a lista dele, se não for a aberta. [then]: o que fazer com o PIN certo, se não for abri-lo no
     * principal (um canal extra, um programa que já deu, gravar).
     */
    class ChannelPin(
        val channel: Channel, val groupId: String, val removeLock: Boolean = false, val playlistId: String? = null, val then: (() -> Unit)? = null,
    )

    private val _channelPin = MutableStateFlow<ChannelPin?>(null)
    val channelPin: StateFlow<ChannelPin?> = _channelPin.asStateFlow()

    /** O PIN para o canal pedido: certo, fica desbloqueado até a app fechar e abre. */
    fun unlockChannel(pin: String): Boolean {
        val request = _channelPin.value ?: return false
        if (request.removeLock) {
            if (!parental.checkPin(pin)) return false
            _channelPin.value = null
            if (isChannelLockedSetting(request.channel)) toggleChannelLock(request.channel)
            return true
        }
        if (!parental.unlockChannel(request.playlistId ?: content.value?.playlist?.id, request.channel.key, pin)) return false
        _channelPin.value = null
        if (request.then != null) request.then.invoke() else play(request.channel, request.groupId)
        return true
    }

    /**
     * [channel] (da lista aberta, e que não é o que está a dar) tem PIN: pergunta-o, e com o certo faz [then].
     * true = há que esperar por ele.
     */
    private fun asksPin(channel: Channel, then: () -> Unit): Boolean {
        if (playback.playing.value?.key == channel.key || !catalog().asksPin(channel)) return false
        _channelPin.value = ChannelPin(channel, channel.categoryId, then = then)
        return true
    }

    /** Tirar o PIN a um canal pede o PIN (o mesmo teclado de [channelPin]). */
    fun askToRemoveLock(channel: Channel) {
        _channelPin.value = ChannelPin(channel, channel.categoryId, removeLock = true)
    }

    fun cancelChannelPin() {
        _channelPin.value = null
    }

    /** Muda uma definição da conta: String, Boolean, Int, lista de Strings, ou null para repor o padrão. */
    fun setPref(key: String, value: Any?) = profile.setPref(key, value)

    fun setPrefs(values: Map<String, Any?>) = profile.setPrefs(values)

    fun isFavorite(channel: Channel): Boolean = catalog().isFavorite(channel)


    /** O canal está na lista [listId] da lista aberta. */
    fun isInFavoriteList(channel: Channel, listId: String): Boolean =
        favoriteLists().firstOrNull { it.id == listId }?.keys?.contains(channel.key) == true

    /**
     * A estrela (e o Menu, o manter OK…): adiciona/remove dos Favoritos de sempre e grava logo na conta. (Com várias listas de favoritos ligadas,
     * quem chama mostra primeiro em quais está: ver favoritePage.) [quiet]: vê-se onde se carregou, e não é preciso dizê-lo.
     */
    fun toggleFavorite(channel: Channel, quiet: Boolean = false) {
        val playlistId = content.value?.playlist?.id ?: return
        val added = profile.toggleFavorite(playlistId, channel.key)
        if (!quiet) notifyFavorite(if (added) I18n.s.favoriteAdded(channel.name) else I18n.s.favoriteRemoved(channel.name), channel, added)
    }

    /** Um favorito posto ou tirado, dos Favoritos de sempre ou da lista [list]. */
    private fun notifyFavorite(text: String, channel: Channel, added: Boolean, list: String? = null) = notify(
        AppNotice(
            text, if (added) NoticeMark.STAR else NoticeMark.UNSTAR, channel,
            title = if (added) I18n.s.favoriteAddedTitle else I18n.s.favoriteRemovedTitle,
            sub = listOfNotNull(channel.name, list).joinToString(" · "), key = "favorite",
        ),
    )

    /** Move um favorito [delta] posições (−1 = para cima). */
    fun moveFavorite(channel: Channel, delta: Int) {
        val playlistId = content.value?.playlist?.id ?: return
        profile.moveFavorite(playlistId, channel.key, delta)
    }

    // ---- Várias listas de favoritos (Definições → Canais, desligado por defeito) ----------------

    /** As listas de favoritos extra da lista aberta (vazio com a opção desligada). */
    fun favoriteLists(): List<FavoriteList> = catalog().favoriteLists()

    /** A estrela pergunta para onde vai o canal (Favoritos ou outra lista): só com a opção ligada. */
    val favoriteListsOn: Boolean get() = prefs.value.favoriteListsOn

    private fun saveFavoriteLists(playlistId: String, lists: List<FavoriteList>) {
        val all = prefs.value.favoriteLists + (playlistId to lists)
        profile.setPref(Prefs.Key.FAVORITE_LISTS, FavoriteLists.toSetting(all).ifEmpty { null })
    }

    /** Põe ou tira o canal da lista [listId] (com aviso, como os Favoritos). */
    fun toggleInFavoriteList(channel: Channel, listId: String, quiet: Boolean = false) {
        val playlistId = content.value?.playlist?.id ?: return
        val lists = prefs.value.favoriteLists[playlistId].orEmpty()
        val name = lists.firstOrNull { it.id == listId }?.name ?: return
        val (updated, added) = FavoriteLists.toggle(lists, listId, channel.key)
        saveFavoriteLists(playlistId, updated)
        if (!quiet) notifyFavorite(if (added) I18n.s.favoriteListAdded(channel.name, name) else I18n.s.favoriteListRemoved(channel.name, name), channel, added, name)
    }

    /** Uma lista nova ("Lista 2"…), já com [channel] se vier; null se já há [FavoriteLists.MAX_LISTS]. */
    fun addFavoriteList(channel: Channel? = null, quiet: Boolean = false): FavoriteList? {
        val playlistId = content.value?.playlist?.id ?: return null
        val lists = prefs.value.favoriteLists[playlistId].orEmpty()
        val id = FavoriteLists.makeId()
        var updated = FavoriteLists.add(lists, id, FavoriteLists.nextName(lists, I18n.s.favoriteListBase))
        if (updated.size == lists.size) return null
        if (channel != null) updated = FavoriteLists.toggle(updated, id, channel.key).first
        saveFavoriteLists(playlistId, updated)
        val made = updated.first { it.id == id }
        if (channel != null && !quiet) notifyFavorite(I18n.s.favoriteListAdded(channel.name, made.name), channel, added = true, made.name)
        return made
    }

    fun renameFavoriteList(listId: String, name: String) {
        val playlistId = content.value?.playlist?.id ?: return
        saveFavoriteLists(playlistId, FavoriteLists.rename(prefs.value.favoriteLists[playlistId].orEmpty(), listId, name))
    }

    fun removeFavoriteList(listId: String) {
        val playlistId = content.value?.playlist?.id ?: return
        saveFavoriteLists(playlistId, FavoriteLists.remove(prefs.value.favoriteLists[playlistId].orEmpty(), listId))
    }


    suspend fun epgFor(channel: Channel): List<EpgEntry> = guide.epgFor(channel)

    fun cachedEpg(channel: Channel): List<EpgEntry> = guide.cachedEpg(channel)

    suspend fun xtreamConnections(): Pair<Int, Int>? {
        val content = content.value ?: return null
        if (!content.playlist.type.kind.knowsConnectionLimit) return null
        return c.xtream.connections(content.playlist)
    }

    // ---- Guia da conta: trocar o guia de um canal ----------------------------------------------
    // Só com conta (ver GuideController).

    /** Escolher o guia de um canal só existe com conta GOAT. */
    val epgPickerAvailable: Boolean get() = guide.pickerAvailable

    /** Países com um canal de guia com esse nome (o país da pessoa primeiro). */
    suspend fun epgSearch(query: String): EpgResult<List<EpgCountryResult>> = guide.epgSearch(query)

    /** Canais de guia prováveis para [channel] (só para mostrar como opções; nada se associa sozinho). */
    suspend fun epgSuggest(channel: Channel): EpgResult<List<EpgGuideChannel>> = guide.epgSuggest(channel)

    suspend fun epgCountries(): EpgResult<List<EpgCountryInfo>> = guide.epgCountries()

    /** A lista inteira passa a usar o guia de [country] (ver GuideController.applyEpgCountry). */
    fun applyEpgCountry(country: String, countryName: String) = guide.applyEpgCountry(country, countryName)

    /** Logótipo escolhido para [channel] na lista em uso: um URL, "" para o da lista, ou null para seguir a origem geral. */
    fun channelLogoChoice(channel: Channel): String? {
        val playlistId = content.value?.playlist?.id ?: return null
        return prefs.value.channelLogos["$playlistId:${channel.key}"]
    }

    fun setChannelLogo(channel: Channel, url: String?) {
        val playlistId = content.value?.playlist?.id ?: return
        val key = "$playlistId:${channel.key}"
        val current = prefs.value.channelLogos
        setPref(Prefs.Key.CHANNEL_LOGOS, if (url == null) current - key else current + (key to url))
    }

    /** Todos os canais da lista voltam ao guia da lista. */
    fun resetEpgMappings() = guide.resetEpgMappings()

    /** Todos os canais de guia de um país. */
    suspend fun epgCountryChannels(country: String): EpgResult<EpgCountryResult> = guide.epgCountryChannels(country)

    /** O guia de [channel] passa a ser o do canal de guia [guide] (de [country]). Grava na conta. */
    suspend fun setEpgMapping(channel: Channel, country: String, guide: EpgGuideChannel): Boolean = this.guide.setEpgMapping(channel, country, guide)

    /** [channel] volta ao guia da lista. */
    suspend fun removeEpgMapping(channel: Channel): Boolean = guide.removeEpgMapping(channel)

    // ---- Player ----------------------------------------------------------------------------

    /** Põe [channel] a tocar; CH+/CH− passam a percorrer o grupo [groupId]. */
    fun play(channel: Channel, groupId: String) {
        // Escolher um canal (também o mesmo) é um comando: tira do ecrã de parado.
        idleWatchAgain()
        // Um canal com PIN, ou de um grupo bloqueado: primeiro o PIN (o ecrã pergunta, ver [channelPin]).
        if (catalog().asksPin(channel)) {
            _channelPin.value = ChannelPin(channel, groupId)
            // (O teclado é do leitor.)
            if (playback.playing.value != null) _screen.value = Screen.Player
            return
        }
        _channelPin.value = null
        // Com uma gravação de outro canal a decorrer, pergunta antes de largar a ligação dela.
        guarded(channel) {
            playback.playIn(channel, groupId)
            _screen.value = Screen.Player
        }
    }

    /** Muda de canal dentro da categoria atual (dá a volta nas pontas). */
    fun zap(delta: Int) = guarded(null) { playback.zap(delta) }

    /** O último canal visto antes do atual: o da sessão, ou o dos Recentes (ex.: logo ao abrir a app). */
    fun previousChannel(): Channel? = playback.previousChannel()

    /** Os últimos canais vistos, sem o que está a dar: o primeiro é o de antes dele (a fila por baixo da barra do player, na TV). */
    fun watchedLately(): List<Channel> = catalog().watchedLately(playback.playing.value?.key, previousChannel()?.key)

    /** → no player: volta ao canal anterior (e carregar outra vez regressa). */
    fun playPrevious(): Boolean {
        val channel = previousChannel() ?: return false
        play(channel, groupFor(channel))
        return true
    }

    /**
     * Link do ecrã inicial (`itv://play?playlist=…&channel=…`): abre esse canal. Se a lista ainda não está
     * aberta (a app está a arrancar, ou o canal é de outra lista), fica pendente até carregar.
     */
    fun openLink(playlistId: String, channelKey: String) {
        val content = content.value
        if (content != null && content.playlist.id == playlistId && loadJob?.isActive != true) {
            val channel = content.byKey[channelKey]
            if (channel == null) return showToast(I18n.s.channelGone, NoticeMark.WARNING)
            // (Com o PIN por pôr, pede-o: o do canal ou o do grupo.)
            play(channel, groupFor(channel))
            consumeReminderOpened(channelKey)
            _openedFromOutside.value = true
            return
        }
        pendingLink = playlistId to channelKey
        if (content != null && content.playlist.id != playlistId) {
            playlists.value.firstOrNull { it.id == playlistId }?.let { switchPlaylist(it) }
        }
    }

    // ---- GoatRemote (o comando no telemóvel, ver PhoneChannels) -------------------------------

    /** Há canais para o telemóvel: a lista está aberta (no player ou nas Definições), não a carregar nem na ativação. */
    fun phoneReady(): Boolean = content.value != null && (_screen.value == Screen.Player || _screen.value == Screen.Settings)

    /** Os grupos e canais como o ecrã os mostra, sem os escondidos nem os bloqueados nas definições (mesmo desbloqueados). */
    internal fun phoneChannelList(): PhoneChannelList? {
        val content = content.value?.takeIf { phoneReady() } ?: return null
        val others = I18n.s.others
        val catalog = catalog()
        val groups = catalog.orderedGroups(includeHidden = false)
            .filterNot { catalog.isGroupLocked(it.id, Audience.PERSISTENT) }
            .map { group -> (if (group.id == PlaylistContent.OTHERS) group.copy(name = others) else group) to catalog.channelsOf(group.id, Audience.PERSISTENT) }
        return PhoneChannelList(
            playlist = content.playlist,
            groups = groups,
            prefs = prefs.value,
            favorites = favorites.value[content.playlist.id].orEmpty().toSet(),
            lists = catalog.favoriteLists(),
            current = playback.playing.value?.key,
            logos = channelLogos.value,
            byKey = content.byKey,
        )
    }

    /** O canal [key] da lista aberta, se o telemóvel o puder ver e abrir (nunca pede o PIN). */
    fun phoneChannel(key: String): Channel? {
        val content = content.value?.takeIf { phoneReady() } ?: return null
        return content.byKey[key]?.takeIf { catalog().isVisible(it, Audience.PERSISTENT) }
    }

    /**
     * O canal a ver (o mesmo que o /channels diria) e, com guia, o programa e o seguinte, para o /now. null sem lista;
     * sem canal (ou um que o telemóvel não pode ver) vai tudo a null.
     */
    /** O canal a dar e o programa dele, para o GoatLauncher mostrar no telemóvel (LauncherBridge, página "Na TV"). */
    internal fun launcherStatus(): Pair<String, String?>? {
        if (!phoneReady()) return null
        val channel = playback.playing.value?.key?.let(::phoneChannel) ?: return null
        return channel.name to programmes(channel, cachedEpg(channel)).at(System.currentTimeMillis())?.title
    }

    internal fun phoneNow(): ByteArray? {
        if (!phoneReady()) return null
        val channel = playback.playing.value?.key?.let(::phoneChannel) ?: return PhoneChannelList.nowJson(null, null, null)
        val now = System.currentTimeMillis()
        val epg = programmes(channel, cachedEpg(channel))
        val current = epg.at(now)
        val next = epg.after(current, now)
        return PhoneChannelList.nowJson(channel.key, current, next)
    }

    /**
     * O que está a dar e o seguinte em cada canal que o telemóvel vê, para o /guide. Os canais tiram-se aqui (thread
     * principal); o guia lê-se e o JSON monta-se fora dela (o guia e o EPG curto podem ler-se de qualquer thread).
     * null sem lista.
     */
    internal suspend fun phoneGuide(): ByteArray? {
        val list = withContext(Dispatchers.Main.immediate) { phoneChannelList() } ?: return null
        val rules = PhoneRules(list.prefs)
        val channels = list.groups.flatMap { it.second }
            .filter { rules.allowed(list.playlist.id, it) && list.byKey[it.key]?.uid == it.uid }
            .distinctBy { it.key }
        return withContext(Dispatchers.Default) {
            val now = System.currentTimeMillis()
            val items = channels.map { channel ->
                val epg = programmes(channel, cachedEpg(channel))
                val current = epg.at(now)
                PhoneGuideItem(channel.key, current, epg.after(current, now))
            }
            PhoneChannelList.guideJson(now, items)
        }
    }

    /** O logótipo que o ecrã mostra para o canal [key], se o telemóvel o puder ver. */
    fun phoneLogoUrl(key: String): String? = phoneChannel(key)?.let { PhoneChannelList.logoUrl(it, channelLogos.value) }

    /** A app foi para trás (ex.: voltou-se ao launcher): o "A seguir" fica com o programa que está a dar agora. */
    fun refreshHome() = publishHome()


    /**
     * Voz ("Ok Google, põe a RTP 1 na GoatTV", o pedido MEDIA_PLAY_FROM_SEARCH): abre o canal da lista aberta com esse
     * nome, como o "Enviar para a TV" (o nome igual, ou o que a comparação das listas de reserva acha sem dúvida; com
     * dúvida não abre nada). Grupos bloqueados e canais escondidos ficam de fora; um canal com PIN pede o PIN. Com a
     * lista ainda a carregar, fica para quando carregar. false se não houve canal.
     */
    fun playByVoice(name: String): Boolean {
        val wanted = name.trim()
        if (wanted.isEmpty()) return false
        val content = content.value
        if (content == null || loadJob?.isActive == true) {
            pendingVoice = wanted
            return true
        }
        val catalog = catalog()
        val pool = content.channels.filter { catalog.isVisible(it) }
        val key = SendToTv.byName(wanted, pool.map { ChannelMatch.entry(it) })
        // Dito só em parte ("Lumen" para "Lumen Cinema"): serve quando um só canal tem esse nome.
        val channel = key?.let { content.byKey[it] } ?: pool.filter { it.name.contains(wanted, ignoreCase = true) }.distinctBy { it.key }.singleOrNull()
        if (channel == null) {
            showToast(I18n.s.noChannelNamed(wanted), NoticeMark.WARNING)
            return false
        }
        play(channel, groupFor(channel))
        _openedFromOutside.value = true
        return true
    }

    /** O telemóvel escolheu [channel]: como escolhê-lo na lista de canais (o último canal grava-se na mesma). */
    fun playFromPhone(channel: Channel) = play(channel, groupFor(channel))

    /**
     * "Enviar para a TV" (ver [SendToTv]): abre o canal que a GoatTV do telemóvel estava a ver. Pela lista e chave
     * quando esta TV tem essa lista (a mesma conta), senão pelo nome nos canais que se podem ver sem PIN; no Modo TV
     * Pro procura-se na lista única. O código da resposta e o nome do canal aberto.
     */
    fun openFromPhone(request: SendRequest): Pair<Int, String> {
        idleWatchAgain()
        val content = content.value?.takeIf { phoneReady() } ?: return SendToTv.NO_LISTS to ""
        val route = SendToTv.route(request, content.playlist.id, playlists.value.map { it.id }, proMode)
        if (route == SendToTv.ROUTE_SWITCH) {
            // A outra lista abre-se e o canal fica pendente até ela carregar (como um link do ecrã inicial).
            openLink(request.playlist, request.channel)
            showToast(I18n.s.sendFrom(request.from))
            return SendToTv.OK to request.name
        }
        val catalog = catalog()
        val channel = (if (route == SendToTv.ROUTE_HERE) phoneChannel(request.channel) else null)
            ?: SendToTv.byName(request.name, content.channels.filter { catalog.isVisible(it, Audience.PERSISTENT) }.map { ChannelMatch.entry(it) })
                ?.let(::phoneChannel)
            ?: return SendToTv.NOT_FOUND to ""
        playFromPhone(channel)
        showToast(I18n.s.sendFrom(request.from))
        return SendToTv.OK to channel.name
    }

    /**
     * Põe os canais recentes no ecrã inicial (o primeiro também no "A seguir"). Fica lá sem PIN e depois de a app
     * fechar, por isso conta o bloqueio tal como está nas definições, mesmo que esteja desbloqueado nesta sessão.
     */
    private fun publishHome(locksChanged: Boolean = false) {
        val content = content.value ?: return
        val items = catalog().channelsOf(SpecialCategory.RECENT, Audience.PERSISTENT).take(HOME_ITEMS).map { ch ->
            val now = System.currentTimeMillis()
            // O launcher mostra o mesmo logótipo que a app.
            val logo = channelLogos.value[ch.key]
            val guide = guideEntries(ch)
            val current = guide.indexOfFirst { it.isOn(now) }
            HomeItem(
                if (logo != null) ch.copy(logo = logo) else ch,
                content.playlist.id,
                guide.getOrNull(current),
                if (current >= 0) guide.drop(current + 1).take(HOME_UPCOMING) else emptyList(),
            )
        }
        viewModelScope.launch { if (items.isEmpty() && locksChanged) c.home.clear() else c.home.update(items) }
    }

    /** Grupo onde [channel] fica a fazer zapping: o atual, se o tiver, senão o dele. */
    fun groupFor(channel: Channel): String = playback.groupFor(channel)

    fun channelByNumber(n: Int): Channel? = catalog().channelByNumber(n)

    fun numberCanGrow(typed: String): Boolean = catalog().numberCanGrow(typed)

    /** Teclas numéricas: muda já de canal (sem mudar de ecrã) e o zapping passa a ser por "Todos". Um canal com PIN pede-o primeiro. */
    fun playNumber(n: Int): Boolean {
        val channel = channelByNumber(n) ?: return false
        if (catalog().asksPin(channel)) _channelPin.value = ChannelPin(channel, SpecialCategory.ALL)
        else guarded(channel) { playback.playIn(channel, SpecialCategory.ALL) }
        return true
    }

    /** Resultado da pesquisa: um canal, ou um programa (a dar agora ou mais logo) num canal. */
    data class SearchHit(val channel: Channel, val programme: EpgEntry? = null)

    /** O que se encontrou, por secções: os canais, o que está a dar, o que ainda vai dar e o que já deu. */
    class SearchParts(hits: List<SearchHit>, now: Long) {
        val channels = hits.filter { it.programme == null }
        val live = hits.filter { it.programme?.isOn(now) == true }
        val later = hits.filter { h -> h.programme?.let { it.startMs > now } == true }
        val past = hits.filter { h -> h.programme?.let { it.endMs <= now } == true }
    }

    /**
     * Procura canais pelo nome e programas pelo título (sem acentos nem maiúsculas): os que estão a dar ou ainda vão dar, e os das últimas 24 h que
     * ainda se podem ver em catch-up, do mais recente para trás.
     */
    fun search(query: String): List<SearchHit> {
        val content = content.value ?: return emptyList()
        val q = searchKey(query)
        if (q.length < 2) return emptyList()
        // Um só retrato para a lista toda (um por canal refazia o filtro de países 20 000 vezes).
        val catalog = catalogFor(content)
        val visible = content.channels.filter { catalog.isVisible(it) }
        val names = searchNames(content)
        val channels = visible.asSequence().filter { q in (names[it.key] ?: searchKey(it.name)) }.take(MAX_SEARCH).map { SearchHit(it) }.toList()
        val now = System.currentTimeMillis()
        val until = now + 12 * 3600_000L
        val ahead = ArrayList<SearchHit>()
        val past = ArrayList<SearchHit>()
        // Os que já deram não contam para o limite: tiravam o lugar aos que estão a dar.
        for (ch in visible) {
            if (ahead.size >= MAX_SEARCH) break
            val (old, new) = guideEntries(ch).filter { it.endMs > now - 24 * 3600_000L && it.startMs < until && q in searchKey(it.title) }.partition { it.endMs <= now }
            new.take(2).mapTo(ahead) { SearchHit(ch, it) }
            if (past.size < MAX_SEARCH) old.filter { canCatchup(ch, it) }.takeLast(2).mapTo(past) { SearchHit(ch, it) }
        }
        return channels + ahead.take(MAX_SEARCH).sortedBy { it.programme?.startMs } + past.take(MAX_SEARCH).sortedByDescending { it.programme?.startMs }
    }

    private fun searchKey(s: String): String =
        java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(ACCENTS, "")

    /** Os nomes dos canais já sem acentos, por chave: feitos uma vez por lista e não a cada letra escrita. */
    @Volatile
    private var searchNames: Pair<PlaylistContent, Map<String, String>>? = null

    private fun searchNames(content: PlaylistContent): Map<String, String> {
        searchNames?.takeIf { it.first === content }?.let { return it.second }
        val names = HashMap<String, String>(content.channels.size * 2)
        content.channels.forEach { names[it.key] = searchKey(it.name) }
        searchNames = content to names
        return names
    }

    /** Programas do canal para a grelha (passado incluído), com o desvio horário das definições. */
    fun guideEntries(channel: Channel): List<EpgEntry> = guide.guideEntries(channel)

    // ---- Sports Hub --------------------------------------------------------------------------

    /** A hora do Sports Hub (em debug pode vir do arranque, para testar com um guia antigo). */
    fun sportsNow(): Long = c.debugNow.takeIf { it > 0 } ?: System.currentTimeMillis()

    /**
     * Os jogos do guia nos canais de desporto à vista (ver SportsHub), com os canais pelo país e língua da pessoa.
     * Percorre a lista toda: chamar fora do main.
     */
    fun sportsHub(): SportsHubResult {
        val data = content.value ?: return SportsHubResult(emptyList(), emptyList(), emptyList())
        val memory = sportsMemory?.takeIf { it.first == data.playlist.id }?.second ?: SportsMemory().also { sportsMemory = data.playlist.id to it }
        val groups = data.listed.associate { it.id to it.name }
        // Um grupo de desporto ("PT | DESPORTO") vale para os canais todos; senão vê-se o nome do canal.
        val sportsGroups = groups.filterValues { SportsHub.isSportsChannel("", it) }.keys
        val sources = channelsOf(SpecialCategory.ALL).mapNotNull { ch ->
            if (ch.categoryId !in sportsGroups && !SportsHub.isSportsChannel(ch.name, "")) return@mapNotNull null
            SportsSource(ch.key, ch.name, groups[ch.categoryId].orEmpty(), guideEntries(ch))
        }
        val locale = Locale.getDefault()
        val language = prefs.value.language.takeIf { it != "auto" }?.substringBefore('-') ?: locale.language
        return synchronized(memory) {
            SportsHub.build(sources, sportsNow(), locale.country.lowercase().ifEmpty { null }, language.ifEmpty { null }, memory)
        }.also { sportsLast = data.playlist.id to it }
    }

    /** O último Sports Hub da lista aberta, para o ecrã abrir já com ele enquanto faz as contas de novo. */
    fun sportsLast(): SportsHubResult? = sportsLast?.takeIf { it.first == content.value?.playlist?.id }?.second

    @Volatile
    private var sportsLast: Pair<String, SportsHubResult>? = null

    /** O que o Sports Hub já percebeu dos títulos da lista aberta (ver SportsMemory). */
    @Volatile
    private var sportsMemory: Pair<String, SportsMemory>? = null

    /** Os canais ainda por tentar do jogo aberto no Sports Hub, se o que está a dar falhar (ver [sportsFallback]). */
    private var sportsQueue: List<String> = emptyList()
    private var sportsPlaying: String? = null

    /** Abre o jogo no primeiro canal de [channels] (ou em [from]); se falhar, [sportsFallback] passa aos seguintes. */
    fun playGame(game: SportsGame, from: String? = null) {
        val data = content.value ?: return
        val keys = game.channels.map { it.key }.let { k -> if (from != null) listOf(from) + (k - from) else k }
        val channels = keys.mapNotNull { data.byKey[it] }
        val first = channels.firstOrNull() ?: return
        sportsQueue = channels.drop(1).take(MAX_SPORTS_TRIES).map { it.key }
        sportsPlaying = first.key
        play(first, first.categoryId)
    }

    /** O canal falhou: se era um jogo do Sports Hub, o canal seguinte a tentar (e avisa); senão null. */
    fun sportsFallback(failed: Channel): Channel? {
        if (failed.key != sportsPlaying) return null
        val data = content.value ?: return null
        while (sportsQueue.isNotEmpty()) {
            val next = data.byKey[sportsQueue.first()]
            sportsQueue = sportsQueue.drop(1)
            if (next != null) {
                sportsPlaying = next.key
                showToast(I18n.s.sportsTrying(next.name))
                return next
            }
        }
        sportsPlaying = null
        return null
    }

    /** Os programas a mostrar de [channel]: o guia, ou o EPG curto [shortEpg] já carregado (ver data/Programmes). */
    fun programmes(channel: Channel, shortEpg: List<EpgEntry>): List<EpgEntry> =
        cc.slokker.itv.data.programmes(guideEntries(channel), shortEpg)

    // ---- Catch-up ----------------------------------------------------------------------------

    /**
     * O servidor ainda guarda [entry] de [channel]? (Xtream com `tv_archive`, M3U com `catchup`, Stalker com o
     * arquivo do portal, dentro dos dias que guarda.)
     */
    fun canCatchup(channel: Channel, entry: EpgEntry): Boolean {
        val content = content.value ?: return false
        if (!content.playlist.type.kind.supportsCatchup) return false
        // A regra é a do núcleo partilhado (igual na Apple).
        return CatchupRules.available(
            m3u = content.playlist.type == PlaylistType.M3U, archiveDays = channel.archiveDays, catchupType = channel.catchupType,
            startMs = entry.startMs, nowMs = System.currentTimeMillis(),
        )
    }

    /** Vê [entry] em catch-up, desde o início (ou desde [positionMs]). */
    fun playCatchup(channel: Channel, entry: EpgEntry, positionMs: Long = 0L) {
        // Um canal com PIN: primeiro o PIN, como no direto.
        if (asksPin(channel) { playCatchup(channel, entry, positionMs) }) return
        guarded(null) {
            if (playback.playing.value?.key != channel.key) {
                playback.playIn(channel, groupFor(channel))
            }
            _screen.value = Screen.Player
            playback.startCatchup(channel, entry, positionMs)
            leaveStopped()
        }
    }

    /** Pôs-se a ver outra coisa com o canal parado (ninguém a ver, ou a gravar um programa que já deu): o ecrã de parado sai. */
    private fun leaveStopped() {
        if (_idlePhase.value == IdleWatch.STOPPED) idleWatchAgain()
    }

    /** Avança/recua no catch-up para [positionMs]; passar do direto volta ao direto. */
    fun seekCatchup(positionMs: Long) = playback.seekCatchup(positionMs)

    fun exitCatchup() = playback.exitCatchup()

    // ---- Temporizador e lembretes ------------------------------------------------------------

    /** Liga o temporizador para daqui a [minutes] minutos (null desliga). */
    fun setSleepTimer(minutes: Int?, announce: Boolean = true) {
        sleepFollow?.cancel()
        _sleepUntil.value = null
        _sleepAt.value = minutes?.let { System.currentTimeMillis() + it * 60_000L }
        if (!announce) return
        val s = I18n.s
        notify(AppNotice(minutes?.let { s.sleepSet(it) } ?: s.sleepOff, NoticeMark.SLEEP, title = s.sleepTimer, sub = minutes?.let { s.sleepSet(it) } ?: s.off, key = "sleep"))
    }

    /** O fim do que está a dar no canal principal: o programa do guia (em direto ou atrás dele), o que já deu ou a gravação. null sem guia, ou já no último minuto. */
    fun sleepEnd(): SleepEnd? = watchedEnd()?.takeIf { SleepRules.offers(it, System.currentTimeMillis()) }

    private fun watchedEnd(): SleepEnd? {
        val main = mainPlayback ?: return null
        val now = System.currentTimeMillis()
        catchup.value?.let { cu ->
            return SleepRules.archive(cu.channel.key, cu.title, cu.startMs, cu.endMs, main.programmePositionMs() ?: cu.positionMs, (main.player?.playbackParameters?.speed ?: 1f).toDouble(), now)
        }
        val channel = playing.value ?: return null
        val behind = main.timeshift?.takeIf { it.available }?.behindMs ?: 0L
        return guideEntries(channel).at(now - behind)?.let { SleepRules.live(channel.key, it.title, it.startMs, it.endMs, behind) }
    }

    /** Liga o temporizador para o fim de [end], e vai atrás dele: uma pausa, um salto ou o guia a mudar também mudam a hora. */
    fun sleepAfter(end: SleepEnd) {
        sleepFollow?.cancel()
        _sleepUntil.value = end.id
        _sleepAt.value = end.atMs
        val s = I18n.s
        val text = s.sleepProgrammeAt(formatTime(end.atMs))
        notify(AppNotice(text, NoticeMark.SLEEP, title = s.sleepTimer, sub = text, key = "sleep"))
        sleepFollow = viewModelScope.launch {
            while (true) {
                delay(SleepRules.CHECK_MS)
                val at = _sleepAt.value ?: break
                _sleepAt.value = SleepRules.follow(at, end.id, watchedEnd(), System.currentTimeMillis())
            }
        }
    }

    /** Uma tecla que foi para o PIN ou para outro painel da ilha: no último minuto do temporizador também mostra que há alguém a ver. */
    fun stayAwake() {
        val at = _sleepAt.value ?: return
        if (at - System.currentTimeMillis() <= SLEEP_WARNING_MS) setSleepTimer(null)
    }

    // ---- Parar se ninguém estiver a ver (definição idle_stop, ver playback/IdleWatch) -----------------

    private val idleWatch = IdleWatch()
    private val _idlePhase = MutableStateFlow(IdleWatch.WATCHING)

    /** A fase da contagem (IdleWatch.WATCHING, PROMPT ou STOPPED): o aviso "Ainda estás a ver?" e o ecrã de parado. */
    val idlePhase: StateFlow<Int> = _idlePhase.asStateFlow()
    private val _idleSecondsLeft = MutableStateFlow(0)

    /** Os segundos que faltam no aviso. */
    val idleSecondsLeft: StateFlow<Int> = _idleSecondsLeft.asStateFlow()

    /** O leitor regista aqui como largar o canal (e a sessão de media) quando ninguém estava a ver; null sem leitor. */
    var onIdleStop: (() -> Unit)? = null

    private fun idleClock() = android.os.SystemClock.elapsedRealtime()

    /**
     * Testes: `adb shell setprop debug.goattv.idle <segundos>` põe o aviso ao fim desses segundos sem mexer (só nas
     * versões de testes; lido ao abrir a app).
     */
    private val debugIdleLimitMs: Long? = if (!cc.slokker.itv.BuildConfig.DEBUG) null else runCatching {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.idle")).inputStream.bufferedReader().readText().trim().toLong() * 1000
    }.getOrNull()?.takeIf { it > 0 }

    /** O canal parado para gravar um programa que já deu (o fornecedor só deixa uma ligação), até se dizer "Ver outra vez": o id dele. */
    private val _airedHold = MutableStateFlow<String?>(null)
    val airedHold: StateFlow<String?> = _airedHold.asStateFlow()

    private fun publishIdle() {
        val now = idleClock()
        val phase = if (_airedHold.value != null) IdleWatch.STOPPED else idleWatch.phase()
        val before = _idlePhase.value
        _idleSecondsLeft.value = idleWatch.secondsLeft(now)
        if (phase == before) return
        _idlePhase.value = phase
        if (phase == IdleWatch.STOPPED) {
            // Já não se vê nada: as gravações deixam de ver este canal como o que se está a ver.
            updateWatching()
            onIdleStop?.invoke()
        } else if (before == IdleWatch.STOPPED) {
            updateWatching()
        }
    }

    /**
     * Um comando do utilizador (tecla, toque, o GoatRemote, a sessão de media): recomeça a contagem. Devolve true se
     * mostrava o aviso: esse comando só serve para o fechar (quem chama não o passa à app). Na thread principal.
     */
    fun noteInput(): Boolean {
        val prompt = idleWatch.phase() == IdleWatch.PROMPT
        if (idleWatch.phase() == IdleWatch.WATCHING) {
            idleWatch.onInput(idleClock())
            return false
        }
        idleWatch.onInput(idleClock())
        publishIdle()
        return prompt
    }

    /** "Ver outra vez" no ecrã de parado (ou outro canal, ou o "continuar" da sessão de media): o canal volta a abrir. */
    fun idleWatchAgain() {
        val held = _airedHold.value != null
        _airedHold.value = null
        if (idleWatch.phase() == IdleWatch.WATCHING) {
            idleWatch.onInput(idleClock())
            if (held) publishIdle()
            return
        }
        // Parou sozinha ao fim de horas sem ninguém: o que se desbloqueou também já não conta.
        if (idleWatch.phase() == IdleWatch.STOPPED) relock()
        idleWatch.watchAgain(idleClock())
        publishIdle()
    }

    private fun startIdleWatch() {
        viewModelScope.launch {
            while (true) {
                delay(1_000)
                val channel = playback.playing.value
                // Uma gravação a usar a ligação deste canal: a contagem espera (parar o canal não a deve tocar).
                val recording = channel != null && activeRecordings.value.any { it.playlistId == content.value?.playlist?.id && it.channelKey == channel.key }
                val active = channel != null && playerVisible && !recording
                idleWatch.tick(idleClock(), debugIdleLimitMs ?: IdleWatch.limitMs(prefs.value.idleStop), active)
                publishIdle()
            }
        }
        // Mudar de canal também é um comando (e tira do ecrã de parado).
        viewModelScope.launch { playback.playing.map { it?.key }.distinctUntilChanged().collect { idleWatchAgain() } }
    }

    fun hasReminder(channel: Channel, entry: EpgEntry): Boolean = reminderList.has(channel, entry)

    /** Marca/desmarca o lembrete de um programa que ainda vai começar. */
    fun toggleReminder(channel: Channel, entry: EpgEntry) = reminderList.toggle(channel, entry)


    /** Aberto pela notificação do lembrete (telemóvel): o lembrete desse canal já fez o que tinha a fazer, o cartão não aparece. */
    private fun consumeReminderOpened(channelKey: String) {
        reminderList.due(System.currentTimeMillis())?.takeIf { it.channelKey == channelKey }?.let(reminderList::consume)
    }

    /** Lembrete a mostrar agora (o programa começa dentro de 1 min, ou começou há pouco). */
    fun dueReminder(now: Long): Reminder? = reminderList.due(now)

    /** O lembrete já foi mostrado: sai da lista (e, com [watch], muda para o canal). */
    fun consumeReminder(reminder: Reminder, watch: Boolean) {
        reminderList.consume(reminder)
        if (!watch) return
        // (Com o PIN por pôr, pede-o: o do canal ou o do grupo.)
        val channel = content.value?.byKey?.get(reminder.channelKey) ?: return
        play(channel, groupFor(channel))
    }

    // ---- Gravações ---------------------------------------------------------------------------
    // O RecordingManager é do processo (continua com a app em segundo plano); aqui diz-se o que o player está a ver,
    // pergunta-se antes de largar a ligação de uma gravação e fazem-se as marcadas a partir do guia.

    private val recordings get() = c.recordings

    /** As gravações no disco (as a decorrer também). */
    val recordingList: StateFlow<List<RecordingInfo>> get() = recordings.list
    val recordingSchedule: StateFlow<Schedule> get() = recordings.schedule
    val activeRecordings: StateFlow<List<RecordingManager.Active>> get() = recordings.active

    /** "Mudar para X para gravar" / "Não gravar" (uma marcada noutro canal, quase a começar). */
    val recordingPrompt: StateFlow<ScheduledRecording?> get() = recordings.prompt

    /** O canal cuja ligação é de uma gravação: o player abre-o pelo anel dela (ver RecordingManager.ringFor). */
    val recordingRing: StateFlow<RecordingPlan.Busy?> get() = recordings.ringFor

    /**
     * Com uma gravação a decorrer, o que se ia fazer (outro canal, catch-up, outra lista) à espera da resposta.
     * [live]: não há gravação, mas está-se em pausa ou atrás do direto, e o que está guardado perde-se.
     */
    class SwitchPrompt(val title: String, val action: () -> Unit, val live: Boolean = false)
    private val _switchPrompt = MutableStateFlow<SwitchPrompt?>(null)
    val switchPrompt: StateFlow<SwitchPrompt?> = _switchPrompt.asStateFlow()

    private var playerVisible = false

    init {
        recordings.canOpenScheduledSource = ::canOpenScheduledSource
        recordings.airedRoom = ::airedRoom
        // Os que ficaram por gravar da última vez: a lista deles abriu, já se sabe de onde os pedir.
        viewModelScope.launch { content.collect { it?.let(::attachAired) } }
        viewModelScope.launch { playback.extras.collect { recordings.tick() } }
        viewModelScope.launch {
            recordings.events.collect { e ->
                val s = I18n.s
                when (e) {
                    is RecordingManager.Event.Started -> notifyRecordingNow(e.info)
                    is RecordingManager.Event.Finished -> when {
                        e.info.state == RecordingState.DONE || e.info.reason == RecordingReason.USER -> {
                            val minutes = ((e.info.fileEndMs - e.info.fileStartMs) / 60_000).toInt()
                            notify(
                                AppNotice.of(
                                    s.recordingSaved(e.info.title), e.info.title, NoticeMark.DONE, channelOf(e.info.playlistId, e.info.channelKey),
                                    more = if (minutes > 0) s.minutes(minutes) else null, key = "recording",
                                ),
                            )
                        }
                        else -> showToast(
                            when {
                                e.info.reason == RecordingReason.LOW_SPACE -> s.recordingStoppedSpace
                                e.info.savedAtMs != null && e.info.state == RecordingState.FAILED -> s.recordingAiredFailed(e.info.title)
                                else -> s.recordingStoppedConnection
                            },
                            NoticeMark.WARNING,
                        )
                    }
                    is RecordingManager.Event.Skipped -> when (e.reason) {
                        RecordingPlan.SKIP_USER -> Unit
                        RecordingPlan.SKIP_HLS -> showToast(s.recordingHlsOnly, NoticeMark.WARNING)
                        RecordingPlan.SKIP_SPACE -> showToast(s.recordingNoSpace, NoticeMark.WARNING)
                        RecordingPlan.SKIP_CONNECTION_LIMIT ->
                            showToast("${s.recordingSkipped(e.recording.title)} · ${s.secondOneConnection}", NoticeMark.WARNING)
                        else -> notify(
                            AppNotice.of(s.recordingSkipped(e.recording.title), e.recording.title, NoticeMark.OFF, channelOf(e.recording.playlistId, e.recording.channelKey), key = "recording"),
                        )
                    }
                }
            }
        }
        // Uma marcada noutro canal: ninguém disse que não, ou disse que sim; muda-se (também de lista, se for de outra).
        viewModelScope.launch {
            recordings.switchTo.collect { r -> openLink(r.playlistId, r.channelKey) }
        }
        viewModelScope.launch { playback.playing.collect { updateWatching() } }
        startIdleWatch()
        viewModelScope.launch { playback.catchup.collect { updateWatching() } }
        viewModelScope.launch {
            // (Só com as da pessoa: as de origem, ao arrancar, punham os dias a contar do zero de cada vez.)
            combine(prefs, profile.loaded) { p, loaded -> p.takeIf { loaded } }.filterNotNull().collect { p ->
                recordings.setPadding(p.recordPaddingBeforeMin, p.recordPaddingAfterMin)
                recordings.setKeepDays(p.recordKeepDays)
            }
        }
        recordings.inUse = { playback.catchup.value?.recording == recordings.files.videoFile(it.id).toURI().toString() }
        // A qualidade dos HLS: a definição vale em todos; a escolha à mão no leitor só até se mudar de canal.
        // Com dados móveis (só nos telemóveis; as TVs estão na Wi-Fi ou no cabo) e mobile_data_quality = auto, conta como
        // "poupar dados"; a rede muda a meio do canal e o leitor volta a fazer o plano (ver HlsQualityControl.version).
        val metered = cc.slokker.itv.ui.player.goatcore.MeteredNetwork(getApplication()).also { it.start() }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(prefs, metered.metered) { p, cellular ->
                cc.slokker.itv.media.HlsQuality.effectivePreference(p.hlsQuality, p.mobileDataQuality, cellular)
            }.distinctUntilChanged().collect { cc.slokker.itv.ui.player.goatcore.HlsQualityControl.preference = it }
        }
        viewModelScope.launch {
            playback.playing.map { it?.key }.distinctUntilChanged().collect { cc.slokker.itv.ui.player.goatcore.HlsQualityControl.clearPin() }
        }
        // As séries marcam os programas novos que o guia vai trazendo.
        recordings.guide = { playlistId, key -> content.value?.takeIf { it.playlist.id == playlistId }?.byKey?.get(key)?.let(::guideEntries) }
        viewModelScope.launch { guide.version.collect { recordings.expandSeries(::seriesInstance) } }
    }

    /** A atividade fechou de vez: as gravações continuam, mas já não há quem diga o que se vê nem o guia. */
    override fun onCleared() {
        recordings.canOpenScheduledSource = null
        recordings.airedRoom = null
        recordings.inUse = { false }
        recordings.watching = null
        recordings.guide = null
        super.onCleared()
    }

    /** O player está à vista (a TV, ou o telemóvel com o canal aberto) ou não. */
    fun onPlayerVisible(visible: Boolean) {
        if (!visible) leftOpen = playerVisible
        playerVisible = visible
        hiddenAt = if (visible) 0L else idleClock()
        updateWatching()
    }

    private fun updateWatching() {
        val channel = playback.playing.value
        val content = content.value
        val cu = playback.catchup.value
        // Uma gravação do disco não usa a ligação: para as marcadas é como não estar a ver nada.
        recordings.watching = if (!playerVisible || _idlePhase.value == IdleWatch.STOPPED || channel == null || content == null || cu?.recording != null) {
            null
        } else {
            RecordingPlan.Watching(content.playlist.id, channel.key, live = cu == null)
        }
    }

    /** O anel novo usa o portão principal. Só substitui o direto do próprio canal. */
    private fun canOpenScheduledSource(recording: ScheduledRecording, switching: Boolean): Boolean {
        val watching = recordings.watching
        if (!switching && watching != null && (!watching.live || !recording.sameChannel(watching.playlistId, watching.channelKey))) {
            return false
        }
        val loaded = tiles().firstOrNull { it.playlist.id == recording.playlistId }
            ?: content.value?.takeIf { it.playlist.id == recording.playlistId }
        val playlist = loaded?.playlist ?: playlists.value.firstOrNull { it.id == recording.playlistId } ?: return true
        // Depois de o player largar o direto (ou sem player à vista), os extra
        // e as gravações continuam a ocupar as suas próprias ligações.
        return providerRoom(playlist, loaded?.account?.maxConnections, exceptTile = 0)
    }

    /** As gravações a decorrer de [channel] (da lista aberta). */
    fun recordingOf(channel: Channel): RecordingManager.Active? {
        val id = content.value?.playlist?.id ?: return null
        return activeRecordings.value.firstOrNull { it.playlistId == id && it.channelKey == channel.key }
    }

    /** O endereço de [channel] que uma gravação usa (o player abre-o pelo anel dela), ou null. */
    fun recordingRingUrl(channel: Channel): String? = recordings.ringUrl(content.value?.playlist?.id, channel.key)


    /**
     * [action] precisa da ligação ao fornecedor para outra coisa ([channel] em direto, ou null: outro canal, um
     * catch-up do servidor, outra lista). Com uma gravação a decorrer de outra coisa, pergunta primeiro.
     */
    private fun guarded(channel: Channel?, action: () -> Unit) {
        val active = activeRecordings.value
        val playlistId = content.value?.playlist?.id
        val same = channel != null && active.all { it.playlistId == playlistId && it.channelKey == channel.key }
        if (active.isNotEmpty() && !same) {
            _switchPrompt.value = SwitchPrompt(active.first().info.title, action)
            return
        }
        // Em pausa ou atrás do direto: mudar apaga o anel. O mesmo canal não muda nada.
        val leaving = channel == null || channel.key != playback.playing.value?.key
        if (leaving && prefs.value.protectPaused && liveShifted()) {
            _switchPrompt.value = SwitchPrompt("", action, live = true)
            return
        }
        action()
    }

    /** O player diz se se está em pausa ou atrás do direto (ver Timeshift.worthAsking); sem player, nunca. */
    var liveShifted: () -> Boolean = { false }

    /** A resposta: parar a gravação e fazer o que se pediu, ou ficar a gravar ([stop] false). */
    fun answerSwitch(stop: Boolean) {
        val p = _switchPrompt.value ?: return
        _switchPrompt.value = null
        if (!stop) return
        if (!p.live) recordings.stopAll()
        p.action()
    }

    /** A resposta ao aviso de uma marcada ("Mudar para X para gravar" ou "Não gravar"). */
    fun answerRecordingPrompt(id: String, switch: Boolean) = recordings.answer(id, switch)

    /** O programa a dar em [channel] (o guia, ou o EPG curto). */
    private fun programmeNow(channel: Channel): EpgEntry? = programmes(channel, cachedEpg(channel)).at(System.currentTimeMillis())

    /** "Gravar" no player: o programa a dar, desde o início que o anel da pausa do direto ainda tem. */
    internal fun recordNow(channel: Channel, feed: ChannelFeed?) {
        val s = I18n.s
        if (feed == null) return showToast(s.recordingNotRecordable, NoticeMark.WARNING)
        val content = content.value
        val p = programmeNow(channel)
        val refusal = recordings.recordNow(
            feed,
            RecordingManager.Meta(content?.playlist?.id, channel.key, channel.name, logoOf(channel), p?.title ?: channel.name, p?.startMs, p?.endMs, groupId = channel.categoryId),
        )
        when (refusal) {
            null -> Unit
            RecordingManager.Refusal.NO_SPACE -> showToast(s.recordingNoSpace, NoticeMark.WARNING)
            RecordingManager.Refusal.OTHER_CHANNEL -> showToast(s.recordingOtherChannel, NoticeMark.WARNING)
            RecordingManager.Refusal.ALREADY -> (recordingOf(channel)?.info)?.let(::notifyRecordingNow) ?: showToast(s.recordingNow(p?.title ?: channel.name))
            RecordingManager.Refusal.NOT_RECORDABLE -> showToast(s.recordingNotRecordable, NoticeMark.WARNING)
        }
    }

    /** "A gravar", o programa e até quando (com guia). */
    private fun notifyRecordingNow(info: RecordingInfo) {
        val guide = info.programmeEndMs - info.programmeStartMs < RecordingPlan.MAX_NO_EPG_MS
        notify(
            AppNotice(
                I18n.s.recordingNow(info.title), NoticeMark.RECORD, channelOf(info.playlistId, info.channelKey), title = I18n.s.recordingPill,
                sub = listOfNotNull(info.title, if (guide) "${formatTime(info.programmeStartMs)} – ${formatTime(info.programmeEndMs)}" else null).joinToString(" · "),
                key = "recording",
            ),
        )
    }

    /** O canal [key] da lista [playlistId], se for a que está aberta (para o logótipo dele num aviso). */
    internal fun channelOf(playlistId: String?, key: String?): Channel? = content.value?.takeIf { it.playlist.id == playlistId }?.byKey?.get(key)

    /** "Parar a gravação" de [channel]. */
    fun stopRecording(channel: Channel) {
        recordingOf(channel)?.let { recordings.stop(it.info.id) }
    }

    fun stopRecording(id: String) = recordings.stop(id)

    fun deleteRecording(id: String) {
        // A ver esta gravação: sai dela primeiro (volta ao direto do canal a dar).
        val file = recordings.files.videoFile(id).toURI().toString()
        if (playback.catchup.value?.recording == file) playback.exitCatchup()
        c.recordingResume.clear(file)
        recordings.delete(id)
        showToast(I18n.s.recordingDeleted, NoticeMark.DONE)
    }

    fun cancelScheduled(id: String) {
        recordings.cancel(id)
        showToast(I18n.s.recordingCancelled, NoticeMark.OFF)
    }

    fun cancelSeries(seriesId: String) {
        recordings.cancelSeries(seriesId)
        showToast(I18n.s.recordingCancelled, NoticeMark.OFF)
    }

    /** O espaço livre onde ficam as gravações. */
    fun recordingFreeBytes(): Long = recordings.freeBytes()

    /** Onde se pode gravar (no aparelho ou num disco USB): a chave e "nome · espaço livre". */
    fun recordingVolumes(): List<Pair<String, String>> = recordings.storage.volumes().map { v ->
        val name = v.label ?: if (v.removable) I18n.s.storageUsb else I18n.s.storageThisDevice
        v.key to "$name · ${I18n.s.recordingsFree(cc.slokker.itv.ui.player.sizeLabel(v.freeBytes))}"
    }

    /** O sítio onde vão as gravações novas (o escolhido, se estiver ligado). */
    fun recordingVolume(): String {
        val volumes = recordings.storage.volumes()
        return (volumes.firstOrNull { it.key == recordings.storage.chosen } ?: volumes.first()).key
    }

    fun setRecordingVolume(key: String) {
        recordings.storage.chosen = key
    }

    /** O logótipo que a app mostra para [channel] (o escolhido/do guia, ou o da lista). */
    private fun logoOf(channel: Channel): String? = channelLogos.value[channel.key] ?: channel.logo

    // ---- Gravar um programa que já deu (ver AiredProgramme) -------------------------------------

    /** Dá para gravar: ainda não acabou, ou já deu e o servidor tem-no. */
    fun canRecord(channel: Channel, entry: EpgEntry): Boolean = entry.endMs > System.currentTimeMillis() || canCatchup(channel, entry)

    /** O que se está a copiar agora do arquivo do servidor, e onde vai. */
    val airedNow: StateFlow<AiredProgramme?> get() = recordings.airedNow

    private val _airedAsk = MutableStateFlow<AiredProgramme?>(null)

    /** Só há uma ligação e está a ser usada: gravar já (o canal pára) ou quando ninguém estiver a ver? */
    val airedAsk: StateFlow<AiredProgramme?> = _airedAsk.asStateFlow()

    /** Pede a gravação de [entry], que já deu; pedida, desiste dela. */
    private fun recordAired(channel: Channel, entry: EpgEntry) {
        val s = I18n.s
        val content = content.value ?: return
        if (!canCatchup(channel, entry)) return
        val id = content.playlist.id
        recordingSchedule.value.aired.firstOrNull { it.same(id, channel.key, entry.startMs) }?.let { return cancelAired(it.id) }
        if (asksPin(channel) { recordAired(channel, entry) }) return
        recordingList.value.firstOrNull { it.playlistId == id && it.channelKey == channel.key && it.programmeStartMs == entry.startMs && it.state == RecordingState.DONE }
            ?.let { return showToast(s.recordingSaved(it.title), NoticeMark.DONE) }
        val now = System.currentTimeMillis()
        val w = AiredRecording.window(entry.startMs, entry.endMs, prefs.value.recordPaddingBeforeMin, prefs.value.recordPaddingAfterMin, now)
        val p = AiredProgramme(
            id = RecordingManager.newId(now), playlistId = id, channelKey = channel.key, channelName = channel.name, logo = logoOf(channel),
            title = entry.title, startMs = entry.startMs, endMs = entry.endMs, fromMs = w.fromMs, toMs = w.toMs, groupId = channel.categoryId,
        )
        recordings.addAired(p, airedSource(content, channel, p))
        if (airedRoom(p) == AiredRecording.ROOM_NONE) _airedAsk.value = p
        else notify(AppNotice.of(s.recordingNow(p.title), p.title, NoticeMark.RECORD, channel, key = "recording"))
    }

    /** A resposta a [airedAsk]: já ([now]: o canal pára enquanto se grava; [say]: diz-se num aviso), ou quando ninguém estiver a ver. */
    fun answerAired(now: Boolean, say: Boolean = false) {
        val p = _airedAsk.value ?: return
        _airedAsk.value = null
        if (recordingSchedule.value.aired.none { it.id == p.id }) return
        if (now) {
            recordings.airedFirst(p.id)
            _airedHold.value = p.id
            publishIdle()
            if (say) notify(AppNotice.of(I18n.s.recordingNow(p.title), p.title, NoticeMark.RECORD, channelOf(p.playlistId, p.channelKey), key = "recording"))
        } else {
            val s = I18n.s
            notify(AppNotice(s.recordingWaits, NoticeMark.RECORD, title = p.title, sub = s.recordingWaits, channel = channelOf(p.playlistId, p.channelKey), key = "recording"))
        }
    }

    fun cancelAired(id: String) {
        if (_airedAsk.value?.id == id) _airedAsk.value = null
        recordings.cancelAired(id)
        showToast(I18n.s.recordingCancelled, NoticeMark.OFF)
    }

    /** A conta deste programa tem uma ligação livre agora? */
    private fun airedRoom(p: AiredProgramme): Int {
        val main = content.value
        val playlist = playlists.value.firstOrNull { it.id == p.playlistId } ?: main?.playlist?.takeIf { it.id == p.playlistId } ?: return AiredRecording.ROOM_NONE
        fun same(o: Playlist?) = o != null && o.sharesConnectionsWith(playlist)
        val watching = recordings.watching != null && same(main?.playlist)
        val extras = if (recordings.watching == null) emptyList() else playback.extras.value.filter { same(it.content.playlist) }
        val others = extras.size + activeRecordings.value.count { a -> same(playlists.value.firstOrNull { it.id == a.playlistId }) }
        val limit = (listOf(main) + extras.map { it.content }).firstOrNull { it?.playlist?.id == playlist.id }?.account?.maxConnections?.takeIf { it > 0 }
        return AiredRecording.room(watching, others, if (playlist.type.kind.singleConnection) 1 else limit)
    }

    /** De onde se pede [p], a partir de cada ponto. Não segura o ViewModel nem a lista: com a app fechada, a gravação continua. */
    private fun airedSource(content: PlaylistContent, channel: Channel, p: AiredProgramme): suspend (Long) -> AiredSource? {
        // No Modo TV Pro, a melhor fonte do canal que tenha arquivo.
        val (member, source) = content.pro?.resolve(channel.key)?.firstOrNull { (_, c) -> c.archiveDays > 0 } ?: (content to channel)
        val slim = PlaylistContent(member.playlist, emptyList(), emptyList(), member.account)
        val links = stalkerLinks
        val correction = prefs.value.catchupOffsetMin
        val agent = SafeInput.headerSafe(source.userAgent ?: prefs.value.userAgent).ifBlank { IPTV_USER_AGENT }
        return { position ->
            val request = PlaybackRequest.of(slim, source, Catchup(source, p.title, p.fromMs, p.toMs, position), null, links, correction)
            val fresh = request.freshLinks?.invoke()
            val candidates = fresh?.candidates ?: request.candidates
            // (Sem arquivo, o pedido seria o do direto.)
            if (request.live || candidates.isEmpty()) null
            else AiredSource(candidates, fresh?.archiveStartMs ?: request.archiveStartMs, agent, source.referrer)
        }
    }

    private fun attachAired(content: PlaylistContent) {
        for (p in recordingSchedule.value.aired) {
            if (p.playlistId != content.playlist.id || recordings.hasAiredSource(p.id)) continue
            val channel = content.byKey[p.channelKey] ?: continue
            recordings.attachAired(p.id, airedSource(content, channel, p))
        }
        recordings.tick()
    }

    /** Como está marcado um programa no guia. */
    enum class RecordMark { NONE, ONE, SERIES }

    fun recordMark(channel: Channel, entry: EpgEntry): RecordMark {
        val id = content.value?.playlist?.id ?: return RecordMark.NONE
        if (entry.endMs <= System.currentTimeMillis()) {
            return if (recordingSchedule.value.aired.any { it.same(id, channel.key, entry.startMs) }) RecordMark.ONE else RecordMark.NONE
        }
        if (recordings.seriesFor(id, channel.key, entry.title) != null) return RecordMark.SERIES
        if (recordings.scheduledFor(id, channel.key, entry.startMs) != null) return RecordMark.ONE
        // O programa a gravar agora também conta como marcado.
        val active = recordingOf(channel)
        return if (active != null && active.info.programmeStartMs == entry.startMs) RecordMark.ONE else RecordMark.NONE
    }

    /** A marcada de [entry] em [channel] (com as tentativas do canal e o User-Agent, para gravar sem a app aberta). */
    private fun scheduledFor(channel: Channel, entry: EpgEntry, seriesId: String? = null): ScheduledRecording? {
        val content = content.value ?: return null
        val playlist = content.playlist
        // O Stalker dá o link na hora (e caduca): não dá para guardar para depois.
        if (playlist.type.kind.linkAtPlayTime) return null
        val candidates = cc.slokker.itv.data.streamCandidates(playlist, channel, streamFormat.value, content.account?.allowedFormats.orEmpty())
        return ScheduledRecording(
            id = "s-${entry.startMs}-${java.util.UUID.randomUUID().toString().take(6)}",
            playlistId = playlist.id, channelKey = channel.key, channelName = channel.name, logo = logoOf(channel),
            title = entry.title, startMs = entry.startMs, endMs = entry.endMs, candidates = candidates,
            userAgent = SafeInput.headerSafe(channel.userAgent ?: prefs.value.userAgent).ifBlank { IPTV_USER_AGENT },
            referrer = channel.referrer, seriesId = seriesId,
            groupId = channel.categoryId,
        )
    }

    private fun seriesInstance(rule: SeriesRule, entry: EpgEntry): ScheduledRecording? {
        val channel = content.value?.takeIf { it.playlist.id == rule.playlistId }?.byKey?.get(rule.channelKey) ?: return null
        return scheduledFor(channel, entry, rule.id)
    }

    /**
     * Menu (TV) ou o botão ⏺ (telemóvel) num programa do guia: gravar → gravar a série → desmarcar. O programa a dar no
     * canal a ver grava-se já ("Gravar" do player).
     */
    internal fun cycleRecording(channel: Channel, entry: EpgEntry, feed: ChannelFeed? = null) {
        val s = I18n.s
        val content = content.value ?: return
        val now = System.currentTimeMillis()
        if (entry.endMs <= now) return recordAired(channel, entry)
        val playlistId = content.playlist.id
        val mark = recordMark(channel, entry)
        // Um canal com PIN: a gravação marcada muda para ele à hora sem o pedir, por isso pede-se aqui (desmarcar não).
        if (mark != RecordMark.SERIES && asksPin(channel) { cycleRecording(channel, entry, feed) }) return
        when (mark) {
            RecordMark.NONE -> {
                // A dar agora no canal a ver: grava-se do anel (desde o início do programa).
                if (entry.startMs <= now && playback.playing.value?.key == channel.key && feed != null) return recordNow(channel, feed)
                val r = scheduledFor(channel, entry) ?: return showToast(s.recordingNotRecordable, NoticeMark.WARNING)
                if (r.url == null) return showToast(s.recordingHlsOnly, NoticeMark.WARNING)
                val overlap = recordings.schedule(r).firstOrNull()
                if (overlap != null) showToast(s.recordingOverlap(overlap.title), NoticeMark.WARNING)
                else notify(AppNotice.of(s.recordingScheduled(entry.title), entry.title, NoticeMark.RECORD, channel, more = formatTime(entry.startMs), key = "recording"))
            }
            RecordMark.ONE -> {
                val first = recordings.scheduledFor(playlistId, channel.key, entry.startMs)
                val ruleId = "series-${java.util.UUID.randomUUID().toString().take(8)}"
                val rule = SeriesRule(ruleId, playlistId, channel.key, channel.name, logoOf(channel), entry.title)
                val one = (first ?: scheduledFor(channel, entry))?.copy(seriesId = ruleId)
                if (one == null) {
                    // A gravar agora (sem marcada): a série vale para os próximos.
                    recordings.addSeries(rule, null, ::seriesInstance)
                } else {
                    recordings.addSeries(rule, one, ::seriesInstance)
                }
                notify(AppNotice.of(s.recordingSeriesScheduled(entry.title), entry.title, NoticeMark.RECORD, channel, key = "recording"))
            }
            RecordMark.SERIES -> {
                recordings.seriesFor(playlistId, channel.key, entry.title)?.let { recordings.cancelSeries(it.id) }
                recordings.scheduledFor(playlistId, channel.key, entry.startMs)?.let { recordings.cancel(it.id) }
                notify(AppNotice(s.recordingCancelled, NoticeMark.OFF, channel, title = s.recordingCancelled, sub = entry.title, key = "recording"))
            }
        }
    }

    /** O player diz onde vai numa gravação: guarda-se para continuar daí (ver playRecording). */
    fun rememberRecordingPosition(recording: String, positionMs: Long) = c.recordingResume.set(recording, positionMs)

    /** O canal da gravação [info] tem PIN (ele, ou o grupo dele): vê-la pede-o, menos com o que já se deu nesta sessão ([unlocked]). */
    fun recordingLocked(info: RecordingInfo, unlocked: Set<String> = emptySet()): Boolean {
        val prefs = prefs.value
        val group = info.groupId ?: content.value?.takeIf { it.playlist.id == info.playlistId }?.byKey?.get(info.channelKey)?.categoryId
        return RecordingLock.asksPin(prefs.pinHash != null, prefs.lockedChannels, prefs.lockedGroups, unlocked, info.playlistId, info.channelKey, group)
    }

    /** Vê uma gravação do disco no player (com a barra e os saltos do catch-up; sem ligação ao fornecedor). */
    fun playRecording(info: RecordingInfo) {
        val content = content.value
        val file = recordings.files.videoFile(info.id)
        if (!file.exists()) return
        val channel = content?.takeIf { it.playlist.id == info.playlistId }?.byKey?.get(info.channelKey)
            ?: Channel(uid = -1, key = "rec:${info.id}", num = 0, name = info.channelName, logo = info.logo, categoryId = "")
        // De um canal com PIN: primeiro o PIN, como para o abrir.
        if (recordingLocked(info, unlocked.value)) {
            _channelPin.value = ChannelPin(channel.copy(key = info.channelKey.orEmpty()), channel.categoryId, playlistId = info.playlistId) { playRecording(info) }
            return
        }
        // Sem canal a dar não há player: abre-se o canal da gravação (ou o primeiro) por baixo dela.
        if (playback.playing.value == null) {
            // Um canal com PIN não fica por baixo: ao sair da gravação, dava sem o pedir.
            val base = content?.byKey?.get(info.channelKey)?.takeUnless { catalog().isBlocked(it) }
                ?: channelsOf(SpecialCategory.ALL).firstOrNull { !catalog().isBlocked(it) } ?: return
            playback.playIn(base, groupFor(base))
        }
        _screen.value = Screen.Player
        val end = if (info.recording) System.currentTimeMillis() else info.fileEndMs
        val uri = file.toURI().toString()
        // Continua onde se ficou da outra vez (ver RecordingResumeRules).
        val from = RecordingResumeRules.startAt(c.recordingResume.get(uri), end - info.fileStartMs)
        playback.startRecording(Catchup(channel, info.title, info.fileStartMs, end.coerceAtLeast(info.fileStartMs + 1), from, recording = uri))
        leaveStopped()
    }

    // ---- Segundo canal -------------------------------------------------------------------------

    /**
     * Pode-se abrir um canal extra de [playlist] (no lugar [replacing], ou num novo)? Só se a conta dela ainda tiver
     * uma ligação livre, contando os outros canais e as gravações (nas M3U não se sabe: deixa-se tentar).
     */
    fun secondAllowed(playlist: Playlist, replacing: Int? = null): Boolean =
        providerRoom(playlist, limit = null, exceptTile = playback.replacedExtraSlot(replacing)?.let { it + 1 })

    /**
     * Os canais no ecrã (a conta de cada um e o que ela diz do plano): 0 é o principal, 1… os extra. [except]: um
     * deles fica de fora (o que vai mudar de canal, ou passar à reserva, e larga a sua ligação).
     */
    private fun tiles(except: Int? = null): List<PlaylistContent> =
        buildList {
            if (except != 0 && playback.playing.value != null && playback.catchup.value?.recording == null) {
                content.value?.let(::add)
            }
            playback.extras.value.forEachIndexed { slot, extra ->
                if (slot + 1 != except) add(extra.content)
            }
        }

    /**
     * A conta tem uma ligação livre? Inclui as gravações a decorrer e conta uma só vez cada anel partilhado.
     */
    private fun providerRoom(playlist: Playlist, limit: Int?, exceptTile: Int?): Boolean {
        val open = tiles(exceptTile)
        val main = content.value
        val mainChannel = playback.playing.value
        val sharedUrl = if (exceptTile != 0 && playback.catchup.value == null && mainChannel != null) {
            recordings.ringUrl(main?.playlist?.id, mainChannel.key)
        } else null
        val used = open.mapIndexed { index, view ->
            val ring = sharedUrl.takeIf { index == 0 && view === main }
            ProviderConnection(view.playlist, view.account?.maxConnections, ring)
        }.toMutableList()
        for (recording in activeRecordings.value) {
            val id = recording.playlistId ?: continue
            val loaded = open.firstOrNull { it.playlist.id == id } ?: main?.takeIf { it.playlist.id == id }
            val source = loaded?.playlist ?: playlists.value.firstOrNull { it.id == id } ?: continue
            used += ProviderConnection(source, loaded?.account?.maxConnections, recording.url)
        }
        return playlist.hasProviderRoom(limit, used)
    }

    /** As listas Stalker só existem sem conta: com conta, o site expõe o portal como M3U. */
    val canAddStalker: Boolean get() = repository().supportsStalker

    val deviceMac: String get() = c.session.deviceMac

    /** O link de um canal Stalker neste momento (pede-se de cada vez que se abre, porque caduca). */
    /** O que o player pede ao portal Stalker: o link do direto, ou o da gravação de um programa (catch-up). */
    internal val stalkerLinks: StalkerLinks = PortalLinks(c.stalker)

    /** Os canais de [playlist] para escolher o segundo canal (da cache, ou descarregados). */
    suspend fun loadForSecond(playlist: Playlist): PlaylistContent = lists.loadForSecond(playlist)

    /**
     * Grupos de [content] para o segundo canal: os mesmos da lista de grupos (ordem escolhida, Favoritos, Recentes e
     * Todos conforme as definições), sem os bloqueados (aqui não se pede o PIN). Como na Apple TV.
     */
    fun groupsForSecond(content: PlaylistContent): List<Category> = catalogFor(content).groups(groupNames())

    fun channelsForSecond(content: PlaylistContent, groupId: String): List<Channel> = catalogFor(content).channelsOf(groupId)

    /** Abre um canal extra (no lugar [slot], ou num novo). */
    fun openExtra(content: PlaylistContent, channel: Channel, groupId: String, slot: Int? = null) {
        val replacing = playback.replacedExtraSlot(slot)
        if (!providerRoom(content.playlist, content.account?.maxConnections, exceptTile = replacing?.let { it + 1 })) {
            showToast(I18n.s.secondOneConnection, NoticeMark.WARNING)
            return
        }
        // Um canal com PIN: primeiro o PIN, como no principal.
        if (catalogFor(content).asksPin(channel)) {
            _channelPin.value = ChannelPin(channel, groupId, playlistId = content.playlist.id) { openExtra(content, channel, groupId, slot) }
            return
        }
        playback.openExtra(content, channel, groupId, slot)
    }

    /** ↑/↓ no canal extra [slot] (dá a volta nas pontas, como o principal). */
    fun zapExtra(slot: Int, delta: Int) = playback.zapExtra(slot, delta)

    fun closeExtra(slot: Int) = playback.closeExtra(slot)

    fun closeExtras() = playback.closeExtras { true }

    // ---- Lista de reserva ------------------------------------------------------------------------

    /** A lista de reserva de [playlistId] (Prefs.backupPlaylist), se ainda existir e não for ela própria. */
    fun backupOf(playlistId: String): Playlist? {
        val id = prefs.value.backupPlaylist[playlistId] ?: return null
        return playlists.value.firstOrNull { it.id == id && it.id != playlistId }
    }

    /**
     * Muda a reserva de [playlistId] (null = nenhuma). Os canais escolhidos à mão e o modo eram da reserva anterior:
     * saem (o modo volta ao automático).
     */
    fun setBackupPlaylist(playlistId: String, backupId: String?) {
        val p = prefs.value
        val target = backupId?.takeIf { it != playlistId }
        if (p.backupPlaylist[playlistId] == target) return
        val map = if (target == null) p.backupPlaylist - playlistId else p.backupPlaylist + (playlistId to target)
        val channels = p.backupChannels.filterKeys { !it.startsWith("$playlistId:") }
        setPrefs(mapOf(Prefs.Key.BACKUP_PLAYLIST to map, Prefs.Key.BACKUP_CHANNELS to failoverPrefs(channels), Prefs.Key.BACKUP_MODE to p.backupMode - playlistId))
        _backupCoverage.value = _backupCoverage.value - playlistId
    }

    /** Modo manual: só os canais escolhidos à mão passam para a reserva. */
    fun backupManual(playlistId: String): Boolean = prefs.value.backupMode[playlistId] == ChannelMatch.MODE_MANUAL

    fun setBackupManual(playlistId: String, manual: Boolean) {
        val current = prefs.value.backupMode
        setPref(Prefs.Key.BACKUP_MODE, if (manual) current + (playlistId to ChannelMatch.MODE_MANUAL) else current - playlistId)
    }

    /**
     * Os failovers escolhidos à mão para [channelKey] de [playlistId], pela ordem (ver Prefs.backupChannels): lista
     * vazia = "nenhum", null = automático.
     */
    fun backupChoice(playlistId: String, channelKey: String): List<String>? = prefs.value.backupChannels["$playlistId:$channelKey"]

    /** As escolhas à mão de [playlistId] (chave do canal → failovers). */
    private fun backupOverrides(playlistId: String): Map<String, List<String>> =
        prefs.value.backupChannels.filterKeys { it.startsWith("$playlistId:") }.mapKeys { it.key.removePrefix("$playlistId:") }

    /** Grava os failovers escolhidos à mão ([value] null = volta ao automático; vazia = "nenhum"). */
    fun setBackupChoice(playlistId: String, channelKey: String, value: List<String>?) {
        val current = prefs.value.backupChannels
        val key = "$playlistId:$channelKey"
        setPref(Prefs.Key.BACKUP_CHANNELS, failoverPrefs(if (value == null) current - key else current + (key to value.distinct())))
    }

    private fun failoverPrefs(map: Map<String, List<String>>): Map<String, Any> = map.mapValues { Prefs.failoverValue(it.value) }

    /** Os canais da reserva (da cache, ou descarregados como os do segundo canal), ou null se não carregarem a tempo. */
    private suspend fun backupContent(backup: Playlist): PlaylistContent? =
        withTimeoutOrNull(BACKUP_LOAD_MS) { runCatching { lists.loadForSecond(backup) }.getOrNull() }

    /** O índice da última reserva procurada (partir os nomes de milhares de canais faz-se uma vez). */
    private var backupMatcher: Pair<PlaylistContent, ChannelMatch.Matcher>? = null

    private suspend fun matcherFor(content: PlaylistContent): ChannelMatch.Matcher {
        backupMatcher?.takeIf { it.first === content }?.let { return it.second }
        val m = withContext(Dispatchers.Default) { ChannelMatch.Matcher(content.channels.map { ChannelMatch.entry(it, content) }) }
        backupMatcher = content to m
        return m
    }

    /** As listas em baixo há pouco (os canais delas vão logo à reserva). */
    /** O que se escolheu à mão em cada canal (áudio, legendas, proporção): só neste aparelho (ver ChannelMemory). */
    internal val channelMemory get() = c.channelMemory

    internal val providerOutage = ProviderOutage { android.os.SystemClock.elapsedRealtime() }

    /**
     * Os failovers do canal [channel] de [main], prontos a abrir pela ordem ([chosen]: os do painel, "experimentar
     * agora"; sem eles, os escolhidos à mão ou o automático). Os da reserva ficam de fora sem reserva, quando ela não
     * carrega, ou quando abri-la passava o limite de ligações dela (o segundo canal já está nessa conta); os da própria
     * lista, quando ela está em baixo (ver [providerOutage]: falhavam também). Vazia se não houver nenhum.
     */
    internal suspend fun backupStreams(main: PlaylistContent, channel: Channel, chosen: List<String>? = null, tile: Int = 0): List<BackupStream> {
        if (streamsDisabled) return emptyList()
        // Modo TV Pro: as outras fontes do canal, pela ordem (as das listas em baixo há pouco ficam para o fim). Com
        // [chosen] (o painel das fontes: o índice de uma), a partir dessa e depois as outras.
        main.pro?.let { pro ->
            val all = pro.resolve(channel.key)
            // Sem escolha no painel, é porque a fonte que dava falhou: se outra der no lugar dela ([proBackupPlaying]),
            // fica para o fim nas próximas vezes. Se nenhuma der (a conta toda recusa), não é culpa desta fonte.
            proPendingDemote = if (chosen == null) all.firstOrNull()?.let { (m, c) -> Triple(pro, m, c) } else null
            val start = chosen?.firstOrNull()?.toIntOrNull()?.coerceIn(0, (all.size - 1).coerceAtLeast(0))
            // Escolhida no painel: a pessoa quer essa, mesmo que tenha falhado antes (se voltar a cair, volta para o fim).
            start?.let { all.getOrNull(it) }?.let { (m, c) -> pro.promote(m, c) }
            val order = if (start == null) all.drop(1) else all.drop(start) + all.take(start)
            val (down, up) = order.partition { (m, _) -> providerOutage.isDown(m.playlist.id) }
            // O aviso diz a lista que falhou (a da primeira fonte), não "Portugal".
            val failed = all.firstOrNull()?.first?.playlist?.name ?: main.playlist.name
            return (up + down).map { (m, c) ->
                BackupStream(PlaybackRequest.of(m, ProContent.asShown(c, channel).copy(name = c.name), null, streamFormat.value, stalkerLinks).also { it.source = SourceHistory.key(m.playlist.id, c.key) }, failed, m.playlist.name)
            }
        }
        val id = main.playlist.id
        // A mesma conta do fornecedor não ajuda (e contava como outra ligação).
        val backup = backupOf(id)?.takeUnless { it.sharesConnectionsWith(main.playlist) }
        val content = backup?.let { b -> backupContent(b) ?: null.also { Log.i(TAG_BACKUP, "Reserva ${b.name}: os canais não carregaram") } }
        // Os outros canais e as gravações podem já gastar as ligações da conta da reserva.
        val busy = content != null && !providerRoom(content.playlist, content.account?.maxConnections, exceptTile = tile)
        if (busy) Log.i(TAG_BACKUP, "Reserva: a conta dela atingiu o limite de ligações")
        val matcher = content?.let { matcherFor(it) } ?: ChannelMatch.Matcher(emptyList())
        val manual = backupManual(id)
        val variants = main.variants[channel.key].orEmpty()
        val picked = chosen ?: backupChoice(id, channel.key)
        val found = ChannelMatch.failovers(ChannelMatch.entry(channel, main), matcher, picked, manual, variants) { it in main.byKey }
        // A ordem automática segue a fiabilidade de cada fonte; a que a pessoa escolheu à mão não se mexe.
        val list = if (picked == null) orderFailovers(found, main, content) else found
        val mainDown = providerOutage.isDown(id)
        // Um que peça o PIN não abre no lugar deste, também se foi escolhido à mão antes de ser bloqueado.
        val here = catalogFor(main)
        val there = catalogFor(content)
        val streams = list.mapNotNull { f ->
            val mainKey = ChannelMatch.mainKeyOf(f)
            when {
                mainKey != null -> main.byKey[mainKey]?.takeUnless { mainDown || !here.mayStandIn(it, here, channel) }?.let { c ->
                    BackupStream(PlaybackRequest.of(main, c, null, streamFormat.value, stalkerLinks), main.playlist.name, c.name, sameList = true, bad = isBadSource(main, mainKey))
                }
                content != null && !busy -> content.byKey[f]?.takeIf { here.mayStandIn(it, there, channel) }?.let { c ->
                    BackupStream(PlaybackRequest.of(content, c, null, streamFormat.value, stalkerLinks), main.playlist.name, content.playlist.name, bad = isBadSource(content, f))
                }
                else -> null
            }
        }
        val names = streams.joinToString(" | ") { if (it.sameList) "\"${it.request.channel.name}\" (${main.playlist.name})" else "\"${it.request.channel.name}\" (${it.backupName})" }
        Log.i(TAG_BACKUP, if (streams.isEmpty()) "Reserva: nenhum failover para \"${channel.name}\"${if (manual) " (manual)" else ""}" else "Reserva: \"${channel.name}\" → $names")
        return streams
    }

    private fun isBadSource(content: PlaylistContent, channelKey: String) =
        sourceHistory.history.isBad(SourceHistory.key(content.playlist.id, channelKey), System.currentTimeMillis())

    /** Os canais de uma lista na reserva: a cobertura e a lista "Canais de reserva" (cada canal e o seu estado). */
    class BackupReview(
        val main: PlaylistContent,
        val backup: PlaylistContent,
        val rows: List<ChannelMatch.ReviewRow>,
        val coverage: ChannelMatch.Coverage,
        val manual: Boolean,
        internal val overrides: Map<String, List<String>>,
    )

    /** A cobertura da reserva de cada lista (o subtítulo da linha "Lista de reserva"). */
    sealed interface BackupCoverage {
        data object Checking : BackupCoverage
        class Ready(val backupId: String, val review: BackupReview) : BackupCoverage {
            val coverage: ChannelMatch.Coverage get() = review.coverage
        }
        data object Unavailable : BackupCoverage
    }

    private val _backupCoverage = MutableStateFlow<Map<String, BackupCoverage>>(emptyMap())
    val backupCoverage: StateFlow<Map<String, BackupCoverage>> = _backupCoverage.asStateFlow()

    /**
     * Conta, por trás, como fica cada canal de [playlistId] na reserva (as listas da cache, ou descarregadas como as do
     * segundo canal). Feita uma vez por reserva, escolhas e modo: depois de uma escolha, a anterior fica à vista até a
     * nova estar pronta. Os nomes dos que faltam ou ficam em dúvida vão para o registo (só os nomes), para o relatório.
     */
    fun checkBackupCoverage(playlistId: String) {
        val backup = backupOf(playlistId) ?: return
        val overrides = backupOverrides(playlistId)
        val manual = backupManual(playlistId)
        val known = _backupCoverage.value[playlistId]
        if (known == BackupCoverage.Checking) return
        val ready = known as? BackupCoverage.Ready
        if (ready != null && ready.backupId == backup.id && ready.review.overrides == overrides && ready.review.manual == manual) return
        val main = playlists.value.firstOrNull { it.id == playlistId } ?: return
        if (ready?.backupId != backup.id) _backupCoverage.value = _backupCoverage.value + (playlistId to BackupCoverage.Checking)
        viewModelScope.launch {
            val mainContent = content.value?.takeIf { it.playlist.id == playlistId } ?: backupContent(main)
            val backupContent = backupContent(backup)
            val result = if (mainContent == null || backupContent == null) {
                BackupCoverage.Unavailable
            } else {
                val matcher = matcherFor(backupContent)
                val review = withContext(Dispatchers.Default) {
                    val entries = mainContent.channels.map { ChannelMatch.entry(it, mainContent) }
                    val rows = ChannelMatch.review(entries, matcher, overrides, manual)
                    BackupReview(mainContent, backupContent, rows, ChannelMatch.coverage(entries, matcher, overrides, manual, rows), manual, overrides)
                }
                if (ready == null) logCoverage(main.name, backup.name, review.coverage)
                BackupCoverage.Ready(backup.id, review)
            }
            _backupCoverage.value = _backupCoverage.value + (playlistId to result)
        }
    }

    private fun logCoverage(main: String, backup: String, cov: ChannelMatch.Coverage) {
        Log.i(TAG_BACKUP, "Cobertura $main → $backup: ${cov.matched}/${cov.total}, ${cov.unsure} em dúvida, ${cov.missing} sem canal")
        // Só os nomes dos canais (nunca endereços), aos bocados para o logcat não os cortar.
        for ((label, names) in listOf("Em dúvida" to cov.unsureNames, "Sem canal" to cov.missingNames)) {
            names.take(MAX_LOGGED_NAMES).chunked(40).forEach { Log.i(TAG_BACKUP, "$label: " + it.joinToString(" | ")) }
            if (names.size > MAX_LOGGED_NAMES) Log.i(TAG_BACKUP, "$label: … mais ${names.size - MAX_LOGGED_NAMES}")
        }
    }

    /**
     * O painel "Canal de reserva" de [channel] (de [mainId]): os failovers dele, o automático (ou a sugestão), os
     * parecidos na reserva e na própria lista, e a escolha à mão.
     */
    class BackupChoices(
        val mainId: String,
        val backup: Playlist,
        val content: PlaylistContent,
        /** A lista principal (para os failovers dela); null se não estiver carregada. */
        val main: PlaylistContent?,
        val auto: ChannelMatch.Result,
        val similar: List<Channel>,
        /** Os parecidos na própria lista (sem o canal). */
        val similarMain: List<Channel>,
        /** Os failovers escolhidos à mão, pela ordem: lista vazia = "nenhum", null = automático. */
        val choice: List<String>?,
        /** Modo manual: o automático é só uma sugestão. */
        val manual: Boolean,
        /** As outras variantes do canal na própria lista (ChannelMatch.MAIN_PREFIX), com "Juntar variantes": o automático tenta-as primeiro. */
        val variants: List<String> = emptyList(),
    ) {
        val autoChannel: Channel? get() = (auto as? ChannelMatch.Result.Match)?.let { content.channels.getOrNull(it.index) }

        /** O canal de um failover (da reserva, ou da própria lista com ChannelMatch.MAIN_PREFIX). */
        fun channelOf(failover: String): Channel? =
            ChannelMatch.mainKeyOf(failover).let { key -> if (key != null) main?.byKey?.get(key) else content.byKey[failover] }

        /** A lista de um failover (a própria, ou a reserva). */
        fun contentOf(failover: String): PlaylistContent? = if (ChannelMatch.mainKeyOf(failover) != null) main else content

        /** O nome da lista de um failover. */
        fun listName(failover: String): String = contentOf(failover)?.playlist?.name.orEmpty()

        /** O failover de [channel], da reserva ou ([fromMain]) da própria lista. */
        fun failoverOf(channel: Channel, fromMain: Boolean): String = if (fromMain) ChannelMatch.mainFailover(channel.key) else channel.key
    }

    /** As escolhas de [channel] da lista [mainId] (a em uso, se null). */
    suspend fun backupChoices(channel: Channel, mainId: String? = null): BackupChoices? {
        val id = mainId ?: content.value?.playlist?.id ?: return null
        val backup = backupOf(id) ?: return null
        val backupContent = backupContent(backup) ?: return null
        val mainContent = content.value?.takeIf { it.playlist.id == id }
            ?: (_backupCoverage.value[id] as? BackupCoverage.Ready)?.review?.main
        val matcher = matcherFor(backupContent)
        return withContext(Dispatchers.Default) {
            val entry = ChannelMatch.entry(channel, mainContent)
            // (O que pede o PIN não se oferece: abria por aqui sem ele. Ver ChannelCatalog.mayStandIn.)
            val closed = catalogFor(backupContent)
            val auto = matcher.find(entry.name, entry.epgId, null, entry.group).let { found ->
                val match = (found as? ChannelMatch.Result.Match)?.let { backupContent.channels.getOrNull(it.index) }
                if (match == null || catalogFor(mainContent).mayStandIn(match, closed, channel)) found else ChannelMatch.Result.Missing
            }
            val similar = matcher.ranked(channel.name, channel.epgId, BACKUP_SIMILAR).mapNotNull { backupContent.channels.getOrNull(it) }.filterNot(closed::asksPin)
            // Na própria lista: os parecidos sem o canal (o mesmo canal noutra qualidade, ou noutro grupo).
            val similarMain = mainContent?.let { m ->
                val open = open(m)
                ChannelMatch.Matcher(open.map { ChannelMatch.entry(it, m) }).ranked(channel.name, channel.epgId, BACKUP_SIMILAR + 1)
                    .mapNotNull(open::getOrNull).filter { it.key != channel.key }.take(BACKUP_SIMILAR)
            }.orEmpty()
            val variants = mainContent?.variants?.get(channel.key).orEmpty().map(ChannelMatch::mainFailover)
            BackupChoices(id, backup, backupContent, mainContent, auto, similar, similarMain, backupChoice(id, channel.key), backupManual(id), variants)
        }
    }

    /** Os canais de [content] que não pedem o PIN agora: os outros não se oferecem como reserva (abriam por aí sem ele). */
    private fun open(content: PlaylistContent?): List<Channel> {
        val catalog = catalogFor(content)
        return content?.channels.orEmpty().filterNot(catalog::asksPin)
    }

    /** Pesquisa nos canais da reserva e da própria lista (pelo nome, sem acentos nem maiúsculas): os da reserva primeiro. */
    fun searchBackup(choices: BackupChoices, query: String): List<Pair<Channel, Boolean>> {
        val q = searchKey(query.trim())
        if (q.length < 2) return emptyList()
        fun hits(c: PlaylistContent?) = open(c).asSequence().filter { q in searchKey(it.name) }
        return (hits(choices.content).map { it to false } + hits(choices.main).map { it to true }).take(MAX_SEARCH).toList()
    }

    /** Pesquisa na lista "Canais de reserva" (pelo nome do canal principal). */
    fun backupReviewMatches(name: String, query: String): Boolean {
        val q = searchKey(query.trim())
        return q.isEmpty() || q in searchKey(name)
    }

    // ---- Atualizações da app -----------------------------------------------------------------

    val appVersion: String get() = c.updater.currentVersion
    val updatesEnabled: Boolean get() = c.updater.enabled

    /** Só para testes (build debug, extra demo_update): mostra o aviso de versão nova sem a ir procurar. */
    fun showDemoUpdate(release: AppRelease) {
        _update.value = UpdateState.Available(release)
        _updateNotice.value = release
    }

    /** Vê se há versão nova. Automático: só avisa se houver; [manual]: diz também "está atualizada" ou o erro. */
    fun checkForUpdate(manual: Boolean) {
        if (!c.updater.enabled) {
            if (manual) showToast(I18n.s.updatesOnlyRelease)
            return
        }
        val state = _update.value
        if (state is UpdateState.Checking || state is UpdateState.Downloading || state is UpdateState.Ready || state is UpdateState.Installing) return
        lastUpdateCheck = System.currentTimeMillis()
        _update.value = UpdateState.Checking
        viewModelScope.launch {
            _update.value = try {
                val latest = c.updater.latest()
                if (latest != null && Updater.isNewer(latest.version, c.updater.currentVersion)) {
                    if (!manual) _updateNotice.value = latest
                    UpdateState.Available(latest)
                } else {
                    UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manual) UpdateState.Failed(e.message ?: e.javaClass.simpleName) else UpdateState.Idle
            }
        }
    }

    /**
     * Envia um relatório para a zona admin do site: o registo desta app (sem palavras-passe, utilizadores, tokens
     * nem URLs das listas) e o que a pessoa escreveu. Com conta, fica ligado a ela.
     */
    fun sendReport(message: String) {
        if (_report.value == ReportState.Sending) return
        _report.value = ReportState.Sending
        viewModelScope.launch {
            _report.value = try {
                val playlists = playlists.value
                val header = "GoatTV ${BuildConfig.VERSION_NAME} · ${BugReport.device}\n" +
                    "Account: ${if (_local.value) "no" else "yes"} · playlists: ${playlists.joinToString { it.type.kind.wireName }.ifEmpty { "none" }}" +
                    (if (c.testMode) " · test mode" else "")
                val secrets = playlists.flatMap { it.secrets() } +
                    (playlists.flatMap { listOfNotNull(it.server, it.url, it.epgUrl) } + listOfNotNull(content.value?.guideUrl)).mapNotNull(BugReport::hostOf) +
                    listOfNotNull(c.token, _email.value)
                val log = kotlinx.coroutines.withContext(Dispatchers.IO) { BugReport.collect(getApplication(), header, secrets) }
                val body = JsonObject().apply {
                    addProperty("app", "goattv")
                    addProperty("version", BuildConfig.VERSION_NAME)
                    addProperty("platform", c.platform)
                    addProperty("device", BugReport.device)
                    message.trim().take(2000).takeIf { it.isNotEmpty() }?.let { addProperty("message", it) }
                    addProperty("log", log)
                }
                val res = c.backend.sendReport(body)
                val id = res.body()?.get("id")?.takeIf { it.isJsonPrimitive }?.asString
                when {
                    res.code() == 429 -> ReportState.Failed(I18n.s.reportTooMany)
                    res.isSuccessful && id != null -> ReportState.Sent(id)
                    else -> ReportState.Failed(I18n.s.reportFailed("HTTP ${res.code()}"))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ReportState.Failed(I18n.s.reportFailed(e.message ?: e.javaClass.simpleName))
            }
        }
    }

    fun dismissUpdateNotice() {
        _updateNotice.value = null
    }

    /** Descarrega e instala a versão nova (o Android pede confirmação). [ask]: descarregada, espera que se diga outra vez que sim. */
    fun installUpdate(ask: Boolean = false) {
        val loaded = _update.value as? UpdateState.Ready
        val release = loaded?.release ?: (_update.value as? UpdateState.Available)?.release
            ?: (_update.value as? UpdateState.Failed)?.let { return checkForUpdate(manual = true) }
            ?: return
        // Da primeira vez, o Android tem de autorizar a GoatTV a instalar apps.
        if (!c.updater.canInstall()) {
            showToast(I18n.s.allowInstalls)
            c.updater.openInstallPermission()
            return
        }
        viewModelScope.launch {
            try {
                val file = loaded?.file ?: run {
                    _update.value = UpdateState.Downloading(release, 0f)
                    c.updater.download(release) { p -> _update.value = UpdateState.Downloading(release, p) }
                }
                if (loaded == null && ask) {
                    _update.value = UpdateState.Ready(release, file)
                    return@launch
                }
                _update.value = UpdateState.Installing(release, file)
                flushLastChannel()
                c.updater.install(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateFailed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Disse-se que não ao Android: fica pronta para outra vez, nas Definições, e não volta a aparecer por cima do canal. */
    private fun installCancelled() {
        val was = _update.value as? UpdateState.Installing ?: return
        _updateNotice.value = null
        _update.value = UpdateState.Ready(was.release, was.file)
    }

    /** Diz-se logo, e por extenso fica nas Definições. */
    private fun updateFailed(reason: String) {
        _update.value = UpdateState.Failed(reason)
        val text = I18n.s.updateFailed(reason)
        notify(if (reason.isBlank()) AppNotice(text, NoticeMark.WARNING, key = "update-failed") else AppNotice.of(text, reason, NoticeMark.WARNING, key = "update-failed"))
    }

    // ---- PIN das Definições ------------------------------------------------------------------

    fun settingsNeedPin(): Boolean = parental.settingsNeedPin()

    fun unlockSettings(pin: String): Boolean = parental.unlockSettings(pin)

    /** O fallback encontrou um formato que funciona: fica guardado na conta. */
    fun onFormatWorked(format: String) {
        if (content.value?.playlist?.type?.kind?.remembersFormat != true) return
        if (format != streamFormat.value) setStreamFormat(format)
    }

    private fun scheduleSaveLast(channel: Channel) {
        val playlistId = content.value?.playlist?.id ?: return
        saveLastJob?.cancel()
        pendingLast = playlistId to channel.key
        saveLastJob = viewModelScope.launch {
            delay(PlaybackState.WATCHED_MS) // só grava se ficar no canal (evita um PATCH por cada CH+)
            saveLast(watched = true)
        }
    }

    /**
     * A app vai para segundo plano: grava já o canal atual como último (para abrir onde se saiu); nos Recentes
     * só entra se já se ficou nele [PlaybackState.WATCHED_MS].
     */
    fun flushLastChannel() {
        if (pendingLast == null) return
        saveLastJob?.cancel()
        val watched = playback.watchedCurrent()
        viewModelScope.launch { saveLast(watched) }
    }

    private suspend fun saveLast(watched: Boolean) {
        val (playlistId, channelKey) = pendingLast ?: return
        pendingLast = null
        // Só quando o canal mudou neste aparelho: uma TV ligada não desfaz o que se escolheu noutro.
        val changedHere = c.session.lastPlaylist() != playlistId || c.session.lastChannel() != channelKey
        val at = if (changedHere) System.currentTimeMillis().also { c.session.saveLast(playlistId, channelKey, it) } else null
        profile.recordLast(playlistId, channelKey, at, watched, MAX_RECENTS)
        publishHome()
    }

    // ---- Definições ------------------------------------------------------------------------

    /** Definições em ecrã próprio (quando não há player, ex.: erro ao carregar). */
    fun openSettings() {
        _screen.value = Screen.Settings
        refreshConfig()
    }

    fun closeSettings() {
        settingsStartAtNewPlaylist = false
        when {
            content.value != null && playback.playing.value != null -> _screen.value = Screen.Player
            // Sem conta e sem listas (ex.: Voltar no formulário da primeira lista).
            c.token == null && playlists.value.isEmpty() -> _screen.value = Screen.Welcome
            else -> startLoading(resume = false)
        }
    }

    /** null = Auto. */
    fun setStreamFormat(format: String?) = profile.setStreamFormat(format)

    /**
     * "Terminar sessão nesta TV": avisa o servidor (que apaga este dispositivo da conta) e apaga a sessão local
     * (as listas de quando se usou sem conta ficam). Só aqui: quando a sessão acaba sozinha (401, 404) não se avisa.
     */
    fun logoutThisTv() {
        // O token antes de a sessão local ser apagada; o aviso não espera nem impede nada (ver logoutDevice).
        c.token?.takeIf { !c.testMode }?.let(c::logoutDevice)
        viewModelScope.launch { resetToActivation() }
    }

    private suspend fun resetToActivation() {
        sessionGeneration++
        c.token = null
        resetState(Reset.SESSION)
        _screen.value = Screen.Welcome
        // Pode correr dentro do loadJob (renewToken → 404), que o resetState acabou de cancelar: o disco limpa-se na mesma.
        withContext(NonCancellable) {
            c.session.clear()
            c.cache.clear() // tem credenciais das listas
            cc.slokker.itv.ui.tablet.LastPictures.clear(getApplication()) // as imagens dos canais que se viram (tablets)
        }
    }

    /** Até onde vai o [resetState]. */
    private enum class Reset {
        /** Apagou-se a última lista: a sessão e o perfil (definições, favoritos) continuam. */
        PLAYLISTS,

        /**
         * Sem conta → conta: o perfil desta TV fica no LocalStore (e em pendingLocalProfile). As preferências ficam
         * até chegarem as da conta, para o aspeto e a língua não mudarem a meio da ligação.
         */
        PROFILE,

        /** Terminou a sessão: tudo, e as preferências voltam ao padrão. */
        SESSION,
    }

    /**
     * Esquece o que está aberto e, conforme [scope], o perfil e a sessão. É o único sítio que o faz: um campo novo
     * com dados de uma lista, do perfil ou da conta junta-se aqui, na secção certa.
     */
    private fun resetState(scope: Reset) {
        // O que está aberto: canal, lista, segundo canal (as listas dele têm credenciais), guias e logótipos.
        cancelBackgroundJobs()
        pendingLast = null
        playback.reset()
        lists.close()
        guide.reset()
        viewModelScope.launch { c.home.clear() }
        if (scope == Reset.PLAYLISTS) return

        // O perfil: listas, favoritos, recentes, definições (e a cópia do servidor), desbloqueios e verificações.
        _local.value = false
        profile.reset()
        parental.reset()
        refreshes.clear()
        if (scope == Reset.PROFILE) return

        // A sessão.
        userId = null
        _email.value = null
        _deviceName.value = null
        pendingLocalProfile = null
        profile.resetPrefs()
    }

    private fun cancelBackgroundJobs() {
        loadJob?.cancel()
        lists.cancelJobs()
        saveLastJob?.cancel()
    }

    // ---- Avisos e gravação na conta --------------------------------------------------------

    /** Um aviso curto, na ilha. */
    fun notify(notice: AppNotice) {
        _notices.trySend(notice)
    }

    /** Uma frase. */
    fun showToast(message: String, mark: NoticeMark = NoticeMark.INFO) = notify(AppNotice(message, mark))

    /** "A lista X não responde. A dar da Y." */
    fun showSourceNotice(message: String) = notify(AppNotice(message, NoticeMark.SOURCE, playback.playing.value, key = "source"))

    /** Modo de teste ou sem vídeo: os players não abrem streams (ver AppContainer.streamsDisabled). */
    val streamsDisabled: Boolean get() = c.streamsDisabled
    val noVideo: Boolean get() = c.noVideo

    private companion object {
        const val TAG = "GoatTV"
        /** Ao fim disto sem a app à vista, o que se desbloqueou volta a pedir o PIN. */
        const val RELOCK_MS = 10 * 60_000L
        /** Sem nada por que esperar (sem sessão, a arrancar): volta a ver de tanto em tanto. */
        const val LIVE_IDLE_MS = 5_000L

        /** O registo da lista de reserva (vai no relatório: só nomes de canais e de listas). */
        const val TAG_BACKUP = "GoatTV.Backup"
        const val BACKUP_LOAD_MS = 20_000L
        const val BACKUP_SIMILAR = 8
        const val MAX_LOGGED_NAMES = 400
        const val UPDATE_FIRST_CHECK_MS = 20_000L
        const val UPDATE_INTERVAL_MS = 12 * 3600_000L
        /** Canais na linha da GoatTV no ecrã inicial. */
        const val HOME_ITEMS = 10
        /** Os programas seguintes que vão para o "A seguir" (o GoatLauncher mostra até três, mesmo depois de o atual acabar). */
        const val HOME_UPCOMING = 4
        const val MAX_RECENTS = 20
        /** No Sports Hub, quantos canais de reserva se tentam a seguir ao primeiro. */
        const val MAX_SPORTS_TRIES = 4
        const val MAX_SEARCH = 40
        private val ACCENTS = Regex("\\p{Mn}+")

        /** De quanto em quanto tempo ver se a lista ou o guia já passaram do intervalo. */
        const val REFRESH_TICK_MS = 10 * 60_000L

        /** Id de uma lista desta TV (sem conta). */
        fun newLocalId(): String = "local" + java.util.UUID.randomUUID().toString().replace("-", "").take(16)
    }
}
