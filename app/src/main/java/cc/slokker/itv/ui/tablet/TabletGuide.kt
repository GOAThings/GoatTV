package cc.slokker.itv.ui.tablet

import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel

/** A altura da barra do programa tocado, em baixo no guia: o mini-leitor sobe outro tanto. */
internal val GUIDE_BAR_HEIGHT = 148.dp

/**
 * O guia em grelha: os canais à esquerda, as horas em cima, e desliza para todos os lados (PadGuide no iPad).
 * [current]: o canal a dar. [narrow]: o tablet ao alto. [bottomSpace]: o que o mini-leitor tapa em baixo.
 * [onBar]: a barra do programa tocado abriu ou fechou. [onEpg]: o guia de um canal só (manter o dedo no canal).
 */
@Composable
internal fun TabletGuide(vm: AppViewModel, current: Channel, narrow: Boolean, bottomSpace: Dp, onBar: (Boolean) -> Unit, onEpg: (Channel) -> Unit) {
}
