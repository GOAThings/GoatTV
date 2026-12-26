package cc.slokker.itv.ui.island

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import androidx.tv.material3.MaterialTheme
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import cc.slokker.itv.playback.Island
import cc.slokker.itv.ui.lists.MotionTime
import cc.slokker.itv.ui.loading.OpeningChoice
import cc.slokker.itv.ui.morph.PinKeys
import cc.slokker.itv.ui.morph.PopupTyping
import cc.slokker.itv.ui.morph.Prepares
import cc.slokker.itv.ui.morph.SETTLED_MS
import cc.slokker.itv.ui.morph.waits
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.Desktop
import cc.slokker.itv.ui.tablet.LocalDesktop
import cc.slokker.itv.ui.tablet.onWindowTop
import cc.slokker.itv.ui.theme.ItvShapes
import cc.slokker.itv.ui.theme.radius
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.min

/**
 * A ilha, por cima de tudo: em cima ao meio, sempre preta. Sai de um ponto, abre-se à medida do que tem para dizer, passa de uma coisa à
 * outra sem fechar, e volta ao ponto. As pequenas saem de dentro dela, ligadas por um pescoço enquanto estão perto.
 *
 * O que diz compõe-se e mede-se uma vez, já no tamanho final; enquanto se mexe só se desenha a forma e se movem camadas.
 */
