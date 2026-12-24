package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LongState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.PlaylistContent
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.Picking
import cc.slokker.itv.ui.mobile.PlayerSeek
import cc.slokker.itv.ui.mobile.RowState
import cc.slokker.itv.ui.settings.PhonePage
import cc.slokker.itv.ui.settings.PhoneSection
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.state.PlaybackState

/**
 * O que uma janela de computador tem a mais do que um tablet: o rato, a faixa de cima com os botões da janela e o volume. Os
 * ecrãs são os mesmos; onde o desenho muda, perguntam por isto. Só o Windows o dá (ver desktop/); no Android é sempre null.
 */
internal interface Desktop {
    /** Abriu-se sozinha com o Windows: fica no início, sem dar nada. */
    val startsQuiet: Boolean

    /** A altura da faixa de cima (a procura, os botões da janela), em dp. */
    val bar: Float

    /** Onde se carregou com o botão direito do rato (píxeis da janela); null se o último clique foi outro. */
    val menuAt: IntOffset?

    /** Um cartão ao pé do sítio onde se carregou por último, no lugar das folhas que nos tablets sobem do fundo. */
    fun card(): Modifier

    /** Pediu-se a procura pelo teclado: abre a página dela, se a de agora não a tiver na faixa de cima. */
    var onSearch: () -> Unit

    /** A procura, na faixa de cima. Escrever nela ([onText]) abre a página dos resultados; o Esc sai dela ([onLeave]). */
    @Composable
    fun Search(text: String, onText: (String) -> Unit, onLeave: () -> Unit, modifier: Modifier)

    /** Os botões por cima do vídeo: com um rato cabem todos numa linha em baixo, com o volume. */
    @Composable
    fun Controls(
        vm: AppViewModel, data: PlaylistContent?, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, extras: List<PlaybackState.SecondView>, heard: Int?, big: Boolean,
        full: Boolean, state: StageState, actions: StageActions,
    )

    /** O que está por cima do vídeo na janela pequena, com o rato em cima dela. */
    @Composable
    fun Pip(vm: AppViewModel, channel: Channel, playback: MobilePlayback, state: StageState)

    /** O rato por cima do vídeo: mexê-lo mostra os botões, a roda muda o volume e, em ecrã inteiro, o ponteiro some-se com eles. */
    @Composable
    fun stage(state: StageState, full: Boolean, live: Boolean): Modifier

    /** As teclas do canal em grande que só fazem sentido num computador (o volume, os saltos, o número do canal…). [full]: enche o ecrã. */
    @Composable
    fun Keys(vm: AppViewModel, channel: Channel, playback: MobilePlayback, seek: PlayerSeek, state: StageState, actions: StageActions, full: Boolean)

    /** O cimo do guia: o grupo, os dias e uma linha de 24 horas que se arrasta. */
    @Composable
    fun GuideHead(tabs: List<GuideTab>, shown: String, scroll: GuideScroll, now: LongState, onRefresh: () -> Unit, onTab: (GuideTab) -> Unit, onGo: (Long) -> Unit)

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

    /** Um canal na lista ao lado da imagem. */
    @Composable
    fun ChannelLine(vm: AppViewModel, channel: Channel, on: Boolean, rows: RowState, menu: ChannelMenu, group: () -> String, onClick: () -> Unit)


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

    /** O princípio das Definições → Aspeto: as cores da app. */
    @Composable
    fun AppearanceTop(vm: AppViewModel)

    /** As linhas a mais das Definições → Aspeto. */
    @Composable
    fun AppearanceRows(pick: (Picking) -> Unit)

    /** A barra de deslizar, à direita de uma lista comprida. */
    @Composable
    fun ScrollBar(scope: BoxScope, state: ScrollableState)
}

internal val LocalDesktop = staticCompositionLocalOf<Desktop?> { null }
