package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.tablet.ON_PLATE
import cc.slokker.itv.ui.tablet.PadLogo
import cc.slokker.itv.ui.tablet.PadText
import cc.slokker.itv.ui.theme.GoatPalette

/** Os cantos do canal em pequeno, e quanto se levanta da página. */
internal object MiniSizes {
    val Round = 16.dp
    val Lift = 18.dp
}

/** O escuro em cima, para a pausa e o X se verem em qualquer imagem. */
private val Shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.5f to Color.Transparent)

/**
 * O que está por cima do canal em pequeno (a imagem é de [PhoneStage], por trás disto): a pausa e o X. Tocar abre-o em grande; levá-lo para outro canto é do
 * dedo da página toda ([pulls]).
 */
@Composable
internal fun MiniControls(vm: AppViewModel, playback: MobilePlayback, onOpen: () -> Unit, onClose: () -> Unit) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    val shown = playback.shown
    val edge = RoundedCornerShape(MiniSizes.Round)
    // Uma rádio não tem imagem: o logótipo e o nome dela.
    Box(Modifier.fillMaxSize().then(if (playback.radio) Modifier.background(Color.Black) else Modifier).clickable(onClick = onOpen).semantics { contentDescription = shown.channel.name }) {
        if (playback.radio) Column(Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 10.dp), Arrangement.spacedBy(3.dp), Alignment.CenterHorizontally) {
            PadLogo(shown.channel, 84.dp, 40.dp, ink = ON_PLATE)
            PadText(shown.channel.name, 13f, weight = FontWeight.Bold, color = Color.White)
        }
        Box(Modifier.fillMaxSize().background(Shade).border(1.dp, Color.White.copy(alpha = 0.14f), edge))
        when {
            playback.failure != null -> Icon(ItvIcons.Warning, null, tint = GoatPalette.Warning, modifier = Modifier.align(Alignment.Center).size(28.dp))
            !playback.ready || playback.freeze != null -> Spinner(Modifier.align(Alignment.Center))
        }
        MiniButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, if (playback.playing) s.pauseLive else s.resume.replaceFirstChar(Char::uppercase), Modifier.align(Alignment.TopStart)) { playback.pauseOrResume(catchup) }
        MiniButton(ItvIcons.Close, s.close, Modifier.align(Alignment.TopEnd), onClose)
    }
}

@Composable
private fun MiniButton(icon: ImageVector, title: String, modifier: Modifier, onClick: () -> Unit) =
    Icon(icon, title, tint = Color.White, modifier = modifier.size(46.dp).clip(CircleShape).clickable(onClick = onClick).padding(12.dp))