@Composable
internal fun IslandLayer(host: IslandHost, logos: Boolean, modifier: Modifier = Modifier, fit: IslandFit = IslandFit(), tiles: IslandTiles? = null) {
    SideEffect { host.touch = fit.touch }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    val motion = remember(density, still, fit, host) { IslandMotion(density, scope, still, fit, host) }
    /** A largura de cada pequena, já medida. */
    val widths = remember { mutableStateMapOf<String, Int>() }
    // Enquanto se apagam, as pequenas que se desenham são as últimas.
    var last by remember { mutableStateOf(emptyList<IslandSmall>()) }
    val pills = host.pills
    SideEffect { if (pills.isNotEmpty()) last = pills else if (!motion.alive) last = emptyList() }
    val drawn = pills.ifEmpty { if (motion.alive) last else emptyList() }

    // Quanto há para baixo: o que vem para o meio da imagem conta-se daí.
    var tall by remember { mutableIntStateOf(0) }
    fun goal(): Goal? {
        val slot = host.slots.lastOrNull()?.takeIf { !it.leaving }
        val beside = host.pills
        return when {
            // Por medir (acabou de chegar): espera-se pelo tamanho.
            slot != null -> slot.size.takeIf { it != IntSize.Zero }?.let {
                val panel = slot.part.panel
                val round = if (panel != null) panel.round?.let { dp -> with(density) { dp.toPx() } } ?: motion.cardRadius else if (slot.part.card != null) motion.cardRadius else motion.lineRadius
                val down = if (panel?.middle == true) motion.down(host.deep ?: (tall / 2f), it.height.toFloat(), tall) else 0f
                Goal(it.width.toFloat(), it.height.toFloat(), round, big = true, pills = beside.isNotEmpty(), down, panel != null, slot.part.spring)
            }
            beside.isNotEmpty() -> widths[beside.first().key]?.let { Goal(it.toFloat(), motion.smallHeight, motion.smallRadius, big = false, pills = true) }
            else -> Goal.None
        }
    }
    LaunchedEffect(host, motion) {
        // Com um canal a vir de uma lista, a ilha espera por ele em vez de se abrir.
        snapshotFlow { if (host.arriving) null else goal() }.filterNotNull().collect(motion::go)
    }
    DisposableEffect(host, motion) {
        host.land = { motion.land(it, goal() ?: motion.guess) }
        onDispose { host.land = null }
    }
    LaunchedEffect(host.shakes) { if (host.shakes > 0) motion.shake() }
    // Um aviso que chega: os textos medem-se logo noutra thread, enquanto o ecrã espera pelo frame em que o compõe. (No Windows não: lá só
    // uma thread de cada vez pode mexer nas letras, e a app ia abaixo.)
    val elsewhere = LocalDesktop.current == null
    val fonts = LocalFontFamilyResolver.current
    val direction = LocalLayoutDirection.current
    val base = MaterialTheme.typography.titleSmall
    DisposableEffect(host, fonts, density, direction, base) {
        if (elsewhere) host.warm = { part ->
            scope.launch(Dispatchers.Default) {
                val measurer = TextMeasurer(fonts, density, direction, cacheSize = 0)
                islandTexts(part, base).forEach { (text, style) -> measurer.measure(text, style) }
            }
        }
        onDispose { host.warm = null }
    }

    // Fica sempre composta, mesmo vazia: assim um aviso só traz o que ele diz. Numa camada sua, para o que está por baixo não se desenhar
    // outra vez enquanto ela se mexe.
    Box(modifier.fillMaxSize().graphicsLayer()) {
        val big = host.big
        // (Escurece e clareia com a ilha a descer e a subir.)
        // (Na TV só com um cartão no meio: o PIN sai da ilha por cima do canal, que fica como estava.)
        val shade = animateFloatAsState(big?.panel?.takeIf { fit.touch || it.middle }?.shade ?: 0f, tween(350), label = "shade")
        Spacer(Modifier.fillMaxSize().drawBehind { if (shade.value > 0f) drawRect(Color.Black, alpha = shade.value) })
        if (fit.touch) big?.card?.let { Behind(it) }
        if (fit.touch) big?.panel?.let { Behind(it) }
        // Para o leitor de ecrã.
        Spacer(
            Modifier.size(1.dp).semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = big?.let { listOfNotNull(it.title, it.sub, it.card?.text).joinToString(". ") }.orEmpty()
            },
        )
        Layout(
            {
                CompositionLocalProvider(LocalIslandTiles provides tiles) {
                    // (O que está à espera fica na mesma lista: quando for a sua vez, não se escreve outra vez.)
                    (host.slots + host.ahead).forEach { slot -> key(slot.id) { SlotContent(slot, host, logos, fit, motion::wide) } }
                }
                drawn.forEach { small -> key(small.key) { IslandSmallContent(small) } }
            },
            Modifier.fillMaxSize().drawBehind { motion.run { drawIsland(host.middle, drawn, widths) } },
        ) { measurables, constraints ->
            val loose = Constraints(maxWidth = (constraints.maxWidth - 2 * fit.side.roundToPx()).coerceAtLeast(0), maxHeight = constraints.maxHeight)
            if (tall != constraints.maxHeight) tall = constraints.maxHeight
            val slots = host.slots + host.ahead
            val parts = measurables.map { it.measure(loose) }
            slots.forEachIndexed { i, slot -> parts.getOrNull(i)?.let { slot.measured(it.width, it.height) } }
            drawn.forEachIndexed { i, small -> parts.getOrNull(slots.size + i)?.let { if (widths[small.key] != it.width) widths[small.key] = it.width } }
            layout(constraints.maxWidth, constraints.maxHeight) {
                val rtl = layoutDirection == LayoutDirection.Rtl
                slots.forEachIndexed { i, slot ->
                    parts.getOrNull(i)?.placeWithLayer(0, 0) {
                        if (!slot.stand.alive) return@placeWithLayer
                        val at = motion.place(constraints.maxWidth.toFloat(), host.middle, drawn, widths, rtl)
                        // A voar, as palavras só se veem a meio do caminho, e vão com a forma.
                        val said = motion.words
                        val size = if (said < 0) 0.84f + 0.16f * slot.grown.value else 1.10f - 0.10f * said
                        val top = if (said < 0) motion.top + motion.down.value else at.main.center.y - slot.size.height / 2
                        alpha = if (said < 0) slot.alpha.value else if (slot.leaving) 0f else said
                        // O que mudou no sítio fica encostado ao princípio da forma, que ainda vem a caminho: o logótipo não dá um salto.
                        val aside = slot.aside(at.main.width) * (if (rtl) -1 else 1)
                        translationX = at.main.center.x - slot.size.width / 2 + aside
                        translationY = top
                        scaleX = size
                        scaleY = size
                        transformOrigin = TransformOrigin(0.5f, 0.4f)
                        clip = true
                        // A forma da ilha, vista de dentro do que ela diz.
                        val cx = slot.size.width / 2f - aside / size
                        val cy = slot.size.height * 0.4f
                        val half = at.main.width / 2 / size
                        shape = Window(cx - half, cy + (at.main.top - top - cy) / size, cx + half, cy + (at.main.bottom - top - cy) / size, at.r / size)
                    }
                }
                drawn.forEachIndexed { i, _ ->
                    parts.getOrNull(slots.size + i)?.placeWithLayer(0, 0) {
                        val at = motion.place(constraints.maxWidth.toFloat(), host.middle, drawn, widths, rtl)
                        alpha = motion.small.value.coerceIn(0f, 1f)
                        translationX = at.smallX[i]
                        translationY = at.smallY
                    }
                }
            }
        }
    }
}

