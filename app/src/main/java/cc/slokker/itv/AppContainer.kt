package cc.slokker.itv

import android.content.Context
import android.os.SystemClock
import android.util.Log
import cc.slokker.itv.data.CacheStore
import cc.slokker.itv.data.EarlyList
import cc.slokker.itv.data.Calm
import cc.slokker.itv.data.SentIndexes
import cc.slokker.itv.data.EpgRepository
import cc.slokker.itv.data.HomeScreen
import cc.slokker.itv.data.LiveWait
import cc.slokker.itv.data.LocalStore
import cc.slokker.itv.data.Playlist
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.data.PlaylistType
import cc.slokker.itv.data.ChannelMemoryStore
import cc.slokker.itv.data.ProHealthStore
import cc.slokker.itv.data.SourceHistoryStore
import cc.slokker.itv.data.SessionStore
import cc.slokker.itv.data.SourceException
import cc.slokker.itv.data.Updater
import cc.slokker.itv.data.api.BACKEND_URL
import cc.slokker.itv.data.api.BackendApi
import cc.slokker.itv.data.epg.AccountGuideSource
import cc.slokker.itv.data.epg.XmltvSource
import cc.slokker.itv.data.m3u.M3uSource
import cc.slokker.itv.data.stalker.StalkerSource
import cc.slokker.itv.data.xtream.XtreamSource
import cc.slokker.itv.recording.RecordingManager
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.create
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Alguns servidores IPTV bloqueiam o User-Agent por defeito do OkHttp/ExoPlayer. */
const val IPTV_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

/** O logout no servidor é só um aviso: não vale a pena esperar mais do que isto. */
private const val LOGOUT_TIMEOUT_MS = 5_000L

private const val TAG = "GoatTV"

/** O que uma conta só de leitura ([AppContainer.readOnly]) ainda pede sem ser a ler. */
private val WRITES_ALLOWED = listOf("/api/devices/start", "/api/devices/poll", "/auth-refresh")

/** Dependências da app (injeção manual). */
class AppContainer(context: Context) {

    val gson = Gson()
    val session = SessionStore(context)
    val home = HomeScreen(context)
    val cache = CacheStore(context, gson)
    val local = LocalStore(context, gson)
    val proHealth = ProHealthStore(context)
    val channelMemory = ChannelMemoryStore(context)
    val sourceHistory = SourceHistoryStore(context)

    /** O índice de canais que esta TV já mandou à conta, por lista. */
    val sentIndexes = SentIndexes(context)

    /**
     * Modo de teste (só em debug, `adb shell am start ... --ez test_mode true`):
     * não abre streams nem grava nada na conta, para testar num emulador sem afetar a TV.
     */
    @Volatile
    var testMode = false

    /** Só em debug: a conta lê-se e os canais dão, mas nada do que se faz aqui se grava nela (as TVs ficam como estão). */
    @Volatile
    var readOnly = false

    /** Só em debug (`--el sports_now <ms>`): a hora do Sports Hub, para testar com um guia antigo do emulador. */
    @Volatile
    var debugNow = 0L

    /** Token atual em memória; o interceptor junta-o a cada pedido ao backend. */
    @Volatile
    var token: String? = null

    private val _sessionEnded = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Emite quando o backend responde 401 (ex.: "Terminar sessão em todas as TVs" no site). */
    val sessionEnded: SharedFlow<Unit> = _sessionEnded

    /** `goattv/<versão> (<plataforma>)`, por exemplo `goattv/0.8.8 (android-tv)`. */
    val platform = when (android.os.Build.MANUFACTURER.lowercase()) {
        "amazon" -> "fire-tv"
        "windows" -> "windows"
        else -> "android-tv"
    }
    private val goatClient = "goattv/${BuildConfig.VERSION_NAME} ($platform)"

