package cc.slokker.itv.ui.morph

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.data.Channel
import cc.slokker.itv.playback.Island
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.island.IslandColors
import cc.slokker.itv.ui.island.IslandEnd
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.island.IslandInk
import cc.slokker.itv.ui.island.IslandPanel
import cc.slokker.itv.ui.island.IslandPart
import cc.slokker.itv.ui.island.IslandSpring
import cc.slokker.itv.ui.island.LocalIsland
import cc.slokker.itv.ui.island.islandType
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.theme.tabular
import kotlinx.coroutines.delay

/** O PIN que se está a escrever: na ilha, por baixo do nome do que está bloqueado. Para o comando: as teclas de [PopupKeys]. */
@Stable
internal class PinAsk(
    private val island: IslandHost, val name: String, val channel: Channel?, private val check: (String) -> Boolean, private val rejected: () -> String,
    /** Um PIN novo: o que se pede, e o que se diz no fim (null: é para abrir o que está bloqueado). */
    val asks: String? = null, val done: String? = null,
) : PopupKeys {
    val clock = FrameClock()
    val keys = PinKeys()

    /** Primeiro vê-se só a linha; daí a um instante ela cresce e tem as teclas. */
    var open by mutableStateOf(false)

    /** Porque é que o último não serviu; null, à espera de um. */
    var wrong by mutableStateOf<String?>(null)
    var right by mutableStateOf(false)
        private set

    /** Quantos algarismos já estão escritos. */
    var written by mutableIntStateOf(0)
        private set

    override val all: Boolean get() = true

    /** (As teclas ficam como num telemóvel também nas línguas que se leem da direita.) */
    var rtl = false

    override fun move(dx: Int, dy: Int): Boolean {
        keys.move(if (rtl) -dx else dx, dy, clock.start())
        return true
    }

    override fun ok() {
        // (Com os algarismos de um teclado a bola saiu: a primeira vez só volta.)
        if (keys.circleSeen(clock.now) <= 0f) keys.move(0, 0, clock.start()) else press(keys.chosen)
    }

    fun press(key: Int) {
        val now = clock.start()
        keys.point(key, now)
        keys.press(now)?.let(::type) ?: erase()
    }

    override fun digit(n: Int): Boolean {
        keys.hide(clock.start())
        type(n)
        return true
    }

    override fun erase(): Boolean {
        keys.erase(clock.start())
        written = keys.digits.length
        return true
    }

    private fun type(n: Int) {
        if (keys.red(clock.now)) return
        wrong = null
        keys.type(n, clock.start())
        written = keys.digits.length
    }

    /** Estão os quatro. */
    fun verify(ifEmpty: String) {
        val pin = keys.digits
        if (pin.length < PinKeys.LENGTH || right) return
        // (O de quem pergunta pode acabar logo com isto: primeiro o que aqui se vê.)
        right = true
        if (check(pin)) {
            keys.right(clock.start())
            return
        }
        right = false
        keys.wrong(clock.start())
        written = 0
        wrong = rejected().ifEmpty { ifEmpty }
        island.shake()
    }
}

/**
 * Pede o PIN de um canal ou de um grupo ([name], com o logótipo de [channel]) enquanto estiver no ecrã: a linha da ilha cresce e tem as teclas
 * de um telemóvel. [check] diz se serve (e faz o que houver a fazer); [rejected], porque não. [asks] e [done]: ver [PinAsk].
 */
@Composable
internal fun PinPopup(name: String, channel: Channel?, onClose: () -> Unit, rejected: () -> String, asks: String? = null, done: String? = null, check: (String) -> Boolean) {
    val island = LocalIsland.current ?: return
    val s = LocalStrings.current
    val close by rememberUpdatedState(onClose)
    val why by rememberUpdatedState(rejected)
    val fits by rememberUpdatedState(check)
    val ask = remember(name, channel?.key) { PinAsk(island, name, channel, { fits(it) }, { why() }, asks, done) }
    ask.rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    DisposableEffect(ask) {
        val panel = IslandPanel("pin", round = 37.5.dp, keys = ask, onBack = { close() }, shade = 0.5f) { PinBody(ask, it) }
        island.put(IslandPart(PIN, name, asks ?: s.enterPin, channel, panel = panel, spring = IslandSpring(0.54f, 0.78f)), IslandKind.QUESTION)
        // (Certo: a ilha ainda o diz, ver PinBody.)
        onDispose { if (!ask.right) island.finish(PIN) }
    }
}

