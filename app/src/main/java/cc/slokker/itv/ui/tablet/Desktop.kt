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
import cc.slokker.itv.ui.settings.Setting
import cc.slokker.itv.ui.state.PlaybackState

/**
 * O que uma janela de computador tem a mais do que um tablet: o rato, a faixa de cima com os botões da janela e o volume. Os
 * ecrãs são os mesmos; onde o desenho muda, perguntam por isto. Só o Windows o dá (ver desktop/); no Android é sempre null.
 */
internal interface Desktop {
    /** A altura da faixa de cima (a procura, os botões da janela), em dp. */
    val bar: Float

    /** Onde se carregou com o botão direito do rato (píxeis da janela); null se o último clique foi outro. */
    val menuAt: IntOffset?

    /** Um cartão ao pé do sítio onde se carregou por último, no lugar das folhas que nos tablets sobem do fundo. */
    fun card(): Modifier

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

    /** As teclas do canal em grande que só fazem sentido num computador (o volume, os saltos). */
    @Composable
    fun Keys(playback: MobilePlayback, seek: PlayerSeek, state: StageState)

    /** O balão do programa por baixo do rato no guia ([spot]): o que é, e o que se pode fazer com ele. */
    @Composable
    fun GuideBalloon(vm: AppViewModel, hover: GuideHover, spot: GuideSpot, now: LongState, actions: GuideActions)

    /** Uma fila que passa para o lado: a roda do rato, que só anda para cima e para baixo, também a leva. */
    fun across(state: ScrollableState): Modifier

    /** Se [setting] quer dizer alguma coisa num computador. */
    fun shows(setting: Setting): Boolean

    /** As linhas a mais das Definições → Aspeto. */
    @Composable
    fun AppearanceRows(pick: (Picking) -> Unit)

    /** A barra de deslizar, à direita de uma lista comprida. */
    @Composable
    fun ScrollBar(scope: BoxScope, state: ScrollableState)
}

internal val LocalDesktop = staticCompositionLocalOf<Desktop?> { null }
