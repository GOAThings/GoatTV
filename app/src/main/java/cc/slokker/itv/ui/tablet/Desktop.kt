package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.Indication
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LongState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.CornerSet
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.settings.PhonePage
import cc.slokker.itv.ui.settings.PhoneSection
import cc.slokker.itv.ui.settings.Setting

/**
 * O que uma janela de computador tem a mais do que um tablet: o rato, a faixa de cima com os botões da janela e o volume. Os
 * ecrãs e o desenho são os mesmos; só o que é do rato ou da janela pergunta por isto. No Android é sempre null.
 */
internal interface Desktop {
    /** Abriu-se sozinha com o Windows: fica no início, sem dar nada. */
    val startsQuiet: Boolean

    /** A altura da faixa de cima (a procura, os botões da janela), em dp. */
    val bar: Float

    /** A altura dos botões da janela, no canto de cima. */
    val caption: Dp

    /** Anda-se pelo teclado: só então se vê onde está o foco. */
    val keyboard: Boolean

    /** Como se vê o que está por baixo do rato: numa página, e por cima de uma imagem (onde tudo é branco). */
    val onPage: Indication
    val onPicture: Indication

    /** Onde se carregou com o botão direito do rato (píxeis da janela); null se o último clique foi outro. */
    val menuAt: IntOffset?

    /** Quantos menus em balão estão abertos: enquanto houver um, as teclas são dele. */
    var menus: Int

    /** Quantas coisas tapam a janela (menus, cartões, janelas ao meio): enquanto houver uma, não se arrasta a janela pela faixa de cima. */
    var covers: Int

    /** Isto carrega-se, mesmo estando na faixa de cima, por onde se arrasta a janela. */
    @Composable
    fun control(): Modifier

    /** Um cartão ao pé do sítio onde se carregou por último, com os cantos da zona dele, no lugar das folhas que nos tablets sobem do fundo. */
    fun card(corners: CornerSet): Modifier

    /** Pediu-se a procura pelo teclado: abre a página dela, se a de agora não a tiver na faixa de cima. */
    var onSearch: () -> Unit

    /** A procura, na faixa de cima. Escrever nela ([onText]) abre a página dos resultados; o Esc sai dela ([onLeave]). */
    @Composable
    fun Search(text: String, onText: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier)

    /** Parado em cima de [content], o rato mostra o que faz ([title]). */
    @Composable
    fun Tip(title: String, content: @Composable () -> Unit)

    /** O cartão maior de uma página de canais. */
    fun hover(): CardHover

    /** O volume da app, no fim da barra do HUD, e a largura dele. */
    val volumeWidth: Dp

    @Composable
    fun Volume(onTouch: () -> Unit)

    /** O volume a mudar com os botões escondidos (a roda do rato, o teclado). */
    @Composable
    fun VolumeNotice(modifier: Modifier, shown: Boolean)

    /** O que está por cima do vídeo na janela pequena, com o rato em cima dela. */
    @Composable
    fun Pip(vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState)

    /** O rato por cima do vídeo: mexê-lo mostra os botões, a roda muda o volume e, em ecrã inteiro, o ponteiro some-se com eles. */
    @Composable
    fun stage(state: StageState, full: Boolean, live: Boolean): Modifier

    /** As teclas do canal em grande que só fazem sentido num computador (o volume, os saltos, o número do canal…). [full]: enche o ecrã. */
    @Composable
    fun Keys(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, state: StageState, actions: StageActions, full: Boolean)

    /** O balão do programa por baixo do rato no guia ([spot]): o que é, e o que se pode fazer com ele. */
    @Composable
    fun GuideBalloon(vm: AppViewModel, hover: GuideHover, spot: GuideSpot, now: LongState, actions: GuideActions)

    /** Uma fila que passa para o lado: a roda do rato, que só anda para cima e para baixo, também a leva. */
    fun across(state: ScrollableState): Modifier

    /** O que dá no lugar de [channel] quando ele não abre (os canais de reserva, ou as fontes do Modo TV Pro). */
    @Composable
    fun Backup(vm: AppViewModel, channel: Channel, playback: MobilePlayback, onClose: () -> Unit)

    /** As linhas a mais do menu de um canal (o botão direito): o que na TV está nas Definições e no HUD. [onGuideOf]: escolher o guia ou (true) o logótipo dele. */
    @Composable
    fun ChannelRows(vm: AppViewModel, channel: Channel, onGuideOf: (logo: Boolean) -> Unit, onClose: () -> Unit)

    /** As linhas a mais do menu dos três pontos do canal a dar. */
    @Composable
    fun MoreRows(vm: AppViewModel, channel: Channel, playback: MobilePlayback, onClose: () -> Unit)

    /** O canal não abriu: o botão que leva aos de reserva. */
    @Composable
    fun FailedButton(channel: Channel, button: @Composable (title: String, onClick: () -> Unit) -> Unit)

    /** O que abre por cima de tudo (ver DesktopLayer). */
    @Composable
    fun Layer(vm: AppViewModel, playback: MobilePlayback, watching: Boolean, onAddPlaylist: () -> Unit)

    /** Se [setting] quer dizer alguma coisa num computador. */
    fun shows(setting: Setting): Boolean

    /** Se a explicação de [setting] também é verdade num computador. */
    fun explains(setting: Setting): Boolean

    /** As linhas a mais no fim de [section] da página [page] das Definições: o que nos tablets não existe e na TV está noutra página. */
    @Composable
    fun SectionRows(page: PhonePage, section: PhoneSection, vm: AppViewModel, pick: (Picking) -> Unit)

    /** As linhas a mais das Definições → Aspeto. */
    @Composable
    fun AppearanceRows(pick: (Picking) -> Unit)

    /** A barra de deslizar, à direita de uma lista comprida. */
    @Composable
    fun ScrollBar(scope: BoxScope, state: ScrollableState)
}

/** Com o rato parado em cima de um canal abre-se um cartão maior, com o que se pode fazer com ele. */
internal interface CardHover {
    /** O cartão de [channel]; carregar no maior faz [onOpen]. [group]: o grupo por onde se anda nele. */
    fun on(channel: Channel, group: () -> String, onOpen: () -> Unit): Modifier

    fun close()

    /** O maior, por cima da página. [moved]: muda quando ela desliza por baixo do rato, e ele fecha-se. */
    @Composable
    fun Card(vm: AppViewModel, playlist: String, rows: RowState, menu: ChannelMenu, moved: () -> Any)
}

internal val LocalDesktop = staticCompositionLocalOf<Desktop?> { null }

/** Isto tapa a janela enquanto está à vista (ver [Desktop.covers]). */
@Composable
internal fun CoversWindow() {
    val desktop = LocalDesktop.current ?: return
    DisposableEffect(desktop) {
        desktop.covers++
        onDispose { desktop.covers-- }
    }
}

/** Um botão que pode ficar na faixa de cima da janela (ver [Desktop.control]). */
@Composable
internal fun Modifier.onWindowTop(): Modifier = LocalDesktop.current?.let { then(it.control()) } ?: this