private const val PIN = "pin"

/** O que a ilha mostra: a linha, e por baixo dela as bolas e as teclas. */
@Composable
internal fun PinBody(ask: PinAsk, ink: IslandInk) {
    val s = LocalStrings.current
    val island = LocalIsland.current
    val keys = ask.keys
    keys.still = OpeningChoice.reduceMotion(LocalContext.current)
    // (Com um comando ou um teclado, a bola branca já está no 5.)
    val pointed = LocalDesktop.current != null || LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val done = ask.done ?: s.pinUnlocked
    LaunchedEffect(ask) { ask.clock.run { !keys.rests(it) } }
    LaunchedEffect(ask) {
        delay(LINE_MS)
        ask.open = true
        keys.open(pointed, ask.clock.start())
    }
    val wrongPin = s.wrongPinRetry
    LaunchedEffect(ask.written) {
        if (ask.written < PinKeys.LENGTH) return@LaunchedEffect
        delay(150)
        ask.verify(wrongPin)
    }
    LaunchedEffect(ask.wrong) {
        if (ask.wrong == null) return@LaunchedEffect
        delay(WRONG_MS)
        ask.wrong = null
    }
    LaunchedEffect(ask.right) {
        if (!ask.right) return@LaunchedEffect
        delay((PinKeys.GREEN * 1_000).toLong())
        island?.finish(
            PIN, Island.BACK_MS,
            IslandPart(PIN, ask.name, done, ask.channel, ItvIcons.Check, IslandColors.Green, end = IslandEnd.Mark(ItvIcons.Check, IslandColors.Green).takeIf { ask.channel != null }, spring = IslandSpring(0.50f, 0.84f)),
        )
    }
    val color = if (ask.right) GREEN_TEXT else if (ask.wrong != null) RED_TEXT else null
    val lock = if (ask.right) IslandColors.Green else if (ask.wrong != null) FAILED else Color.White
    val line = IslandPart(
        PIN, ask.name, if (ask.right) done else ask.wrong ?: ask.asks ?: if (ask.open) s.enterPin else s.pinLocked, ask.channel, ItvIcons.Lock, lock,
        end = IslandEnd.Mark(ItvIcons.Lock, lock).takeIf { ask.channel != null },
    )
    BoxWithConstraints(contentAlignment = Alignment.TopCenter) {
        // Numa janela baixa (ou com o telemóvel deitado) as teclas encolhem, para caberem todas.
        val size = ((maxHeight - 134.dp - KEY_GAP * 3 - 16.dp) / 4).coerceIn(36.dp, KEY)
        // (Sempre com a mesma largura: a linha não muda de sítio com o que diz.)
        Column(Modifier.width(300.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            ink.Line(line, color, lines = 3)
            // (As teclas escrevem-se com a linha já parada, e só depois ela cresce para lhes dar lugar.)
            var written by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(LINE_MS * 3 / 4)
                written = true
            }
            if (!written) return@Column
            Column(Modifier.folded(!ask.open), horizontalAlignment = Alignment.CenterHorizontally) {
                Dots(ask, Modifier.padding(top = 13.dp).semantics { stateDescription = "${ask.written}/${PinKeys.LENGTH}" })
                // (Num telefone as teclas são sempre assim, também em árabe.)
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) { Pad(ask, size, Modifier.padding(top = 18.dp, bottom = 20.dp)) }
            }
        }
    }
}

/** Já escrito e medido, mas [folded]: não ocupa lugar nem se vê. */
private fun Modifier.folded(folded: Boolean): Modifier = layout { measurable, constraints ->
    val whole = measurable.measure(constraints)
    layout(whole.width, if (folded) 0 else whole.height) { if (!folded) whole.place(0, 0) }
}

