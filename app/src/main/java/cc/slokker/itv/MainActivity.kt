package cc.slokker.itv

import cc.slokker.itv.ui.player.IslandKeys
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import cc.slokker.itv.ui.lists.ListStyles
import cc.slokker.itv.ui.lists.ListSwitches
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandLayer
import cc.slokker.itv.ui.island.LocalIsland
import androidx.compose.runtime.rememberCoroutineScope
import android.app.PictureInPictureParams
import android.content.res.Configuration
import android.os.Build
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.annotation.RequiresApi
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.Accent
import androidx.compose.runtime.CompositionLocalProvider
import cc.slokker.itv.ui.i18n.LocalStrings
import android.content.Intent
import androidx.lifecycle.lifecycleScope
import cc.slokker.itv.data.PlaylistForm
import cc.slokker.itv.data.PlaylistType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.activity.ComponentActivity
import android.os.Bundle
import androidx.activity.viewModels
import cc.slokker.itv.data.HomeScreen
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.CrashNotice
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.Screen
import cc.slokker.itv.ui.activation.ActivationScreen
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.common.semanticsOnlyForScreenReaders
import cc.slokker.itv.ui.theme.outlineBrush
import cc.slokker.itv.ui.theme.LocalOutlineBrush
import cc.slokker.itv.ui.common.onBackKey
import cc.slokker.itv.ui.loading.LoadingScreen
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import cc.slokker.itv.ui.loading.GoatIntro
import cc.slokker.itv.ui.loading.GoatLoading
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.opening.OpeningTimeline
import cc.slokker.itv.ui.loading.IntroCover
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.loading.OpeningGate
import cc.slokker.itv.ui.loading.OpeningMirror
import cc.slokker.itv.ui.loading.OpeningPhoto
import cc.slokker.itv.ui.loading.photograph
import cc.slokker.itv.ui.loading.StillOpening
import cc.slokker.itv.ui.loading.TvOpening
import cc.slokker.itv.ui.loading.awaitSmooth
import cc.slokker.itv.ui.loading.SurfaceIntro
import cc.slokker.itv.ui.loading.introHasSurface
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import cc.slokker.itv.ui.player.PlayerScreen
import cc.slokker.itv.ui.settings.SettingsScreen
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.TabletWelcome
import cc.slokker.itv.ui.tablet.rememberIsTablet
import cc.slokker.itv.ui.tablet.tabletColumn
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.ColorDrawable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import cc.slokker.itv.ui.lists.MotionTime
import cc.slokker.itv.ui.lists.follow
import cc.slokker.itv.ui.lists.rememberIslandTiles
import cc.slokker.itv.ui.mobile.MobileLoadError
import cc.slokker.itv.ui.mobile.MobileMain
import cc.slokker.itv.ui.mobile.MobileMenu
import cc.slokker.itv.ui.mobile.MobileUpdateNotice
import cc.slokker.itv.ui.mobile.MobileWelcome
import cc.slokker.itv.ui.mobile.PlaylistFormPage
import cc.slokker.itv.ui.mobile.TouchIsland
import cc.slokker.itv.ui.tablet.Backdrop
import cc.slokker.itv.ui.welcome.WelcomeScreen
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.ItvTheme
import cc.slokker.itv.ui.theme.Looks

