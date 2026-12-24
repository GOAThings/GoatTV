package cc.slokker.itv.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.ItvApp
import cc.slokker.itv.R
import cc.slokker.itv.desktop.ui.CAPTION_HEIGHT
import cc.slokker.itv.desktop.ui.desktopText
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.Screen
import cc.slokker.itv.ui.activation.ActivationScreen
import cc.slokker.itv.ui.common.LocalChannelLogos
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandButton
import cc.slokker.itv.ui.island.IslandCard
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.island.part
import cc.slokker.itv.ui.loading.GoatLoading
import cc.slokker.itv.ui.loading.LoadingScreen
import cc.slokker.itv.ui.mobile.MobileFavoritePicker
import cc.slokker.itv.ui.mobile.MobileLoadError
import cc.slokker.itv.ui.mobile.MobileMain
import cc.slokker.itv.ui.mobile.MobileMenu
import cc.slokker.itv.ui.mobile.MobileUpdateNotice
import cc.slokker.itv.ui.mobile.PinDialog
import cc.slokker.itv.ui.mobile.PlaylistFormPage
import cc.slokker.itv.ui.mobile.TouchIsland
import cc.slokker.itv.ui.player.Lasting
import cc.slokker.itv.ui.tablet.Backdrop
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.PadButton
import cc.slokker.itv.ui.tablet.TabletWelcome
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.LocalAccent
import cc.slokker.itv.ui.theme.LocalOutlineBrush
import cc.slokker.itv.ui.theme.LocalPanelStyle
import cc.slokker.itv.ui.theme.LocalRail
import cc.slokker.itv.ui.theme.Looks
import cc.slokker.itv.ui.theme.outlineBrush
import cc.slokker.itv.ui.theme.railFor

