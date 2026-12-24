package cc.slokker.itv.ui.tablet

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cc.slokker.itv.data.Prefs.AppColors
import cc.slokker.itv.ui.theme.ChannelLook
import cc.slokker.itv.ui.theme.Looks
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.morph.backstage
import cc.slokker.itv.ui.morph.cover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** O que está por trás de todas as páginas: a cor do fundo, o degradê do azul ou, nas cores do canal, a imagem dele desfocada. */
@Composable
internal fun Backdrop(vm: AppViewModel) {
    val look = Looks.now
    val channel = Looks.chosen == AppColors.CHANNEL
    if (channel) FollowChannel(vm)
    Canvas(Modifier.fillMaxSize().backstage()) {
        val wash = look.wash
        if (wash == null) cover(look.background) else {
            drawRect(Brush.linearGradient(0f to wash[0], 0.45f to wash[1], 1f to wash[2], start = Offset.Zero, end = Offset(size.width * 0.55f, size.height)))
        }
    }
    if (channel) {
        Crossfade(Looks.picture, animationSpec = tween(900)) { picture ->
            if (picture != null) {
                Canvas(Modifier.fillMaxSize()) {
                    drawImage(picture, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), filterQuality = FilterQuality.High)
                }
            }
        }
    }
}

/** As cores do canal a dar (ou do último): a imagem que se guarda dele muda-as, e mudar de canal também. */
@Composable
internal fun FollowChannel(vm: AppViewModel) {
    val context = LocalContext.current
    val channel by vm.playing.collectAsStateWithLifecycle()
    val content by vm.content.collectAsStateWithLifecycle()
    val version by LastPictures.version.collectAsStateWithLifecycle()
    LaunchedEffect(content?.playlist?.id, channel?.key, version) {
        val playlist = content?.playlist?.id ?: return@LaunchedEffect
        val image = channel?.let { LastPictures.load(context, playlist, it) }
        val made = image?.let { withContext(Dispatchers.Default) { ChannelLook.of(it) } }
        // Um canal ainda sem imagem fica com as cores do anterior: um instante de preto entre dois parecia um erro.
        if (made != null) Looks.channel(made.first, made.second)
    }
}