class MainActivity : AppCompatActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Testes: os cantos do leitor, ou do leitor e do resto (ex.: --es corners round,ours), sem compilar outra vez.
        if (BuildConfig.DEBUG) intent.getStringExtra("corners")?.let(ItvShapes::forTests)
        measured(intent)
        if (BuildConfig.DEBUG && intent.getBooleanExtra("test_mode", false)) {
            (application as ItvApp).container.testMode = true
        }
        if (BuildConfig.DEBUG) {
            intent.getLongExtra("sports_now", 0L).takeIf { it > 0 }?.let { (application as ItvApp).container.debugNow = it }
        }
        if (BuildConfig.DEBUG && intent.getBooleanExtra("no_video", false)) {
            (application as ItvApp).container.noVideo = true
        }
        // Testes no emulador: entra logo com uma lista de demonstração, sem conta.
        if (BuildConfig.DEBUG && savedInstanceState == null) {
            // Uma definição de texto para testar (ex.: --es demo_pref buffer=large).
            // Grava-se depois de o perfil carregar (senão o que vem do disco apagava-a).
            intent.getStringExtra("demo_pref")?.split("=", limit = 2)?.takeIf { it.size == 2 }?.let { (k, v) ->
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(4_000)
                    vm.setPref(k, v.toBooleanStrictOrNull() ?: v)
                }
            }
            // O aviso de versão nova (ex.: --es demo_update 0.16.0), para ver o cartão sem publicar nada; com --es demo_update_url descarrega.
            intent.getStringExtra("demo_update")?.let { version ->
                lifecycleScope.launch {
                    kotlinx.coroutines.delay(8_000)
                    vm.showDemoUpdate(
                        cc.slokker.itv.data.AppRelease(
                            version,
                            "- New Shadow panel style, with a white selector option\n- Settings open on the left\n- Playlists switch from the groups column",
                            apkUrl = intent.getStringExtra("demo_update_url").orEmpty(),
                            size = 0,
                        ),
                    )
                }
            }
            // Uma TV para o "Enviar para a TV" sem mDNS (ex.: --es demo_tv 10.0.2.2): aparece na folha como encontrada.
            intent.getStringExtra("demo_tv")?.takeIf { cc.slokker.itv.data.LanRequest.isIpHost(it) && ':' !in it }?.let { cc.slokker.itv.data.TvFinder.demoHost = it }
            intent.getStringExtra("demo_m3u")?.let { url ->
                lifecycleScope.launch { vm.savePlaylist(null, PlaylistForm(type = PlaylistType.M3U, name = intent.getStringExtra("demo_name") ?: "Demo", url = url)) }
            }
        }
        // O GoatRemote no telemóvel vê os canais e escolhe um através do estado desta atividade.
        PhoneChannels.attach(vm)
        // Aberta a partir do ecrã inicial (um canal da linha da GoatTV ou do "A seguir").
        if (savedInstanceState == null) openLink(intent)
        setContent {
            // Telemóveis e tablets têm interface de toque; as TVs (leanback) a do comando.
            val phone = remember { BuildConfig.DEBUG && intent.getBooleanExtra("phone_ui", false) || !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
            val tablet = phone && rememberIsTablet()
            // Num ecrã grande escolhem-se as cores da app, e por omissão seguem o modo do sistema (ver Looks); num dobrável, também
            // depois de o fechar. Nas TVs e nos telemóveis são fixas.
            val light = !isSystemInDarkTheme()
            remember(tablet) { if (tablet) Looks.load(getSharedPreferences("window", MODE_PRIVATE), light) }
            SideEffect { if (Looks.on) Looks.system(light) }
            ItvTheme(Looks.on) { ItvRoot(phone, tablet) }
        }
    }

    // Os comandos do utilizador contam para o "Ainda estás a ver?" (ver AppViewModel.noteInput). Com o aviso à vista, a tecla
    // ou o toque só servem para o fechar: não passam à app (nem o seu levantar).
    private val swallowedKeys = HashSet<Int>()
    private var swallowingTouch = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) ListSwitches.note { "key ${event.keyCode} ${event.eventTime}" }
        if (event.action == KeyEvent.ACTION_UP && swallowedKeys.remove(event.keyCode)) return true
        if (vm.noteInput()) {
            swallowedKeys += event.keyCode
            return true
        }
        // O resto das repetições da tecla que fechou o aviso.
        if (event.keyCode in swallowedKeys) return true
        // Uma tecla salta a abertura, inteira (também o largar), para não fazer nada no ecrã de baixo. Aqui e não no Compose:
        // enquanto o ecrã se monta nada tem foco, e lá as teclas perdiam-se. O volume é da TV.
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || event.keyCode == KeyEvent.KEYCODE_VOLUME_MUTE
        if (event.action == KeyEvent.ACTION_DOWN && !volume && OpeningGate.onKey?.invoke() == true) {
            swallowedKeys += event.keyCode
            return true
        }
        if (onKeyboard?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    /** Um teclado ligado a um tablet com o canal em grande (ver TabletKeys), antes de o ecrã ver a tecla; null no resto da app. */
    internal var onKeyboard: ((KeyEvent) -> Boolean)? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) swallowingTouch = vm.noteInput()
        val swallow = swallowingTouch
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowingTouch = false
        return if (swallow) true else super.dispatchTouchEvent(event)
    }

    override fun onStart() {
        // (Antes de o leitor voltar a ligar: o canal que estava a dar pode ter voltado a pedir o PIN.)
        vm.cameBack()
        super.onStart()
    }

    override fun onResume() {
        super.onResume()
        // (A velocidade das animações muda-se nas definições do Android, e ao voltar de lá já conta.)
        MotionTime.follow(this)
        PhoneChannels.resumed = true
        cc.slokker.itv.data.ReminderAlarm.appVisible = true
    }

    override fun onPause() {
        super.onPause()
        PhoneChannels.resumed = false
        cc.slokker.itv.data.ReminderAlarm.appVisible = false
        vm.refreshHome()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Ao rodar/recriar, o ViewModel fica para a atividade nova; ao fechar a app, sai.
        if (!isChangingConfigurations) PhoneChannels.detach(vm)
    }

    /** A autorização das notificações chegou com uma gravação a decorrer: a notificação dela aparece já. */
    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) (application as ItvApp).container.recordings.refreshNotification()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openLink(intent)
        measured(intent)
        // Testes: um aviso qualquer com a app já aberta (ex.: --es demo_notice "Uma frase comprida").
        if (BuildConfig.DEBUG) intent.getStringExtra("demo_notice")?.let { vm.showToast(it, NoticeMark.WARNING) }
    }

    /**
     * Para medir na TV, nas versões de teste (também nas otimizadas, nunca na pública): que lista usar, sem mexer nas Definições, e as partes dela a tirar
     * (ex.: --es list_parts list:island,noshadow,nofade).
     */
    private fun measured(intent: Intent) {
        if (BuildConfig.LIST_PARTS) intent.getStringExtra("list_parts")?.let(ListSwitches::forTests)
    }

    /** Está na janela pequena: só se mostra o vídeo. */
    var inPip by mutableStateOf(false)
        private set
    private var pipOnLeave = false

    val pipSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    /** O telemóvel diz se, ao sair da app, o vídeo passa para a janela pequena. */
    fun setPipOnLeave(enabled: Boolean) {
        pipOnLeave = enabled
        if (pipSupported) setPictureInPictureParams(pipParams(enabled))
    }

    fun enterPip() {
        if (pipSupported) enterPictureInPictureMode(pipParams(pipOnLeave))
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun pipParams(auto: Boolean): PictureInPictureParams =
        PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(auto)
        }.build()

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // A partir do Android 12 o sistema entra sozinho.
        if (pipOnLeave && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (inPip && !isInPictureInPictureMode) pipEndedAt = android.os.SystemClock.elapsedRealtime()
        inPip = isInPictureInPictureMode
    }

    /** Quando saiu da janela pequena (elapsedRealtime; 0 = nunca). */
    private var pipEndedAt = 0L

    /**
     * Está na janela pequena, ou acabou de sair dela: a app a parar agora é a janela pequena a fechar (fechá-la pára o
     * canal, mesmo com "Ouvir em segundo plano"; a janela pequena ganha).
     */
    val pipClosing: Boolean
        get() = inPip || android.os.SystemClock.elapsedRealtime() - pipEndedAt < 1_500

    private fun openLink(intent: Intent?) {
        // Pela voz: "Ok Google, põe a RTP 1 na GoatTV" (sem nome, só abre a app).
        if (intent?.action == android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) {
            intent.getStringExtra(android.app.SearchManager.QUERY)?.takeIf { it.isNotBlank() }?.let { vm.playByVoice(it) }
            return
        }
        HomeScreen.parseLink(intent?.data)?.let { (playlist, channel) -> vm.openLink(playlist, channel) }
    }
}

