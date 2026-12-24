package cc.slokker.itv.ui.player

import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.focusProperties
import android.view.KeyEvent as AndroidKeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.minutesLeft
import cc.slokker.itv.playback.HudButton
import cc.slokker.itv.ui.common.focusWithRetry
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.glass.glassPoint
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.PlayerShapes
import kotlin.math.roundToInt

/** O que muda o nome, o ícone ou o valor dos botões do HUD. */
@Immutable
internal data class HudLook(
    val paused: Boolean,
    /** Este canal está a gravar: o botão pára. */
    val recording: Boolean,
    val favorite: Boolean,
    /** A proporção deste canal (Prefs.Aspect). */
    val aspect: String,
    val layout: DualLayout,
    /** Modo TV Pro: em vez do canal de reserva, as fontes. */
    val pro: Boolean,
    /** Quando o temporizador desliga, ou null. */
    val sleepAt: Long?,
) {
    fun label(button: HudButton, s: Strings): String = when (button) {
        HudButton.PAUSE -> if (paused) s.resume.replaceFirstChar { it.titlecase(s.locale) } else s.pauseLive
        HudButton.START_OVER -> s.startOver
        HudButton.GO_LIVE -> s.playerGoLive
        HudButton.CHANNELS -> s.searchChannels
        HudButton.GUIDE -> s.tvGuide
        HudButton.RECORD -> if (recording) s.stopRecording else s.record
        HudButton.AUDIO -> s.audio
        HudButton.SUBTITLES -> s.subtitles
        HudButton.MORE -> s.more
        HudButton.FAVORITE -> if (favorite) s.removeFavorite else s.addFavorite
        HudButton.SEARCH -> s.search
        HudButton.RECORDINGS -> s.recordings
        HudButton.SECOND_CHANNEL -> s.secondChannel
        HudButton.SWAP -> s.swapChannels
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) s.splitScreen else s.pictureInPicture
        HudButton.ADD_CHANNEL -> s.addChannel
        HudButton.CHANGE_CHANNEL -> s.changeThisChannel
        HudButton.CLOSE_CHANNEL -> s.closeThisChannel
        HudButton.PICTURE_FIT -> s.aspect
        HudButton.BACKUP -> if (pro) s.proSources else s.backupChannel
        HudButton.GUIDE_CHANNEL -> s.epgGuideChannel
        HudButton.SLEEP -> s.sleepTimer
        HudButton.SAVE_PICTURE -> s.savePicture
        HudButton.SETTINGS -> s.settings
    }

    /** O que está escolhido, à direita da linha no "Mais". */
    fun value(button: HudButton, s: Strings): String? = when (button) {
        HudButton.PICTURE_FIT -> SideActions.aspectName(aspect, s)
        HudButton.SLEEP -> sleepAt?.let { s.minutes(minutesLeft(it, System.currentTimeMillis())) }
        else -> null
    }

    fun icon(button: HudButton): ImageVector = when (button) {
        HudButton.PAUSE -> if (paused) ItvIcons.Play else ItvIcons.Pause
        HudButton.START_OVER -> ItvIcons.Replay
        HudButton.GO_LIVE -> ItvIcons.ToLive
        HudButton.CHANNELS -> ItvIcons.Channels
        HudButton.GUIDE -> ItvIcons.Calendar
        HudButton.RECORD -> if (recording) ItvIcons.Stop else ItvIcons.RecordRing
        HudButton.AUDIO -> ItvIcons.Audio
        HudButton.SUBTITLES -> ItvIcons.Subtitles
        HudButton.MORE -> ItvIcons.More
        HudButton.FAVORITE -> if (favorite) ItvIcons.Star else ItvIcons.StarOutline
        HudButton.SEARCH -> ItvIcons.Search
        HudButton.RECORDINGS -> ItvIcons.Recordings
        HudButton.SECOND_CHANNEL, HudButton.ADD_CHANNEL, HudButton.CHANGE_CHANNEL -> ItvIcons.Pip
        HudButton.SWAP, HudButton.BACKUP -> ItvIcons.SwapPlaylist
        HudButton.LAYOUT -> if (layout == DualLayout.PIP) ItvIcons.Split else ItvIcons.Pip
        HudButton.CLOSE_CHANNEL -> ItvIcons.Close
        HudButton.PICTURE_FIT -> ItvIcons.Aspect
        HudButton.GUIDE_CHANNEL -> ItvIcons.Guide
        HudButton.SLEEP -> ItvIcons.Sleep
        HudButton.SAVE_PICTURE -> ItvIcons.Camera
        HudButton.SETTINGS -> ItvIcons.Settings
    }
}

