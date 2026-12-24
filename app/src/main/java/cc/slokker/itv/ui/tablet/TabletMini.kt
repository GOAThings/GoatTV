package cc.slokker.itv.ui.tablet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.mobile.Corners
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.mobile.Spinner
import cc.slokker.itv.ui.mobile.pauseOrResume
import cc.slokker.itv.ui.player.engine.ChannelPlayback
import cc.slokker.itv.ui.theme.GoatPalette
import cc.slokker.itv.ui.theme.ItvColors

/** O escuro em cima e em baixo, para o X, o nome e a pausa se verem em qualquer imagem. */
private val MiniShade = Brush.verticalGradient(
    0f to Color.Black.copy(alpha = 0.35f), 0.35f to Color.Transparent, 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.78f),
)

/**
 * O que está por cima do mini-leitor: o canal que se ouve ([extra], ou o principal), o programa, a pausa e o X, que fecha
 * tudo. Tocar abre o canal em grande; arrastar muda-o de canto. [target]: o sítio dele na janela, em píxeis.
 */
@Composable
internal fun MiniOverlay(
    vm: AppViewModel, channel: Channel, playback: MobilePlayback, extra: Channel?, core: ChannelPlayback?, target: Rect, state: StageState, actions: StageActions,
) {
    val s = LocalStrings.current
    val catchup by vm.catchup.collectAsStateWithLifecycle()
    // Pelas de agora: refazer os gestos a meio (o programa mudou, a barra do guia abriu) largava-o fora do sítio.
    val act by rememberUpdatedState(actions)
    val place by rememberUpdatedState(target)
    // O canal abriu-se em grande a meio do gesto (um lembrete, o teclado): o que o dedo levou desfaz-se.
    DisposableEffect(state) { onDispose { if (state.drag != Offset.Zero) state.drop() } }
    Box(
        Modifier.fillMaxSize().onWindowTop().background(MiniShade)
            .pointerInput(Unit) { detectTapGestures { act.onOpen() } }
            .pointerInput(Unit) {
                val speed = VelocityTracker()
                detectDragGestures(
                    onDragStart = { speed.resetTracking() },
                    onDragCancel = state::drop,
                    onDragEnd = {
                        // O embalo do dedo conta: atirado para um lado, vai para o canto de lá.
                        val v = speed.calculateVelocity()
                        val end = place.center + state.drag + Offset(v.x, v.y) * THROW_SECONDS
                        state.drop()
                        act.onDropped(end)
                    },
                ) { change, amount ->
                    change.consume()
                    state.drag += amount
                    speed.addPosition(change.uptimeMillis, state.drag)
                }
            },
    ) {
        val failed = if (extra == null) playback.failure != null else core?.failure != null
        val opening = if (extra == null) !playback.ready || playback.freeze != null else core?.ready != true
        when {
            failed -> Icon(ItvIcons.Warning, null, tint = GoatPalette.Warning, modifier = Modifier.align(Alignment.Center).size(28.dp))
            opening -> Spinner(Modifier.align(Alignment.Center))
        }
        MiniButton(ItvIcons.Close, s.close, 17, Modifier.align(Alignment.TopEnd), actions.onStop)
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                PadText(extra?.name ?: channel.name, 14f, weight = FontWeight.Bold, color = Color.White)
                if (extra == null) playback.programme?.let { PadText(it, 12f, color = ItvColors.OnPictureDim) }
            }
            if (extra == null) MiniButton(if (playback.playing) ItvIcons.Pause else ItvIcons.Play, if (playback.playing) s.pause else s.resume, 19) { playback.pauseOrResume(catchup) }
        }
    }
}

/** Um botão do mini-leitor: o círculo é pequeno, mas o toque apanha-se à volta dele. */
@Composable
private fun MiniButton(icon: ImageVector, title: String, size: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.size(46.dp).clip(CircleShape).clickable(onClick = onClick).semantics { contentDescription = title }, contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Color.White, modifier = Modifier.size(size.dp))
        }
    }
}

/** A sombra do mini-leitor, de uma forma à parte por trás dele: a do vídeo refazia-se a cada imagem. */
@Composable
internal fun MiniShadow(motion: StageMotion) {
    Spacer(
        Modifier.fillMaxSize()
            .graphicsLayer {
                shape = StageShape(motion.now(STAGE), motion.corner)
                shadowElevation = 18.dp.toPx() * (motion.corner / Corners.player.mini.toPx())
            }
            .drawBehind {
                val at = motion.now(STAGE)
                drawRoundRect(Color.Black, at.topLeft, at.size, CornerRadius(motion.corner))
            },
    )
}

/** O fio claro à volta do mini-leitor, que o separa de uma página escura. */
@Composable
internal fun MiniEdge(motion: StageMotion) {
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val line = 1.dp.toPx()
            val at = motion.now(STAGE).deflate(line / 2)
            drawRoundRect(Color.White.copy(alpha = 0.14f), at.topLeft, at.size, CornerRadius(motion.corner), style = Stroke(line))
        },
    )
}

/** Quanto do embalo do dedo conta ao largar o mini-leitor. */
private const val THROW_SECONDS = 0.2f