/** Sem comando: Voltar fecha o cartão e, se é preciso responder-lhe, o resto do ecrã espera por trás de uma sombra (tocar nela é o mesmo). */
@Composable
private fun Behind(card: IslandCard) {
    val back by rememberUpdatedState(card.onBack)
    BackHandler(card.onBack != null) { back?.invoke() }
    if (!card.modal) return
    CoversWindow()
    Spacer(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.4f)).pointerInput(Unit) { detectTapGestures { back?.invoke() } })
}

/**
 * O mesmo para um painel: as teclas também são dele. No Windows chegam-lhe da janela, antes de a app as usar (ver [Desktop.popup]); num tablet
 * com teclado, pelo foco.
 */
@Composable
private fun Behind(panel: IslandPanel) {
    val back by rememberUpdatedState(panel.onBack)
    BackHandler(panel.onBack != null) { back?.invoke() }
    if (!panel.middle || panel.shade != null) CoversWindow()
    if (panel.shade != null) Spacer(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { back?.invoke() } })
    val keys by rememberUpdatedState(panel.keys ?: return)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val typing = remember { PopupTyping() }
    val onKey = { e: KeyEvent -> typing.onKey(keys, back, e, rtl) }
    val desktop = LocalDesktop.current
    if (desktop != null) {
        DisposableEffect(desktop, rtl) {
            desktop.popup = onKey
            onDispose { if (desktop.popup === onKey) desktop.popup = null }
        }
        return
    }
    val focus = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    Spacer(Modifier.size(1.dp).onPreviewKeyEvent(onKey).focusRequester(focus).focusable())
    LaunchedEffect(Unit) { if (input.inputMode == InputMode.Keyboard) runCatching { focus.requestFocus() } }
}

/** O que está em grande: entra depois de a ilha começar a abrir, e sai antes de ela mudar. */
@Composable
private fun SlotContent(slot: IslandHost.Slot, host: IslandHost, logos: Boolean, fit: IslandFit, wide: () -> Float) {
    if (!slot.stand.alive) {
        // À espera só se escreve quando o que está à vista já parou. (O lugar dela na lista fica guardado.)
        var calm by remember(slot) { mutableStateOf(false) }
        LaunchedEffect(slot) {
            delay(SETTLED_MS)
            calm = true
        }
        if (!calm) return Spacer(Modifier)
        Prepares(slot.stand, null) { 0 }
    }
    Slot(slot, host, logos, fit, wide)
}