/**
 * O "Mais" do HUD: um balão que sai do botão dele, por cima da barra, com o que lá não cabe. Ocupa o ecrã todo só para se pôr no
 * sítio (ver [aboveBar]); o HUD continua à vista por trás. Voltar, ou a seta de volta para a barra, fecha-o ([onClose]).
 */
@Composable
internal fun HudMore(
    open: Boolean,
    /** A barra está à vista: o balão prepara-se, sem se ver, para abrir logo que se queira. */
    near: Boolean,
    nav: HudNav, rows: List<HudButton>, look: HudLook, onAction: (HudButton) -> Unit, onClose: () -> Unit,
) {
    // Compõe-se sem se ver, duas linhas por frame, e só depois cresce do canto do botão (compor as linhas a meio fazia-o saltar).
    var shown by remember { mutableStateOf(open) }
    var built by remember { mutableIntStateOf(0) }
    val grow = nav.moreGrown
    LaunchedEffect(open, near) {
        when {
            open -> {
                shown = true
                do withFrameNanos { } while (built < rows.size)
                grow.animateTo(1f, tween(GROW_MS, easing = FastOutSlowInEasing))
            }
            grow.value > 0f -> grow.animateTo(0f, tween(SHRINK_MS, easing = FastOutLinearInEasing))
            near -> {
                delay(AHEAD_MS)
                shown = true
            }
        }
        if (!open && !near) {
            shown = false
            built = 0
        }
    }
    LaunchedEffect(shown, rows.size) {
        while (shown && built < rows.size) {
            built += 2
            withFrameNanos { }
        }
    }
    if (!shown) return
    val fill = glassPoint()
    Box(
        Modifier
            .aboveBar(nav)
            .graphicsLayer {
                alpha = grow.value
                scaleX = GROW_FROM + (1f - GROW_FROM) * grow.value
                scaleY = scaleX
                // Do bico, que é onde está o botão.
                transformOrigin = TransformOrigin((nav.point(size.width) / size.width).coerceIn(0f, 1f), 1f)
            }
            // O bico, a apontar para o botão, na tira que fica por baixo do balão.
            .drawWithCache {
                // Sem fechar em cima, onde continua o balão: o contorno é só dos dois lados.
                val point = Path().apply {
                    val x = nav.point(size.width)
                    val half = POINT_WIDTH.toPx() / 2
                    val top = size.height - POINT_HEIGHT.toPx()
                    moveTo(x - half, top)
                    lineTo(x, size.height)
                    lineTo(x + half, top)
                }
                val edge = Stroke(1.dp.toPx())
                onDrawBehind {
                    drawPath(point, fill())
                    drawPath(point, Color.White.copy(alpha = 0.2f), style = edge)
                }
            }
            .padding(bottom = POINT_HEIGHT),
    ) {
        Rows(nav, rows, built, look, open, onAction, onClose)
    }
}