@Composable
private fun Dots(ask: PinAsk, modifier: Modifier) {
    val keys = ask.keys
    Spacer(
        modifier.size(DOT * PinKeys.LENGTH + DOT_GAP * (PinKeys.LENGTH - 1), 25.5.dp).graphicsLayer { alpha = keys.seen(ask.clock.now) }.drawBehind {
            val now = ask.clock.now
            val r = DOT.toPx() / 2
            val line = 1.5.dp.toPx()
            val color = if (keys.right) IslandColors.Green else if (keys.red(now)) IslandColors.Red else Color.White
            for (k in 0 until PinKeys.LENGTH) {
                val at = Offset(r + k * (DOT + DOT_GAP).toPx(), size.height / 2)
                if (keys.full(k, now)) drawCircle(color, r * keys.dotScale(k, now), at) else drawCircle(Color.White, r - line / 2, at, alpha = 0.45f, style = Stroke(line))
            }
        },
    )
}

@Composable
private fun Pad(ask: PinAsk, size: Dp, modifier: Modifier) {
    val s = LocalStrings.current
    val keys = ask.keys
    val clock = ask.clock
    val pitch = size + KEY_GAP
    val label = islandType(size.value * 0.42f, FontWeight.Medium).tabular
    Box(
        modifier.size(size * 3 + KEY_GAP * 2, size * 4 + KEY_GAP * 3).graphicsLayer { alpha = keys.seen(clock.now) }.drawBehind {
            val now = clock.now
            // As teclas, e o preto que se vê nas letras por baixo da bola branca.
            for (key in 0 until PinKeys.KEYS) {
                if (PinKeys.digit(key) == null) continue
                drawCircle(Color.White, size.toPx() / 2 * keys.keyScale(key, now), centre((key % 3).toFloat(), (key / 3).toFloat(), size, pitch), alpha = 0.125f * keys.keySeen(key, now))
            }
            circle(ask, size, pitch, MORPH_INK, BlendMode.SrcOver, 1.dp.toPx())
        }.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
            drawContent()
            circle(ask, size, pitch, Color.White, BlendMode.Xor, 0f)
        },
    ) {
        for (key in 0 until PinKeys.KEYS) {
            if (key == PinKeys.GAP) continue
            val digit = PinKeys.digit(key)
            Box(
                Modifier.absoluteOffset(pitch * (key % 3), pitch * (key / 3)).size(size).clip(CircleShape).pointerInput(key) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.first()
                            when {
                                // O rato leva a bola branca com ele; com o dedo, ela só se vê onde se carrega.
                                change.type != PointerType.Touch -> if (event.type == PointerEventType.Enter || event.type == PointerEventType.Move && !change.pressed) keys.point(key, clock.start())
                                event.type == PointerEventType.Press -> keys.point(key, clock.start())
                                event.type == PointerEventType.Release -> keys.hide(clock.start(), 0.12)
                            }
                        }
                    }
                }.clickable(null, null, role = Role.Button) { ask.press(key) }.focusProperties { canFocus = false }
                    .semantics { contentDescription = digit?.toString() ?: s.recordingDelete }
                    .graphicsLayer {
                        val now = clock.now
                        val scale = keys.keyScale(key, now)
                        scaleX = scale
                        scaleY = scale
                        alpha = keys.keySeen(key, now)
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (digit != null) Text(digit.toString(), Modifier.clearAndSetSemantics { }, color = Color.White, style = label)
                else Icon(ItvIcons.Backspace, null, Modifier.size(size * 0.36f), tint = Color.White)
            }
        }
    }
}

private fun DrawScope.centre(column: Float, row: Float, size: Dp, pitch: Dp) = Offset((size / 2 + pitch * column).toPx(), (size / 2 + pitch * row).toPx())

private fun DrawScope.circle(ask: PinAsk, size: Dp, pitch: Dp, color: Color, mode: BlendMode, inside: Float) {
    val now = ask.clock.now
    val keys = ask.keys
    val seen = keys.circleSeen(now)
    if (seen <= 0f) return
    drawCircle(color, size.toPx() / 2 * (1 - keys.sunk(now)) - inside, centre(keys.circleColumn(now), keys.circleRow(now), size, pitch), alpha = seen, blendMode = mode)
}

private val KEY = 58.5.dp
private val KEY_GAP = 11.25.dp
private val DOT = 12.75.dp
private val DOT_GAP = 18.dp
private val RED_TEXT = Color(0xFFFF8A80)
private val GREEN_TEXT = Color(0xFF5FE09A)

/** Quanto se vê só a linha, antes das teclas; e quanto se lê porque é que um PIN não serviu. */
private const val LINE_MS = 650L
private const val WRONG_MS = 2_600L