@Composable
private fun Slot(slot: IslandHost.Slot, host: IslandHost, logos: Boolean, fit: IslandFit, wide: () -> Float) {
    val still = OpeningChoice.reduceMotion(LocalContext.current)
    // Nada se vê nos primeiros 120 ms: os textos primeiro, e o canal e o sinal nos dois frames seguintes.
    var step by remember(slot) { mutableIntStateOf(0) }
    LaunchedEffect(slot) {
        repeat(2) {
            withFrameNanos { }
            step++
        }
    }
    // (Um toque no cartão não passa para o que está por trás dele.)
    val click = slot.part.onClick?.takeIf { fit.touch && !slot.leaving }
    val touch = when {
        click != null -> Modifier.onWindowTop().clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = click)
        fit.touch && (slot.part.card != null || slot.part.panel != null) -> Modifier.pointerInput(Unit) { detectTapGestures { } }
        else -> Modifier
    }
    Box(Modifier.waits(slot.stand).onPlaced { slot.box = it }.then(touch)) {
        IslandBig(
            slot.part, logos, fit, step, choice = { if (fit.touch) 0 else if (host.hasKeys) host.choice else -1 },
            onPlaced = { button, x, y -> if (!slot.leaving) host.place(button, x, y) }, onLogo = { slot.logo = it }, pop = { slot.pop.value },
            pull = { slot.pull(wide()) },
        )
    }
    // Entrar e sair são o mesmo trabalho: o que só esteve um instante não fica a meio de entrar.
    LaunchedEffect(slot, slot.leaving, slot.stand.alive) {
        if (!slot.stand.alive) return@LaunchedEffect
        if (slot.leaving) {
            launch { slot.grown.animateTo(0.25f, tween(150)) }
            slot.alpha.animateTo(0f, tween(150))
            host.gone(slot)
            return@LaunchedEffect
        }
        // Composto e medido primeiro.
        withFrameNanos { }
        // (Com as animações desligadas a ilha já está aberta: não fica à espera das palavras.)
        if (still) {
            slot.grown.snapTo(1f)
            slot.alpha.snapTo(1f)
            return@LaunchedEffect
        }
        launch {
            delay(60)
            slot.grown.animateTo(1f, phoneSpring(0.46f, 0.8f, 0.001f))
        }
        delay(120)
        slot.alpha.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
    }
    // O sinal salta quando aparece, e outra vez se mudar (o anel que passa ao visto).
    val mark = (slot.part.end as? IslandEnd.Mark)?.icon
    LaunchedEffect(slot, mark, slot.stand.alive) {
        if (mark == null || !slot.stand.alive) return@LaunchedEffect
        slot.pop.snapTo(0f)
        if (slot.alpha.value < 1f) delay(260)
        slot.pop.animateTo(1f, phoneSpring(0.5f, 0.46f, 0.001f))
    }
}

/** Para onde a ilha vai: a forma principal (e quanto desce do sítio dela, [down]), se há pequenas, e como lá chega. */
private data class Goal(
    val w: Float, val h: Float, val r: Float, val big: Boolean, val pills: Boolean, val down: Float = 0f, val panel: Boolean = false, val spring: IslandSpring? = null,
) {
    companion object {
        val None = Goal(0f, 0f, 0f, big = false, pills = false)
    }
}

/** Onde está cada coisa agora: a forma principal (com os cantos [r]) e as pequenas. */
private class Place(val main: Rect, val r: Float, val smallX: FloatArray, val smallY: Float)

/** Uma mola como as do telemóvel: quanto demora a responder (s) e quanto ressalta (1 = nada). */
private fun phoneSpring(response: Float, damping: Float, threshold: Float) =
    spring(dampingRatio = damping, stiffness = (2 * PI / response).let { (it * it).toFloat() }, visibilityThreshold = threshold)

/** Os poucos números que se mexem: a forma principal, o ponto, quanto a pequena já saiu dela e o pescoço. */
@Stable
private class IslandMotion(private val density: Density, private val scope: CoroutineScope, private val still: Boolean, fit: IslandFit, private val host: IslandHost) {
    private fun px(dp: Float) = dp * density.density
    val top = px(fit.top.value)
    private val edgeGap = px(fit.side.value)
    val smallHeight = with(density) { ISLAND_SMALL.toPx() }
    private val lineHeight = with(density) { ISLAND_LINE.toPx() }
    private val dot = px(33f)
    private val gap = px(9f)
    val lineRadius = ItvShapes.Player.Island.radius(Size(lineHeight * 4, lineHeight), density)
    val cardRadius = ItvShapes.Player.IslandCard.radius(Size(lineHeight * 7, lineHeight * 3), density)
    val smallRadius = ItvShapes.Player.IslandSmall.radius(Size(smallHeight * 3, smallHeight), density)
    private val dotRadius = ItvShapes.Player.IslandDot.radius(Size(dot, dot), density)

    private val w = Animatable(0f)
    private val h = Animatable(0f)
    private val r = Animatable(0f)

    /** A largura que a forma principal tem agora. */
    fun wide(): Float = w.value

    /** Quanto desceu do sítio dela. */
    val down = Animatable(0f)

    /** Há quanto tempo está a abanar a cabeça, e quanto vai para cada lado. */
    private val shaking = Animatable(PinKeys.SHAKE.toFloat())
    private val swing = px(11f)