/** As linhas do balão. ↑ ↓ andam nelas (e não saem dele); se não couberem todas, a lista anda. */
@Composable
private fun Rows(
    nav: HudNav, rows: List<HudButton>, built: Int, look: HudLook, open: Boolean, onAction: (HudButton) -> Unit, onClose: () -> Unit,
) = PlayerShapes {
    val s = LocalStrings.current
    val focus = remember { HudButton.entries.associateWith { FocusRequester() } }
    val at = remember { arrayOf<HudButton?>(null) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val press = { code: Int ->
        when (code) {
            AndroidKeyEvent.KEYCODE_DPAD_UP, AndroidKeyEvent.KEYCODE_DPAD_DOWN -> {
                val step = if (code == AndroidKeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                rows.getOrNull(rows.indexOf(at[0]) + step)?.let { runCatching { focus.getValue(it).requestFocus() } }
            }
            AndroidKeyEvent.KEYCODE_DPAD_LEFT, AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> if ((code == AndroidKeyEvent.KEYCODE_DPAD_LEFT) != rtl) onClose()
            else -> at[0]?.let(onAction)
        }
        Unit
    }
    // Ao abrir, a primeira linha; e outra vez se a linha com o foco desaparecer (fechar o último canal extra).
    val scroll = rememberScrollState()
    LaunchedEffect(open, rows, nav.waits) {
        if (!open) {
            at[0] = null
            scroll.scrollTo(0)
            return@LaunchedEffect
        }
        focusWithRetry(focus.getValue(at[0]?.takeIf { it in rows } ?: rows.first()))
        nav.play({ nav.more }, press)
    }
    Column(
        Modifier
            // Da largura do que lá está escrito: há línguas com nomes bem maiores.
            .widthIn(MIN_WIDTH, MAX_WIDTH)
            .width(IntrinsicSize.Max)
            // Está por cima da barra, e não só do vídeo: menos transparente, como os avisos.
            .glass(ItvShapes.Player.Panel, notice = true)
            .padding(ItvShapes.Player.Inset)
            // (O OK é da linha com o foco.)
            .onKeyEvent { e ->
                val code = e.key.nativeKeyCode
                if (e.type != KeyEventType.KeyDown || !isArrow(code)) return@onKeyEvent false
                press(code)
                true
            }
            .verticalScroll(scroll),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        for (row in rows.take(built)) key(row) {
            GlassRow(
                onClick = { onAction(row) },
                modifier = Modifier
                    // Enquanto só está preparado, ninguém lá vai parar.
                    .focusProperties { canFocus = nav.more }
                    .focusRequester(focus.getValue(row))
                    .onFocusChanged { if (it.isFocused) at[0] = row },
                leading = {
                    Icon(look.icon(row), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(14.dp))
                },
                title = look.label(row, s),
                trailing = look.value(row, s)?.let { value ->
                    {
                        Spacer(Modifier.width(14.dp))
                        Text(value, style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.75f), maxLines = 1)
                    }
                },
            )
        }
    }
}

/** O balão encostado à ponta da barra onde está o "Mais", com o fundo dele [GAP] por cima dela, e sem passar da margem de cima. */
private fun Modifier.aboveBar(nav: HudNav): Modifier = layout { measurable, constraints ->
    // Lido aqui para se pôr outra vez no sítio ao abrir: a barra pode ter mudado desde que se preparou.
    nav.more
    val bar = nav.barAt?.takeIf { it.isAttached }?.boundsInRoot() ?: Rect.Zero
    // O bico está dentro do espaço entre os dois.
    val bottom = (bar.top - (GAP - POINT_HEIGHT).toPx()).roundToInt()
    val balloon = measurable.measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = (bottom - TOP.roundToPx()).coerceAtLeast(0)))
    nav.moreWidth = balloon.width
    layout(constraints.maxWidth, constraints.maxHeight) {
        val x = if (layoutDirection == LayoutDirection.Rtl) bar.left.roundToInt() else bar.right.roundToInt() - balloon.width
        balloon.place(x, bottom - balloon.height)
    }
}

/** Onde aponta o bico, a contar da esquerda de um balão com [width]: o meio do botão "Mais". */
private fun HudNav.point(width: Float): Float {
    val bar = barAt?.takeIf { it.isAttached }?.boundsInRoot() ?: return width
    val button = moreAt?.takeIf { it.isAttached }?.boundsInRoot() ?: return width
    // O botão está sempre na ponta da barra: na direita, ou na esquerda (línguas da direita para a esquerda).
    return if (button.center.x > bar.center.x) width - (bar.right - button.center.x) else button.center.x - bar.left
}

private const val GROW_MS = 160
private const val SHRINK_MS = 120
private const val GROW_FROM = 0.92f
private val MIN_WIDTH = 248.dp
private val MAX_WIDTH = 330.dp

/** O espaço entre o balão e a barra, o bico, e a margem de cima do ecrã. */
private val GAP = 10.dp
private val POINT_HEIGHT = 8.dp
private val POINT_WIDTH = 16.dp
private val TOP = 27.dp