/** Com a app clara ([light]), o relógio e as barras do Android ficam escuros; a abertura é sempre escura. */
@Composable
private fun SystemBars(activity: ComponentActivity?, light: Boolean) {
    val back = Looks.now.background
    LaunchedEffect(back) {
        val window = activity?.window ?: return@LaunchedEffect
        window.setBackgroundDrawable(ColorDrawable(back.toArgb()))
        // Por trás das barras vê-se a app (a partir do Android 15 já é sempre assim).
        @Suppress("DEPRECATION")
        window.statusBarColor = AndroidColor.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = AndroidColor.TRANSPARENT
    }
    LaunchedEffect(light) {
        val window = activity?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = light
            isAppearanceLightNavigationBars = light
        }
    }
}

@Composable
private fun ItvRoot(phone: Boolean, tablet: Boolean, vm: AppViewModel = viewModel()) {
    val screen by vm.screen.collectAsStateWithLifecycle()

    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val strings by vm.strings.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val channelLogos by vm.channelLogos.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val api = (LocalContext.current.applicationContext as ItvApp).container.backend
    val activity = LocalContext.current as? ComponentActivity
    val looks = Looks.on
    // As cores escolhidas; enquanto as definições não chegam, ficam as da última vez. (O ecrã lê-se aqui, e não só no SideEffect:
    // é isso que o faz voltar a correr quando elas chegam.)
    val colours = prefs.appColors.takeIf { looks && screen != Screen.Starting }
    SideEffect { colours?.let(Looks::use) }
    val accent = if (looks) Looks.accent(prefs.accent) else Accent.byId(prefs.accent)
    // Todos os avisos são da ilha, em cima ao meio.
    val islandScope = rememberCoroutineScope()
    val island = remember { IslandHost(islandScope) }
    LaunchedEffect(island) { vm.notices.collect { island.say(it) } }

    // Ao voltar à app, apanha listas/favoritos alterados no site ou noutra TV.
    LifecycleStartEffect(vm) {
        vm.onAppStart()
        vm.refreshConfig()
        // E enquanto a app está à frente, as mudanças da conta chegam logo (ver AppViewModel.startLiveConfig).
        vm.startLiveConfig()
        onStopOrDispose { vm.stopLiveConfig() }
    }

    // Escala da interface (Definições → Aspeto): muda o tamanho de tudo, como se o ecrã tivesse outra densidade.
    val baseDensity = LocalDensity.current
    val scaled = remember(baseDensity, prefs.uiScale) {
        Density(baseDensity.density * (if (phone) 100 else prefs.uiScale) / 100f, baseDensity.fontScale)
    }
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalAccent provides accent,
        LocalOutlineBrush provides outlineBrush(prefs.outlineColor, accent),
        cc.slokker.itv.ui.theme.LocalRail provides cc.slokker.itv.ui.theme.railFor(prefs),
        // O Modo TV Pro segue o tema escolhido, como as listas normais.
        cc.slokker.itv.ui.theme.LocalPanelStyle provides prefs.panelLook,
        LocalDensity provides scaled,
        LocalChannelLogos provides channelLogos,
        LocalTablet provides tablet,
        LocalIsland provides island,
    ) {
    // A abertura passa uma vez por arranque (sobrevive a rodar/recriar a atividade); qualquer tecla salta-a.
    // Na TV há várias à escolha (Definições → Aspeto); no telemóvel é a original.
    val context = LocalContext.current
    val style = remember {
        val chosen = if (phone) Prefs.Openings.ORIGINAL else OpeningChoice.read(context)
        // A TV antiga só existe numa camada própria (Android 8).
        if (!introHasSurface && chosen in listOf(Prefs.Openings.OLD_TV, Prefs.Openings.OLD_TV_SILENT)) Prefs.Openings.DOORS else chosen
    }
    val original = style == Prefs.Openings.ORIGINAL
    val still = remember { !original && OpeningChoice.reduceMotion(context) }
    val shown = Prefs.Openings.shown(prefs.opening, prefs.afrMode)
    LaunchedEffect(shown, screen) { if (!phone && screen != Screen.Starting) OpeningChoice.remember(context, shown) }
    var introDone by rememberSaveable { mutableStateOf(vm.noVideo || style == Prefs.Openings.OFF) }
    if (looks) SystemBars(activity, light = Looks.now.light && introDone)
    /** As que abrem para o canal (ver TvOpening); null na original, sem abertura ou com as animações desligadas. */
    val opening = remember { if (introDone || original || still) null else OpeningTimeline(style).apply { veiled = true } }
    /** A TV antiga com som: o do canal só entra com a imagem. */
    val openingSound = remember { (opening != null && style == Prefs.Openings.OLD_TV && introHasSurface).also { if (it) OpeningGate.hold() } }
    /** O canal a mexer-se dentro da abertura: o leitor desenha nela até ela acabar. */
    val openingMirror = remember {
        if (opening == null || !OpeningMirror.supported(context) || OpeningChoice.mirrorFailed(context)) null else OpeningMirror().also {
            OpeningGate.mirror = it
            OpeningGate.mirrorFailed = { OpeningChoice.rememberMirrorFailed(context.applicationContext) }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            OpeningGate.mirror = null
            openingMirror?.close()
        }
    }
    // Da primeira vez nesta box, confirma-se que o canal chegou mesmo ao ecrã (também se uma tecla saltou a abertura): há
    // descodificadores que dizem que sim e não mostram nada.
    if (openingMirror != null) LaunchedEffect(Unit) {
        if (OpeningChoice.mirrorProven(context)) return@LaunchedEffect
        while (openingMirror.landedAt == 0L) delay(200)
        if (!openingMirror.used) return@LaunchedEffect
        repeat(3) {
            delay(400)
            if (OpeningGate.onScreen?.invoke() ?: return@LaunchedEffect) {
                OpeningChoice.rememberMirrorProven(context)
                return@LaunchedEffect
            }
        }
        android.util.Log.w("GoatTV", "opening: the channel never reached the screen, opening the decoder again")
        OpeningGate.mirrorFailed()
        OpeningGate.lost = true
    }
    var openingGone by remember { mutableStateOf(opening == null) }
    var openingSkipped by remember { mutableStateOf(false) }
    val openingPhoto = remember { mutableStateOf<OpeningPhoto?>(null) }
    if (opening != null && !openingGone) {
        val picture by OpeningGate.picture.collectAsStateWithLifecycle()
        val pin by OpeningGate.pin.collectAsStateWithLifecycle()
        val channel = screen == Screen.Player && picture
        // Com a imagem no ecrã, espera-se que a app deixe de engasgar: a saída apanhava o fim disso.
        LaunchedEffect(channel) {
            if (channel) {
                awaitSmooth(600_000_000L)
                while (!opening.wantsPhoto) withFrameNanos { }
                openingPhoto.value = photograph(activity)
                opening.photo = openingPhoto.value != null
            }
            opening.ready = channel
        }
        // Lido aqui, e não só dentro do SideEffect: é isso que o faz voltar a correr quando muda.
        val blocked = pin
        SideEffect {
            opening.player = screen == Screen.Player
            opening.nothing = blocked || when (val s = screen) {
                Screen.Welcome, Screen.Activation, Screen.Settings -> true
                is Screen.Loading -> s.error != null
                else -> false
            }
        }
    }
    // Na TV a abertura tem camada e thread suas (ver IntroSurface): o ecrã de baixo monta-se logo.
    val ownSurface = opening != null || !phone && original && introHasSurface
    // Construir o player a meio da abertura fazia-a parar. A abertura espera no preto que o ecrã de baixo se construa
    // (ver GoatIntro); se outro ecrã chegar já com o logo a mexer-se, só se constrói quando ele ficar parado.
    /** O ecrã de baixo quando o logo começou a mexer-se (null: ainda não começou). */
    var introFrom by remember { mutableStateOf<Screen?>(null) }
    var introStill by remember { mutableStateOf(false) }
    // Até o logo parar, o que está por baixo não se renova (ver IntroCover); depois prepara-se para a saída.
    SideEffect { IntroCover.covering = !introDone && !introStill }
    // O Auto frame rate espera que ela pare: a TV a mudar de modo fica preta uns segundos.
    SideEffect { OpeningGate.moving.value = !phone && if (opening != null) !openingGone else !introDone && !introStill }
    val skipOpening by rememberUpdatedState {
        // A mostrar já o canal, só por arrumar: a tecla é para ele.
        val covered = !introDone && openingMirror?.shownAt.let { it == null || it == 0L }
        introDone = true
        // O logo já no canto: a tecla é para o canal, e ele sai da frente.
        if (covered || !openingGone) openingSkipped = true
        covered
    }
    DisposableEffect(Unit) {
        OpeningGate.onKey = { skipOpening() }
        onDispose {
            OpeningGate.onKey = null
            OpeningGate.moving.value = false
        }
    }
    // Na TV, as teclas do que a ilha tem aberto (o PIN, o canal que não abre) são dele, seja qual for o ecrã por baixo.
    val islandKeys = remember(island) { IslandKeys(island) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        Modifier
            .fillMaxSize()
            .semanticsOnlyForScreenReaders()
            .onPreviewKeyEvent { !phone && islandKeys.onPanel(it, rtl) }
            .background(ItvColors.Background),
    ) {
        if (looks) Backdrop(vm)
        // Terminar sessão nos ecrãs de erro: com PIN, pede-o primeiro.
        var logoutPin by remember { mutableStateOf(false) }
        val logout = { if (vm.logoutNeedsPin()) logoutPin = true else vm.logoutThisTv() }
        // Debaixo da abertura, o logo do carregamento não se desenha (é igual ao fim dela; aparece quando o logo pára).
        val showScreen = introDone || ownSurface || introStill || (!screen.animatedLoading() && (introFrom == null || introFrom == screen))
        // Mas constrói-se já, escondido: construí-lo só quando o logo pára custava um frame nesse momento.
        val coveredLoading = screen.animatedLoading() && (!showScreen || ownSurface && !introDone && !introStill)
        // O ecrã de carregamento anima sempre (a luz e a linha): o frame longo de construir o ecrã seguinte parava-o a
        // meio. Ao sair dele, a luz e a linha apagam-se primeiro (ver GoatLoading) e o seguinte constrói-se com o logo
        // parado. (Com a abertura à vista, é ela que decide; ver acima.)
        var shown by remember { mutableStateOf(screen) }
        val leavingLoading = introDone && screen != shown && shown.animatedLoading() && !screen.animatedLoading()
        SideEffect { if (!leavingLoading) shown = screen }
        val calmed = { shown = vm.screen.value }
        if (showScreen || coveredLoading) when (val s = if (leavingLoading) shown else screen) {
            // O mesmo logo da abertura e do carregamento, parado: a abertura acaba exatamente aqui.
            Screen.Starting -> GoatLoading("", leaving = leavingLoading, onCalm = calmed, covered = coveredLoading, tv = !original)
            Screen.Welcome -> when {
                tablet -> TabletWelcome(onAccount = vm::chooseAccount, onLocal = vm::chooseLocal)
                phone -> MobileWelcome(onAccount = vm::chooseAccount, onLocal = vm::chooseLocal)
                else -> WelcomeScreen(onAccount = vm::chooseAccount, onLocal = vm::chooseLocal)
            }
            Screen.Activation -> ActivationScreen(
                api,
                backLabel = if (local) strings.backKeyName else strings.useWithoutAccount,
                onBack = vm::leaveActivation,
                onApproved = vm::onActivated,
                phone = phone,
            )
            is Screen.Loading -> if (phone && s.error != null) {
                MobileLoadError(
                    s.error,
                    onRetry = vm::retry,
                    onSettings = vm::openSettings.takeIf { playlists.isNotEmpty() },
                    onLogout = logout.takeIf { !local },
                    onAddPlaylist = vm::openAddPlaylist.takeIf { !local && playlists.isEmpty() },
                )
            } else LoadingScreen(
                state = s,
                canOpenSettings = playlists.isNotEmpty(),
                onRetry = vm::retry,
                onSettings = vm::openSettings,
                // Sem conta não há sessão a terminar: as listas corrigem-se nas Definições.
                onLogout = logout.takeIf { !local },
                onAddPlaylist = vm::openAddPlaylist.takeIf { !local && playlists.isEmpty() && s.error != null },
                leaving = leavingLoading,
                onCalm = calmed,
                covered = coveredLoading,
                tv = !original,
            )
            Screen.Player -> if (phone) MobileMain(vm) else PlayerScreen(vm)
            Screen.Settings -> when {
                !phone -> SettingsScreen(vm)
                playlists.isEmpty() -> PlaylistFormPage(vm, onDone = vm::closeSettings)
                else -> Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().tabletColumn(680.dp)) { MobileMenu(vm) }
            }
        }
        if (logoutPin && screen is Screen.Loading) {
            if (phone) {
                cc.slokker.itv.ui.mobile.PinDialog(strings.enterPin, onClose = { logoutPin = false }, rejected = vm::pinRejected) { pin ->
                    vm.checkPin(pin).also { if (it) { logoutPin = false; vm.logoutThisTv() } }
                }
            } else {
                var error by remember { mutableStateOf<String?>(null) }
                Box(Modifier.fillMaxSize().onBackKey { logoutPin = false; true }, contentAlignment = Alignment.Center) {
                    cc.slokker.itv.ui.player.PinDialog(strings.enterPin, error, onDone = { pin ->
                        if (vm.checkPin(pin)) {
                            logoutPin = false
                            vm.logoutThisTv()
                        } else {
                            error = vm.pinRejected(strings.wrongPinRetry)
                        }
                    })
                }
            }
        }
        // Abertura: uma vez por arranque, por cima de tudo (o que está por baixo vai carregando). Acaba com o logo
        // parado no sítio do ecrã de carregamento, por isso, se ainda estiver a carregar, a passagem não se nota.
        if (opening != null) {
            if (!openingGone) TvOpening(
                opening,
                photo = { openingPhoto.value },
                mirror = openingMirror,
                sound = openingSound,
                skipped = openingSkipped,
                onOpening = { introStill = true },
                onLanded = { introDone = true },
                onDone = {
                    introDone = true
                    openingGone = true
                    openingPhoto.value = null
                    OpeningGate.mirror = null
                    openingMirror?.close()
                },
            )
        } else AnimatedVisibility(visible = !introDone, enter = EnterTransition.None, exit = fadeOut(tween(450))) {
            if (still) StillOpening { introDone = true } else if (ownSurface) SurfaceIntro(leaving = introDone, onStill = { introStill = true }, onDone = { introDone = true }) else GoatIntro(
                onDone = { introDone = true },
                ready = { vm.screen.value != Screen.Starting },
                onStart = { introFrom = vm.screen.value },
                onStill = { introStill = true },
            )
        }
        // (Na TV, a versão nova é com o player: mantém-se OK carregado para a instalar.)
        if (phone) MobileUpdateNotice(vm)
        // (Na TV também é com o player, que tem as teclas da ilha.)
        if (phone && screen != Screen.Starting && screen !is Screen.Loading) CrashNotice(vm)
        // Várias listas de favoritos: a estrela pergunta para que lista vai o canal. (Num telemóvel saem da própria estrela, ver StarMenu.)
        if (!phone) cc.slokker.itv.ui.player.FavoritePickerDialog(vm)
        // Nunca por cima da abertura, nem do logo enquanto se carrega (os avisos esperam), nem na janela pequena do sistema.
        val covered = screen.animatedLoading() || (if (opening != null) !openingGone else !introDone) || (activity as? MainActivity)?.inPip == true
        LaunchedEffect(covered) { island.hush(covered) }
        // (Com uma das listas novas, os canais têm na ilha o mosaico delas.)
        if (phone) TouchIsland(island, logos = prefs.showLogos)
        else IslandLayer(island, logos = prefs.showLogos, tiles = if (ListStyles.of(prefs) == Prefs.ListStyles.CLASSIC) null else rememberIslandTiles())
    }
    }
}

/** O logo animado do carregamento (o "A iniciar" e o "A carregar" sem erro): ver GoatLoading. */
private fun Screen.animatedLoading(): Boolean = this == Screen.Starting || this is Screen.Loading && error == null