/** Os ecrãs da app, os mesmos dos tablets (no Android, ver ItvRoot em MainActivity). [stage]: este computador mostra vídeo. [small]: na janela pequena. */
@Composable
internal fun AppScreens(vm: AppViewModel, stage: Boolean, small: Boolean) {
    val screen by vm.screen.collectAsStateWithLifecycle()

    val playlists by vm.playlists.collectAsStateWithLifecycle()
    val strings by vm.strings.collectAsStateWithLifecycle()
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val channelLogos by vm.channelLogos.collectAsStateWithLifecycle()
    val local by vm.local.collectAsStateWithLifecycle()
    val api = remember { vm.getApplication<ItvApp>().container.backend }

    // As cores escolhidas; enquanto as definições não chegam, ficam as da última vez (ver Looks.load). (O ecrã lê-se aqui, e não
    // só no SideEffect: é isso que o faz voltar a correr quando elas chegam.)
    val colours = prefs.appColors.takeIf { screen != Screen.Starting }
    SideEffect { colours?.let(Looks::use) }
    // Todos os avisos são da ilha, em cima ao meio.
    val islandScope = rememberCoroutineScope()
    val island = remember { IslandHost(islandScope) }
    LaunchedEffect(island) { vm.notices.collect { island.say(it.part()) } }
    LaunchedEffect(stage) { if (!stage) vm.showToast("This PC cannot show video (no Direct3D 11)", NoticeMark.WARNING) }
    // As mudanças da conta (feitas no site ou noutra TV) chegam enquanto a app está aberta.
    LifecycleStartEffect(vm) {
        vm.onAppStart()
        vm.refreshConfig()
        vm.startLiveConfig()
        onStopOrDispose { vm.stopLiveConfig() }
    }
    CompositionLocalProvider(
        LocalStrings provides strings,
        LocalAccent provides Looks.accent(prefs.accent),
        LocalOutlineBrush provides outlineBrush(prefs.outlineColor, Looks.accent(prefs.accent)),
        LocalRail provides railFor(prefs),
        LocalPanelStyle provides prefs.panelLook,
        LocalChannelLogos provides channelLogos,
        LocalTablet provides true,
        LocalIsland provides island,
        LocalLayoutDirection provides if (strings.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr,
    ) {
        Box(Modifier.fillMaxSize()) {
            Backdrop(vm)
            // Terminar sessão nos ecrãs de erro: com PIN, pede-o primeiro.
            var logoutPin by remember { mutableStateOf(false) }
            val logout = { if (vm.logoutNeedsPin()) logoutPin = true else vm.logoutThisTv() }
            // O logo do carregamento apaga a luz antes de o ecrã seguinte se montar (ver GoatLoading).
            var shown by remember { mutableStateOf(screen) }
            val leaving = screen != shown && shown.loading() && !screen.loading()
            SideEffect { if (!leaving) shown = screen }
            val calmed = { shown = vm.screen.value }
            when (val s = if (leaving) shown else screen) {
                Screen.Starting -> GoatLoading("", leaving = leaving, onCalm = calmed)
                Screen.Welcome -> TabletWelcome(onAccount = vm::chooseAccount, onLocal = vm::chooseLocal)
                Screen.Activation -> ActivationScreen(
                    api, backLabel = if (local) strings.backKeyName else strings.useWithoutAccount, onBack = vm::leaveActivation, onApproved = vm::onActivated, phone = true,
                )
                is Screen.Loading -> if (s.error != null) {
                    MobileLoadError(
                        s.error, onRetry = vm::retry, onSettings = vm::openSettings.takeIf { playlists.isNotEmpty() }, onLogout = logout.takeIf { !local },
                        onAddPlaylist = vm::openAddPlaylist.takeIf { !local && playlists.isEmpty() },
                    )
                } else {
                    LoadingScreen(
                        state = s, canOpenSettings = playlists.isNotEmpty(), onRetry = vm::retry, onSettings = vm::openSettings, onLogout = logout.takeIf { !local },
                        onAddPlaylist = null, leaving = leaving, onCalm = calmed, covered = false, tv = false,
                    )
                }
                Screen.Player -> MobileMain(vm)
                Screen.Settings -> if (playlists.isEmpty()) {
                    PlaylistFormPage(vm, onDone = vm::closeSettings)
                } else {
                    Box(Modifier.fillMaxSize().padding(top = CAPTION_HEIGHT).tabletColumn(680.dp)) { MobileMenu(vm) }
                }
            }
            if (logoutPin && screen is Screen.Loading) {
                PinDialog(strings.enterPin, onClose = { logoutPin = false }, rejected = vm::pinRejected) { pin ->
                    vm.checkPin(pin).also {
                        if (it) {
                            logoutPin = false
                            vm.logoutThisTv()
                        }
                    }
                }
            }
            MobileUpdateNotice(vm)
            MobileFavoritePicker(vm)
            CrashNotice(vm, asks = Crashes.ask && screen != Screen.Starting && screen !is Screen.Loading)
            // (Na janela pequena não cabe nada.)
            LaunchedEffect(small) { island.hush(small) }
            TouchIsland(island, logos = prefs.showLogos)
        }
    }
}

/** A app fechou-se sozinha da última vez: mandar o relatório? */
@Composable
private fun CrashNotice(vm: AppViewModel, asks: Boolean) {
    val s = LocalStrings.current
    val title = desktopText(R.string.closed_unexpectedly)
    val text = desktopText(R.string.closed_unexpectedly_sub)
    val later = desktopText(R.string.not_now)
    val part = remember(asks, s, title, text, later) {
        if (!asks) return@remember null
        val buttons = listOf(
            IslandButton(s.sendReport) {
                Crashes.done()
                vm.sendReport("App closed unexpectedly (sent from the prompt at launch)")
            },
            IslandButton(later) { Crashes.done() },
        )
        IslandPart("crash", title, icon = ItvIcons.Report, card = IslandCard(text, buttons = buttons, onBack = { Crashes.done() }))
    }
    Lasting(LocalIsland.current ?: return, "crash", part, IslandKind.CARD)
}

/** O "A iniciar" e o "A carregar" sem erro mostram o mesmo logo a mexer-se. */
private fun Screen.loading(): Boolean = this == Screen.Starting || this is Screen.Loading && error == null
