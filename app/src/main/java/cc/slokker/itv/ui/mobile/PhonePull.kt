package cc.slokker.itv.ui.mobile

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import cc.slokker.itv.ui.lists.MotionTime
import cc.slokker.itv.ui.morph.FrameClock
import cc.slokker.itv.ui.morph.PlayerPull
import cc.slokker.itv.ui.morph.Spot
import cc.slokker.itv.ui.tablet.StageShape

/**
 * O canal a dar no telemóvel: em grande, no mini-leitor, e a ir de um para o outro com o dedo. Os sítios e os movimentos são de [PlayerPull] (os mesmos do
 * iPhone); aqui está a hora, o dedo e o que o ecrã é ([PhoneStage] diz os sítios, e desenha). Enquanto se mexe nada se compõe: só muda onde está cada coisa,
 * o tamanho dela e quanto se vê, e isso pergunta-se ao desenhar.
 */
@Stable
internal class PhonePull {
    /** [full]: em ecrã inteiro, onde puxar só sai dele. [bar]: o mini-leitor, com a imagem dele em [small]. */
    data class Places(val full: Boolean, val big: Rect, val small: Rect, val bar: Rect)

    private val upright = PlayerPull()
    private val lying = PlayerPull()
    private val clock = FrameClock()

    /** Onde está a imagem, em grande e pequena. (Escreve-se ao medir.) */
    var places by mutableStateOf<Places?>(null)
        private set
    private val rules: PlayerPull get() = if (places?.full == true) lying else upright
    private val way: Float get() = places?.let { PlayerPull.way(it.big.spot(), it.small.spot()) } ?: 0f

    /** O dedo mexeu-a: pergunta-se outra vez onde está. */
    private var moved by mutableIntStateOf(0)

    /** Mexe-se, ou o dedo já está em cima dela: as duas páginas estão no ecrã, uma por trás da outra. */
    var near by mutableStateOf(false)
        private set

    /** Já se vê o mini-leitor, e já não se vê nada da página do canal (que então não fica com os toques da de trás). */
    var barSeen by mutableStateOf(false)
        private set
    var pageGone by mutableStateOf(false)
        private set

    /**
     * Sair do ecrã inteiro, e mudar de canal (1, o a seguir). [free]: não há nada aberto por cima. [zaps]: não há nada que só espere por uma resposta (de um
     * canal que não abre puxa-se só para o lado, para outro).
     */
    var leave: () -> Unit = {}
    var channel: (Int) -> Unit = {}
    var free: () -> Boolean = { true }
    var zaps: () -> Boolean = { true }

    /** Com as animações do sistema desligadas vai com o dedo, e ao largar já está no fim. */
    fun reduce(still: Boolean) {
        upright.still = still
        lying.still = still
    }

    fun lay(at: Places) {
        if (places == at) return
        if (places?.full != at.full) lying.snap(false)
        places = at
    }

    /** O que a app é agora: há um canal a dar, e está no mini-leitor. */
    private var playing = false
    private var isSmall = false

    /** A app mudou: a imagem vai para lá, se o dedo não a levou já. Um canal que acabou de se abrir ([video]) já lá está. */
    fun follow(video: Boolean, small: Boolean) {
        val opens = video && !playing
        playing = video
        if (!video || !opens && small == isSmall) return
        isSmall = small
        if (opens) {
            upright.snap(small)
            moved++
            rest()
        } else if (upright.small != small || upright.held) {
            near = true
            upright.go(small, clock.start())
        } else if (upright.rests(clock.time)) {
            rest()
        }
    }

    /** Corre enquanto isto estiver no ecrã. [arrived]: o dedo levou-a, e a app muda (só depois, em [follow], é que a página de onde veio sai do ecrã). */
    suspend fun moves(arrived: (small: Boolean) -> Unit) = clock.run { now ->
        val goes = !rules.held && !rules.rests(now)
        see(now)
        if (!goes && !rules.held) if (rules === upright && upright.small != isSmall) arrived(upright.small) else rest()
        goes
    }