    /** Quanto desce uma coisa com a altura [high], para ficar com o meio em [middle] sem sair do ecrã. */
    fun down(middle: Float, high: Float, tall: Int): Float = (middle - px(6f) - high / 2 - top).coerceIn(0f, (tall - high - 2 * top).coerceAtLeast(0f))

    /** O ponto a aparecer e a desaparecer. */
    private val scale = Animatable(0f)

    /** Quanto a primeira pequena já saiu da grande: 0 está lá dentro, 1 ao lado. */
    private val side = Animatable(0f)

    /** O que as liga enquanto estão perto. */
    private val stick = Animatable(0f)

    /** Quanto se vê das pequenas. */
    val small = Animatable(0f)

    /** Há alguma coisa no ecrã (também enquanto se fecha). */
    var alive by mutableStateOf(false)
        private set

    private var was = Goal.None
    private val late = ArrayList<Job>()

    /** Se ainda não se sabe o tamanho do que a ilha vai dizer: uma linha curta. */
    val guess = Goal(px(230f), lineHeight, lineRadius, big = true, pills = false)

    /** A hora do voo ([IslandHost.arrival]), em segundos, e a largura do ecrã para onde ele vai. */
    private var tick by mutableDoubleStateOf(0.0)
    private var screen = 0f

    /** Quanto se veem as palavras durante o voo; menos do que 0 sem voo nenhum. */
    val words: Float get() = host.arrival?.flight?.words(tick) ?: -1f