    private val backendHttp = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            // A conta só de leitura: nem um pedido que mude alguma coisa nela (só renovar o token e ligar o aparelho).
            if (readOnly && chain.request().method != "GET" && WRITES_ALLOWED.none { it in chain.request().url.encodedPath }) throw IOException("Read-only account")
            // Um pedido que já traz o seu token (o logout) fica com ele, e o 401 dele não termina a sessão atual.
            val current = token.takeIf { chain.request().header("Authorization") == null }
            // Sem "Bearer": o backend espera o token tal como está. O X-Goat-Client diz ao site a app, a versão e o
            // tipo de TV (aparece em Dispositivos).
            val builder = chain.request().newBuilder().header("X-Goat-Client", goatClient)
            if (current != null) builder.header("Authorization", current)
            val response = chain.proceed(builder.build())
            if (response.code == 401 && current != null) _sessionEnded.tryEmit(Unit)
            response
        }
        .build()

    val backend: BackendApi = Retrofit.Builder()
        .baseUrl(BACKEND_URL)
        .client(backendHttp)
        // Com os null: o settings_merge apaga chaves mandando null (ex.: repor a ordem de um grupo), e o Gson
        // por defeito tira-os do pedido (o servidor recebia {} e não apagava nada; visto na SHIELD).
        .addConverterFactory(GsonConverterFactory.create(GsonBuilder().serializeNulls().create()))
        .build()
        .create()

    /** A mesma API para a espera longa por mudanças na conta (o servidor segura o pedido até 55 s; ver LiveWait). */
    val backendWait: BackendApi = Retrofit.Builder()
        .baseUrl(BACKEND_URL)
        .client(backendHttp.newBuilder().readTimeout(LiveWait.READ_TIMEOUT_MS, TimeUnit.MILLISECONDS).build())
        .addConverterFactory(GsonConverterFactory.create())
        .build()
        .create()

    /** Pedidos que não são de nenhum ecrã nem da sessão atual (sobrevivem ao fim da sessão e ao ViewModel). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Avisa o servidor que esta TV terminou a sessão ([token]: o que ela tinha, lido antes de o apagar).
     * Sem esperar e sem repetir: qualquer resposta ou erro (sem rede, 404 num servidor antigo) é ignorado,
     * porque a sessão local termina na mesma.
     */
    fun logoutDevice(token: String) {
        appScope.launch {
            try {
                withTimeoutOrNull(LOGOUT_TIMEOUT_MS) { backend.deviceLogout(token) }
            } catch (e: Exception) {
                // Ignorado (ver acima).
            }
        }
    }

    /** Testes no emulador: abre a lista a sério, mas sem iniciar o vídeo nem a abertura. */
    @Volatile
    var noVideo = false

    /**
     * Nenhum player abre streams (TV, segundo canal e telemóvel): no modo de teste e sem vídeo. O modo de teste só
     * trava o OkHttp, e os streams vão pelo DefaultHttpDataSource do Media3.
     */
    val streamsDisabled: Boolean get() = testMode || noVideo

    /** Uma lista que demora a chegar abre-se com os primeiros canais (ver EarlyList). Para já, só no computador. */
    var opensEarly = false

    /** User-Agent para os servidores IPTV (o das definições, ou o predefinido). Escrito na thread principal, lido nas do OkHttp. */
    @Volatile
    var userAgent: String = IPTV_USER_AGENT

    /** Cliente para servidores IPTV (listas, EPG, logos). */
    val iptvHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            // Modo de teste: nenhum pedido aos servidores IPTV (listas, EPG, logos), para não gastar o fornecedor.
            if (testMode) throw IOException("Test mode: no IPTV requests")
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }
        .build()

    /** Cliente sem nada à mistura (nem token, nem User-Agent IPTV): atualizações da app no GitHub. */
    private val plainHttp: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    val updater = Updater(context, plainHttp, gson)

    val xtream = XtreamSource(iptvHttp)
    private val m3u = M3uSource(iptvHttp)
    val stalker = StalkerSource(iptvHttp)
    val epg = EpgRepository(xtream, stalker, XmltvSource(iptvHttp), AccountGuideSource(backend), cache)

    /** As gravações (do processo, não do ecrã: continuam com a app em segundo plano). */
    val recordings = RecordingManager(context)
    val recordingResume = cc.slokker.itv.data.recording.RecordingResume(context)

    /** O registo diz quanto demorou ou porque falhou, sem endereços nem nomes: sem isto um relatório não explica nada. */
    suspend fun loadPlaylist(playlist: Playlist): PlaylistContent = loadPlaylist(playlist, null)

    /** [early]: abre a lista com os primeiros canais, se os outros demorarem (ver EarlyList). */
    suspend fun loadPlaylist(playlist: Playlist, early: EarlyList?): PlaylistContent {
        val started = SystemClock.elapsedRealtime()
        fun ms() = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "Lista: a pedir (${playlist.type.name.lowercase()})")
        return try {
            fetchPlaylist(playlist, early).also { Log.i(TAG, "Lista: ${it.channels.size} canais em ${ms()} ms") }
        } catch (e: CancellationException) {
            Log.i(TAG, "Lista: cancelada ao fim de ${ms()} ms")
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Lista: falhou ao fim de ${ms()} ms: ${(e as? SourceException)?.reason ?: e.rootName()}")
            throw e
        }
    }

    /** O tipo do erro de origem (a mensagem pode trazer o endereço do servidor). */
    private fun Throwable.rootName(): String = generateSequence(this) { it.cause }.take(5).last().javaClass.name

    private suspend fun fetchPlaylist(playlist: Playlist, early: EarlyList?): PlaylistContent = try {
        // Fora da thread principal também o que vem depois da rede: montar uma lista de dezenas de milhares de canais.
        Calm.io {
            when (playlist.type) {
                PlaylistType.XTREAM -> xtream.load(playlist, early)
                PlaylistType.M3U -> m3u.load(playlist, early)
                PlaylistType.STALKER -> stalker.load(playlist, early)
            }
        }
    } finally {
        // As ligações que ficavam abertas à espera (keep-alive) contam no limite de ligações de muitos fornecedores:
        // com várias listas do mesmo servidor (Modo TV Pro), o canal era cortado ao fim de um segundo.
        // Fora da thread principal: fechar uma ligação https ainda escreve na rede (o aviso de fecho do TLS), e na thread
        // principal o Android não deixa; o erro trocava a lista já lida por "erro inesperado". NonCancellable: fecha mesmo
        // se o pedido foi cancelado.
        withContext(NonCancellable + Dispatchers.IO) { iptvHttp.connectionPool.evictAll() }
    }
}