    /** O dedo levou-a, e ela ainda vai a caminho: quem tocar agora (na página, ou no mini-leitor para o abrir) já tem a app como vai ficar. */
    fun settle(arrived: (small: Boolean) -> Unit) {
        if (playing && !upright.held && upright.small != isSmall) arrived(upright.small)
    }

    /** O dedo pousou e não puxou nada: a página escondida volta a sair do ecrã. true: já não há nada a esperar. */
    fun calm(): Boolean {
        if (near && !touched && !rules.held && rules.rests(clock.time) && upright.small == isSmall) rest()
        return !near
    }

    private fun rest() {
        near = false
        barSeen = upright.small
        pageGone = upright.small
    }

    private fun see(now: Double) {
        if (rules !== upright) return
        barSeen = upright.bar(now) > 0f
        pageGone = upright.small && !upright.held && upright.page(now) == 0f
    }

    // ---- O dedo ----

    private var touched = false

    /** O dedo que está na imagem também a pode puxar. */
    var loose = false
        private set

    /**
     * O dedo pousou em [at]. true: na imagem em grande, ou no mini-leitor, e a outra página desenha-se já, por trás. Em ecrã inteiro, a [edge] píxeis de
     * cima é do Android, que mostra as barras dele.
     */
    fun touch(at: Offset, edge: Float): Boolean {
        val here = places ?: return false
        if (!playing || here.full && at.y < edge) return false
        // (O mini-leitor é a barra toda, também com ela ainda a assentar.)
        val on = if (here.full) here.big.contains(at) else picture().contains(at) || barSeen && here.bar.translate(0f, above).contains(at)
        if (!on) return false
        loose = free()
        if (!loose) return zaps()
        touched = true
        near = true
        pageGone = false
        return true
    }

    /** O dedo já não está lá. (Se o sistema ficou com ele, como no Voltar, ela volta para onde estava.) */
    fun lift() {
        touched = false
        if (rules.held) rules.go(rules.small, clock.start())
    }

    /** Está no mini-leitor. */
    val isBar: Boolean get() = places?.full == false && upright.small && !upright.held

    fun grab() = rules.grab(clock.time)

    fun drag(by: Float) {
        rules.drag(by, way)
        moved++
        see(clock.time)
    }

    /** Largou-a, a andar a [speed] píxeis por segundo. (Contados na hora da mola, que com as animações do sistema mais lentas também anda mais devagar.) */
    fun drop(speed: Float) {
        val now = clock.start()
        val small = rules.drop(speed * MotionTime.scale, way, now)
        if (rules === lying && small) {
            // O ecrã inteiro sai já; se não puder (a janela é que é deitada), ela volta para o sítio.
            rules.go(false, now)
            leave()
        }
    }

    // ---- O que se vê (só se pergunta a pôr no sítio e a desenhar) ----

    private inline fun <T> now(ask: PlayerPull.(Double) -> T): T {
        moved
        return rules.ask(clock.now)
    }

    /** A imagem agora. */
    private fun picture(): Rect {
        val here = places ?: return Rect.Zero
        return now { picture(here.big.spot(), here.small.spot(), it) }.let { Rect(Offset(it.left, it.top), Size(it.width, it.height)) }
    }

    val page: Float get() = now { page(it) }

    /**
     * O que está escrito por baixo da imagem apaga-se antes do fundo, e a um quarto do caminho, onde largar já chega, não se vê nada: assim as duas
     * páginas não se leem uma por cima da outra.
     */
    val words: Float get() = ((page - WORDS) / (1 - WORDS)).coerceIn(0f, 1f)
    val behind: Float get() = now { behind(it) }
    val bar: Float get() = now { bar(it) }

    /** Os botões por cima da imagem: saem assim que ela começa a ir. */
    val hud: Float get() = (1 - now { value(it) } * HUD).coerceIn(0f, 1f)

    /** Quanto o que está por baixo da imagem já desceu com ela. */
    val under: Float get() = places?.let { picture().bottom - it.big.bottom } ?: 0f