    /** Uma lista deixou aqui a forma dela: voa para o sítio da ilha, e passa a ser ela. */
    fun land(from: IslandHost.Arrival, goal: Goal) {
        late.forEach { it.cancel() }
        late.clear()
        was = goal
        // (Continua a hora de quem o mandou: a forma não dá um salto ao passar de um para o outro.)
        tick = MotionTime.now()
        from.flight.go(screen / 2, top + goal.down, goal.w, goal.h, tick)
        alive = true
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            settle(goal)
            scale.snapTo(1f)
            side.snapTo(0f)
            stick.snapTo(0f)
            small.snapTo(if (goal.pills) 1f else 0f)
            // A pequena que já lá estava afasta-se para a grande caber.
            if (goal.pills) start(120) { side.animateTo(1f, phoneSpring(0.50f, 0.90f, 0.001f)) }
            MotionTime.whileMoving { while (!from.flight.landed(tick)) withFrameNanos { tick = MotionTime.frame(it) } }
            // Daqui em diante as palavras são as da ilha, já à vista de todo.
            host.slots.lastOrNull()?.takeIf { !it.leaving }?.let {
                it.alpha.snapTo(1f)
                it.grown.snapTo(1f)
            }
            host.arrival = null
            // O que se queria entretanto (a ilha acabou a meio do voo).
            val next = was
            if (next == Goal.None) close()
        }
    }

    private suspend fun settle(goal: Goal) {
        w.snapTo(goal.w)
        h.snapTo(goal.h)
        r.snapTo(goal.r)
        down.snapTo(goal.down)
    }
    private val neck = Path()
    private val edge = Stroke(px(1f))
    private val ring = Stroke(px(1.4f))

    fun go(goal: Goal) {
        val from = was
        was = goal
        if (goal == from) return
        val flying = host.arrival
        if (flying != null) {
            // Muda de destino a meio do caminho; se acabou, pousa primeiro.
            if (goal != Goal.None) {
                flying.flight.go(screen / 2, top + goal.down, goal.w, goal.h, tick)
                scope.launch(start = CoroutineStart.UNDISPATCHED) { settle(goal) }
            }
            return
        }
        late.forEach { it.cancel() }
        late.clear()
        if (still) return snap(goal)
        when {
            goal == Goal.None -> close()
            from == Goal.None -> open(goal)
            else -> change(from, goal)
        }
    }

    private fun start(after: Long = 0, block: suspend () -> Unit) {
        val job = scope.launch {
            if (after > 0) delay(after)
            block()
        }
        if (after > 0) late += job
    }

    /** Um ponto cresce, e abre-se. */
    private fun open(goal: Goal) {
        alive = true
        val fresh = scale.value < 0.05f
        late += scope.launch {
            if (fresh) {
                w.snapTo(dot)
                h.snapTo(dot.coerceAtMost(goal.h))
                r.snapTo(dotRadius)
                down.snapTo(0f)
                side.snapTo(0f)
                stick.snapTo(0f)
                small.snapTo(0f)
            }
            start { scale.animateTo(1f, phoneSpring(0.26f, 0.8f, 0.001f)) }
            start(50) { w.animateTo(goal.w, phoneSpring(0.5f, 0.7f, 0.5f)) }
            start(50) { r.animateTo(goal.r, phoneSpring(0.5f, 0.7f, 0.5f)) }
            start(30) { h.animateTo(goal.h, phoneSpring(0.42f, 0.8f, 0.5f)) }
            start(50) { down.animateTo(goal.down, phoneSpring(0.5f, 0.8f, 0.5f)) }
            // A pequena sai quando a grande já abriu, e só diz alguma coisa cá fora.
            if (goal.pills) start(if (goal.big) 440 else 120) { small.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }
            if (goal.big && goal.pills) start(280) { out() }
        }
    }

    /** De uma coisa à outra, sem fechar. */
    private fun change(from: Goal, goal: Goal) {
        val grows = goal.w > from.w || goal.h > from.h
        val spring = when {
            goal.spring != null -> phoneSpring(goal.spring.response, goal.spring.damping, 0.5f)
            // Um painel que volta a ser uma linha.
            from.panel && !goal.panel -> phoneSpring(0.50f, 0.86f, 0.5f)
            else -> phoneSpring(if (grows) 0.52f else 0.44f, if (goal.w > from.w) 0.72f else 0.86f, 0.5f)
        }
        start { scale.animateTo(1f, phoneSpring(0.26f, 0.8f, 0.001f)) }
        start { w.animateTo(goal.w, spring) }
        start { h.animateTo(goal.h, spring) }
        start { r.animateTo(goal.r, spring) }
        start { down.animateTo(goal.down, spring) }
        // Pelo sítio para onde a pequena vai, e não pelo que se via antes: uma mudança a meio de abrir apanhava-a ainda à espera de sair.
        val beside = goal.big && goal.pills
        if (beside && side.targetValue < 1f) start { out() }
        if (!beside && side.targetValue > 0f) start { back() }
        if (goal.pills) {
            // (A pequena que já se via vem com a grande; a que aparece agora espera que ela mude.)
            start(if (from.pills) 0 else 120) { small.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
        } else {
            start { small.animateTo(0f, tween(150)) }
        }
    }

    private suspend fun out() {
        glue()
        side.animateTo(1f, phoneSpring(0.56f, 0.74f, 0.001f))
    }

    private suspend fun back() {
        glue()
        side.animateTo(0f, phoneSpring(0.42f, 0.95f, 0.001f))
    }

    private fun glue() {
        late += scope.launch {
            stick.animateTo(1f, tween(50))
            delay(330)
            stick.animateTo(0f, tween(340))
        }
    }

    /** Volta ao ponto, e o ponto desaparece. */
    private fun close() {
        late += scope.launch {
            val spring = phoneSpring(0.36f, 1f, 0.5f)
            start { w.animateTo(dot, spring) }
            start { h.animateTo(dot.coerceAtMost(h.value), spring) }
            start { r.animateTo(dotRadius, spring) }
            start { down.animateTo(0f, spring) }
            start { side.animateTo(0f, phoneSpring(0.36f, 1f, 0.001f)) }
            start { small.animateTo(0f, tween(150)) }
            delay(150)
            scale.animateTo(0f, tween(150))
            alive = false
        }
    }

    /** Com as animações desligadas no sistema só se vê aparecer e desaparecer. */
    private fun snap(goal: Goal) {
        late += scope.launch {
            if (goal == Goal.None) {
                alive = false
                scale.snapTo(0f)
                small.snapTo(0f)
                return@launch
            }
            w.snapTo(goal.w)
            h.snapTo(goal.h)
            r.snapTo(goal.r)
            down.snapTo(goal.down)
            scale.snapTo(1f)
            side.snapTo(if (goal.big && goal.pills) 1f else 0f)
            small.snapTo(if (goal.pills) 1f else 0f)
            alive = true
        }
    }

    /** Abana a cabeça: não era isso. */
    suspend fun shake() {
        if (still) return
        shaking.snapTo(0f)
        shaking.animateTo(PinKeys.SHAKE.toFloat(), tween((PinKeys.SHAKE * 1_000).toInt(), easing = LinearEasing))
    }

    /** [middle]: onde fica o meio dela; null, o meio de [width]. */
    fun place(width: Float, middle: Float?, pills: List<IslandSmall>, widths: Map<String, Int>, rtl: Boolean): Place {
        screen = width
        val mainW = w.value.coerceAtLeast(2f)
        val mainH = h.value.coerceAtLeast(2f)
        val out = side.value
        val seen = small.value.coerceIn(0f, 1f)
        val sizes = FloatArray(pills.size) { (widths[pills[it].key] ?: 0).toFloat() }
        var total = mainW
        sizes.forEachIndexed { i, size -> total += (gap + size) * if (i == 0) out else seen }
        // Por cima da imagem, sem nunca sair do ecrã. Em árabe tudo se vira à volta deste meio.
        val half = total / 2
        val centre = (middle ?: (width / 2)).coerceIn(half + edgeGap, (width - half - edgeGap).coerceAtLeast(half + edgeGap)) + PinKeys.shake(shaking.value.toDouble()) * swing
        val top = top + down.value
        val left = centre - half
        val at = FloatArray(pills.size)
        var x = left + mainW
        sizes.forEachIndexed { i, size ->
            if (i == 0) {
                val inside = left + (mainW - size) / 2
                at[0] = inside + (left + mainW + gap - inside) * out
                x += (gap + size) * out
            } else {
                at[i] = x + gap * seen
                x += (gap + size) * seen
            }
            if (rtl) at[i] = 2 * centre - at[i] - size
        }
        val y = top + ((min(mainH, lineHeight) - smallHeight) / 2).coerceAtLeast(0f)
        host.arrival?.let { flying ->
            val fw = flying.flight.width(tick)
            val fh = flying.flight.height(tick)
            val rect = Rect(Offset(flying.flight.centreX(tick) - fw / 2, flying.flight.centreY(tick) - fh / 2), Size(fw, fh))
            return Place(rect, min(flying.flight.travel(flying.radius, r.value, tick), fh / 2), at, y)
        }
        // O ponto a aparecer (e a desaparecer) cresce do meio dele.
        val grown = scale.value
        val start = (if (rtl) 2 * centre - left - mainW else left) + mainW * (1 - grown) / 2
        val main = Rect(start, top + mainH * (1 - grown) / 2, start + mainW * grown, top + mainH * (1 + grown) / 2)
        return Place(main, min(r.value, mainH / 2) * grown, at, y)
    }

    fun DrawScope.drawIsland(middle: Float?, pills: List<IslandSmall>, widths: Map<String, Int>) {
        if (scale.value <= 0.01f) return
        val at = place(size.width, middle, pills, widths, layoutDirection == LayoutDirection.Rtl)
        val main = at.main
        val round = at.r
        val flying = host.arrival
        val out = side.value
        val seen = small.value.coerceIn(0f, 1f)
        val smalls = pills.indices.mapNotNull { i ->
            // A primeira é o resto da grande de onde saiu; as outras aparecem ao lado dela.
            val alpha = if (i == 0) (if (out > 0.01f || flying != null) 1f else 0f) else seen
            if (alpha <= 0f) return@mapNotNull null
            val w = (widths[pills[i].key] ?: 0).toFloat()
            Rect(at.smallX[i], at.smallY, at.smallX[i] + w, at.smallY + smallHeight) to alpha
        }
        shadow(main, round, 1f)
        smalls.forEach { (rect, alpha) -> shadow(rect, smallRadius, alpha * 0.7f) }
        fill(main, round, 1f)
        smalls.forEach { (rect, alpha) -> fill(rect, smallRadius, alpha) }
        val glued = stick.value
        if (glued > 0.01f && pills.isNotEmpty()) glue(main, smalls.firstOrNull()?.first, glued)
        val line = Color.White.copy(alpha = 0.1f * (1f - glued.coerceIn(0f, 1f)))
        outline(main, round, line)
        smalls.forEach { (rect, alpha) -> outline(rect, smallRadius, line.copy(alpha = line.alpha * alpha)) }
        if (flying != null) logo(flying, main)
    }

    /** O logótipo que vem com a forma, do sítio que tinha na lista até ao que tem no que a ilha diz. */
    private fun DrawScope.logo(flying: IslandHost.Arrival, main: Rect) {
        val image = flying.tile ?: return
        val rtl = layoutDirection == LayoutDirection.Rtl
        val slot = host.slots.lastOrNull()?.takeIf { !it.leaving }
        val end = slot?.logoCentre() ?: Offset(px(37f), lineHeight / 2)
        // Contado do lado de onde se lê; de cima a baixo, da forma na partida ao cartão ou à linha na chegada.
        val endX = if (rtl && slot != null) slot.size.width - end.x else end.x
        val x = flying.flight.travel(flying.tileX, endX, tick)
        val y = flying.flight.travel(main.height / 2, end.y, tick)
        val width = flying.flight.travel(flying.tileWidth, with(density) { ISLAND_TILE.width.toPx() }, tick)
        val scale = width / image.width
        translate((if (rtl) main.right - x else main.left + x) - width / 2, main.top + y - image.height * scale / 2) {
            scale(scale, scale, Offset.Zero) { drawImage(image) }
        }
    }

    private fun DrawScope.fill(rect: Rect, r: Float, alpha: Float) = drawRoundRect(Color.Black, rect.topLeft, rect.size, CornerRadius(r), alpha = alpha)

    private fun DrawScope.outline(rect: Rect, r: Float, color: Color) {
        val inside = rect.deflate(edge.width / 2)
        if (color.alpha > 0.005f && inside.width > 0) drawRoundRect(color, inside.topLeft, inside.size, CornerRadius((r - edge.width / 2).coerceAtLeast(0f)), style = edge)
    }

    /** Uma sombra suave feita de anéis finos cada vez mais transparentes: sem desfocar nada, e só pinta a orla. */
    private fun DrawScope.shadow(rect: Rect, r: Float, strength: Float) {
        val down = px(4f)
        drawRoundRect(Color.Black, Offset(rect.left, rect.top + down), rect.size, CornerRadius(r), alpha = SHADOW * strength)
        for (i in 0 until RINGS) {
            val left = 1f - (i + 0.5f) / RINGS
            val grow = ring.width * (i + 0.5f)
            drawRoundRect(
                Color.Black, Offset(rect.left - grow, rect.top - grow + down), Size(rect.width + 2 * grow, rect.height + 2 * grow),
                CornerRadius(r + grow), alpha = SHADOW * strength * left * left, style = ring,
            )
        }
    }

    /** O pescoço entre a ponta da grande e a pequena que sai dela (ver [Island.neck]). */
    private fun DrawScope.glue(main: Rect, small: Rect?, glued: Float) {
        if (small == null) return
        val rtl = small.center.x < main.center.x
        val r1 = min(main.height, lineHeight) / 2
        val r2 = small.height / 2
        val x1 = if (rtl) main.left + r1 else main.right - r1
        val x2 = if (rtl) small.right - r2 else small.left + r2
        // Ainda dentro da grande, não há o que ligar.
        if ((x2 - x1) * (if (rtl) -1 else 1) <= 0) return
        val p = Island.neck(x1, main.top + r1, r1, x2, small.center.y, r2, glued) ?: return
        neck.rewind()
        neck.moveTo(p[0], p[1])
        neck.cubicTo(p[2], p[3], p[4], p[5], p[6], p[7])
        neck.lineTo(p[8], p[9])
        neck.cubicTo(p[10], p[11], p[12], p[13], p[14], p[15])
        neck.close()
        drawPath(neck, Color.Black)
    }

    private companion object {
        /** A sombra: quanto escurece junto à ilha, e em quantos anéis se apaga. */
        const val SHADOW = 0.36f
        const val RINGS = 14
    }
}

/** Um retângulo redondo dentro de uma camada: o que dela se vê. */
internal class Window(private val left: Float, private val top: Float, private val right: Float, private val bottom: Float, private val r: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(r)))
}