    /** Quanto o mini-leitor ainda está acima do sítio dele. */
    val above: Float get() = places?.let { picture().center.y - it.small.center.y } ?: 0f

    /** Quanto a imagem ainda empurra para o lado o que está escrito ao lado dela. */
    fun aside(rtl: Boolean): Float {
        val here = places ?: return 0f
        return if (rtl) picture().left - here.small.left else picture().right - here.small.right
    }

    /**
     * A imagem, que se mede sempre como em grande e é a camada dela que anda e encolhe: a superfície do vídeo nunca muda. [round]: os cantos em pequena.
     * Com dois canais um por cima do outro ([two]) fica à vista o de cima.
     */
    fun GraphicsLayerScope.place(two: Boolean, round: Float) {
        val here = places ?: return
        val at = picture()
        if (at == here.big) return
        val small = maxOf(here.small.width / here.big.width, here.small.height / here.big.height)
        val scale = lerp(1f, small, now { value(it) })
        val left = at.center.x - here.big.width * scale / 2
        val top = if (two) at.top else at.center.y - here.big.height * scale / 2
        transformOrigin = TransformOrigin(0f, 0f)
        scaleX = scale
        scaleY = scale
        translationX = left - here.big.left
        translationY = top - here.big.top
        clip = true
        shape = StageShape(Rect(Offset((at.left - left) / scale, (at.top - top) / scale), Size(at.width / scale, at.height / scale)), now { round(round, it) } / scale)
    }

    private companion object {
        /** Os botões já não se veem a um quarto do caminho. */
        const val HUD = 4f

        /** Quanto ainda se vê do fundo da página quando o que está escrito nela acaba de se apagar. */
        const val WORDS = 0.7f
    }
}

private fun Rect.spot() = Spot(left, top, width, height)

/**
 * O dedo na imagem ou no mini-leitor: para baixo e para cima puxa-os, de lado muda de canal. Está por fora de tudo, onde nada se mexe. Quem está por cima da
 * imagem ouve-o primeiro: a barra do programa fica com ele, e um botão ou um toque só se perdem quando ele já anda. [arrived]: ver [PhonePull.settle].
 */
internal fun Modifier.pulls(pull: PhonePull, rtl: Boolean, arrived: (small: Boolean) -> Unit): Modifier = pointerInput(pull, rtl) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        pull.settle(arrived)
        if (!pull.touch(down.position, EDGE.toPx())) return@awaitEachGesture
        try {
            pulling(pull, rtl, down)
        } finally {
            pull.lift()
        }
    }
}

private val EDGE = 32.dp

private suspend fun AwaitPointerEventScope.pulling(pull: PhonePull, rtl: Boolean, down: PointerInputChange) {
    val slop = PlayerPull.SLOP.dp.toPx()
    val speed = VelocityTracker().apply { addPointerInputChange(down) }
    var from = down.position
    var upright: Boolean? = null
    while (true) {
        val finger = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
        if (finger == null || finger.isConsumed) return
        speed.addPointerInputChange(finger)
        val by = finger.position - down.position
        if (upright == null && by.getDistance() > slop) {
            upright = PlayerPull.upright(by.x, by.y)
            // (De lado, no mini-leitor, não é nada.)
            if (if (upright) !pull.loose else pull.isBar) return
            if (upright) pull.grab()
            // (Conta-se daí, e não de onde ele já vai: com a app ocupada, o que andou chega todo de uma vez.)
            from = down.position + by * (slop / by.getDistance())
        }
        if (upright == true) pull.drag(finger.position.y - from.y)
        if (upright != null) finger.consume()
        if (finger.pressed) continue
        when (upright) {
            true -> pull.drop(speed.calculateVelocity().y)
            false -> PlayerPull.channel(by.x, speed.calculateVelocity().x, size.width.toFloat(), rtl).let { if (it != 0) pull.channel(it) }
            null -> Unit
        }
        return
    }
}
