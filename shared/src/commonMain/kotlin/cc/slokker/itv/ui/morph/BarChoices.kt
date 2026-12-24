package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.SideIsland
import kotlin.math.abs
import kotlin.math.sign

/**
 * A barra do leitor a passar ela a ser as escolhas (o áudio, a qualidade): os outros botões fogem para os dois lados, o que se carregou vai
 * para o princípio e fica o título, com a seta de voltar, e as escolhas entram umas atrás das outras. A pílula branca estica-se do botão até à
 * de agora. Escolhida uma, o visto salta para ela e a barra volta sozinha ao que era ([backAt]); com Voltar, logo.
 *
 * Aqui estão só os sítios e os movimentos, nas medidas de quem desenha, com as horas em segundos. Conta-se do princípio da barra: em árabe a
 * app espelha-a.
 */
class BarChoices(private val look: Look) {
    /**
     * As medidas: onde fica o título ([inset]) e o que a seta de voltar ocupa antes dele ([chevron]); entre duas escolhas ([gap]), entre o título e
     * a primeira ([after]) e no fim da barra ([end]); quanto os outros botões se afastam ([shove], e mais [spread] por cada um que está entre eles),
     * e de onde as escolhas vêm ([come]) e para onde vão ([leave]).
     */
    class Look(
        val inset: Float, val chevron: Float, val gap: Float, val after: Float, val end: Float, val shove: Float, val spread: Float, val come: Float, val leave: Float,
    )

    /** O botão de onde isto sai: onde está e a largura, e onde começa o que tem lá dentro. */
    private var buttonX = 0f
    private var buttonWidth = 0f
    private var insideX = 0f

    private var bar = 0f
    private var title = 0f
    private var widths = FloatArray(0)
    private var starts = FloatArray(0)

    var chosen = 0
        private set

    /** Com as animações desligadas no sistema não há molas: uma coisa apaga-se e a outra aparece. */
    var still = false

    private val open = Moving()
    private val pillX = Moving()
    private val pillWide = Moving()
    private val shift = Moving()

    private var openedAt = FAR
    private var comesAt = FAR
    private var leftAt = FAR
    private var turnedAt = FAR
    private var pressedAt = FAR
    private var checkedAt = FAR

    /** Ainda não se sabe o tamanho das escolhas (acabaram de mudar). */
    private var waiting = false

    /** A primeira que se via ao chegarem: é por ela que começam a entrar. */
    private var first = 0

    /** Quando a barra volta ao que era sozinha; muito longe: não volta. */
    var backAt = NEVER
        private set

    /** A voltar ao que era, ou já lá. */
    val closing: Boolean get() = open.to == 0f

    /** Sai do botão em [x], com [width]; o que está escrito nele começa em [inside]. */
    fun open(x: Float, width: Float, inside: Float, chosen: Int, now: Double) {
        buttonX = x
        buttonWidth = width
        insideX = inside
        this.chosen = chosen
        openedAt = now
        comesAt = now
        leftAt = FAR
        turnedAt = FAR
        pressedAt = FAR
        checkedAt = FAR
        backAt = NEVER
        waiting = true
        shift.snap(0f)
        pillX.snap(x)
        pillWide.snap(width)
        open.snap(0f)
        if (still) open.ease(1f, STILL, now) else open.go(1f, OPEN, OPEN_DAMPING, now)
    }

    /** Ia a voltar ao que era e afinal são outra vez as escolhas: daqui onde está. */
    fun again(now: Double) {
        if (!closing) return
        leftAt = FAR
        comesAt = now
        if (still) return open.ease(1f, STILL, now)
        open.go(1f, OPEN, OPEN_DAMPING, now)
        follow(0.0, now)
    }

    /** A barra de sempre, sem se mexer. */
    fun shut() {
        open.snap(0f)
        backAt = NEVER
    }

    /** Outras escolhas no lugar destas (o atraso do som), com o título delas. */
    fun turn(chosen: Int, now: Double) {
        this.chosen = chosen
        turnedAt = now
        comesAt = now + if (still) 0.0 else TURN
        checkedAt = FAR
        backAt = NEVER
        waiting = true
    }

    /** O tamanho da barra, do título e de cada escolha: assim que se medem, e sempre que mudem. true: alguma coisa vai mexer-se. */
    fun lay(bar: Float, title: Float, widths: FloatArray, now: Double): Boolean {
        if (closing || !waiting && bar == this.bar && title == this.title && widths.contentEquals(this.widths)) return false
        this.bar = bar
        this.title = title
        this.widths = widths
        var x = bandStart + look.after
        starts = FloatArray(widths.size) { i -> x.also { x += widths[i] + look.gap } }
        chosen = chosen.coerceIn(0, (widths.size - 1).coerceAtLeast(0))
        val was = shift.to
        val to = shown(chosen, if (waiting) 0f else was)
        // A pílula conta-se com as escolhas, que deslizam: vista daqui, continua onde estava.
        if (to != was) pillX.snap(pillX.value(now) + to - was)
        shift.snap(to)
        if (waiting) first = starts.indices.firstOrNull { starts[it] + widths[it] - to > bandStart } ?: 0
        follow(if (waiting && turnedAt == FAR) FOLLOW_AFTER else 0.0, now)
        waiting = false
        return true
    }

    private fun follow(after: Double, now: Double, response: Float = FOLLOW, damping: Float = FOLLOW_DAMPING) {
        if (chosen !in starts.indices) return
        if (still) {
            pillX.snap(starts[chosen])
            pillWide.snap(widths[chosen])
        } else {
            pillX.go(starts[chosen], response, damping, now, after)
            pillWide.go(widths[chosen], response, damping, now, after)
        }
    }

    /** A pílula vai para a escolha [at], e a barra deixa de voltar sozinha. */
    fun choose(at: Int, now: Double) {
        backAt = NEVER
        if (at !in starts.indices || at == chosen) return
        chosen = at
        follow(0.0, now, STEP, STEP_DAMPING)
        val to = shown(at, shift.to)
        if (to != shift.to) if (still) shift.snap(to) else shift.go(to, SLIDE, 1f, now)
    }

    /** Carregou-se na de agora: a pílula afunda, o visto salta para lá, e a barra volta ao que era daí a um segundo. */
    fun pick(now: Double) {
        if (!still) {
            pressedAt = now
            checkedAt = now
        }
        backAt = now + STAYS
    }

    /** A barra volta ao que era. */
    fun close(now: Double) {
        if (closing) return
        leftAt = now
        backAt = NEVER
        if (still) {
            open.ease(0f, STILL, now)
            return
        }
        open.go(0f, OPEN, CLOSE_DAMPING, now)
        pillX.go(buttonX + shift.to, FOLLOW, BACK_DAMPING, now, FOLLOW_AFTER)
        pillWide.go(buttonWidth, FOLLOW, BACK_DAMPING, now, FOLLOW_AFTER)
        // (O que ia a deslizar fica onde está: a pílula conta com isso.)
        shift.snap(shift.to)
    }

    /** O dedo, ou a roda do rato, desliza as escolhas [by]; devolve o que se usou. */
    fun slide(by: Float): Float {
        if (closing) return 0f
        val before = shift.to
        shift.snap((before + by).coerceIn(0f, most))
        return shift.to - before
    }

    /** Quanto as escolhas podem deslizar: as que não cabem. */
    val most: Float get() = if (starts.isEmpty()) 0f else (starts.last() + widths.last() + look.end - bar).coerceAtLeast(0f)

    /** Quanto têm de deslizar para se ver a [at] e um bocado da seguinte. */
    private fun shown(at: Int, now: Float): Float {
        if (at !in starts.indices) return 0f
        val far = starts[at] + widths[at] + look.end + look.come - bar
        val near = starts[at] - bandStart - look.come / 2
        return now.coerceAtMost(near).coerceAtLeast(far.coerceAtMost(starts[at] - bandStart)).coerceIn(0f, most)
    }

    // ---- Onde está cada coisa ----

    /** Quanto a barra já é a das escolhas. */
    fun openness(now: Double): Float = open.value(now).coerceIn(0f, 1f)

    /** Um botão a [d] botões do que se carregou (menos do que 0: antes dele): quanto se vê, e quanto se afastou. */
    fun otherSeen(now: Double): Float = (1 - openness(now) * (if (still) 1f else AWAY)).coerceIn(0f, 1f)
    fun otherShift(d: Int, now: Double): Float = if (still) 0f else sign(d.toFloat()) * (1 - otherSeen(now)) * (look.shove + look.spread * abs(d))

    /** O título: onde começa a seta dele, e quanto ela se vê. */
    fun titleX(now: Double): Float = mix(insideX - look.chevron, look.inset, if (still) 1f else open.value(now))
    fun chevronSeen(now: Double): Float = openness(now)

    /** O título de agora, e o de antes, quando as escolhas mudam. */
    fun titleSeen(now: Double): Float = if (turnedAt == FAR) 1f else ramp(turnedAt + 0.04, turnedAt + TURN_SEEN, now)
    fun oldTitleSeen(now: Double): Float = if (turnedAt == FAR) 0f else 1 - ramp(turnedAt, turnedAt + LEAVE, now)

    /** Onde as escolhas começam a ver-se (a seguir ao título). */
    val bandStart: Float get() = look.inset + title + look.gap / 2

    /** A escolha [at]: onde começa, quanto se vê, e quanto ainda lhe falta andar. */
    fun optionX(at: Int, now: Double): Float = starts.getOrElse(at) { 0f } - shift.value(now) + (1 - optionSeen(at, now)) * (if (still) 0f else if (leftAt == FAR) look.come else look.leave)
    fun optionSeen(at: Int, now: Double): Float {
        if (waiting) return 0f
        val turn = (at - first).coerceIn(0, MOST_TURNS) * STAGGER
        val born = if (still) ramp(comesAt, comesAt + STILL, now) else ramp(comesAt + COME + turn, comesAt + COME_SEEN + turn, now)
        return born * said(now)
    }

    /** As escolhas de antes, quando mudam. */
    fun oldSeen(now: Double): Float = if (turnedAt == FAR || still) 0f else 1 - ramp(turnedAt, turnedAt + LEAVE, now)

    private fun said(now: Double): Float = if (leftAt == FAR) 1f else 1 - ramp(leftAt - 0.02, leftAt + LEAVE, now)

    /** Quanto a escolha [at] está à vista: as que deslizam para trás do título apagam-se. */
    fun inside(at: Int, now: Double): Float = (1 + (optionX(at, now) - bandStart) / (look.after * 0.8f)).coerceIn(0f, 1f)

    /** A escolha que está em [x]; −1 se nenhuma. */
    fun optionAt(x: Float, now: Double): Int = starts.indices.firstOrNull { x >= optionX(it, now) - look.gap / 2 && x < optionX(it, now) + widths[it] + look.gap / 2 } ?: -1

    /** Quanto ainda há escondido no princípio e no fim. */
    fun hidden(end: Boolean, now: Double): Float = shift.value(now).let { if (end) most - it else it }.coerceAtLeast(0f)

    private fun sunk(now: Double) = SideIsland.bump(now - pressedAt) * PRESS

    fun pillX(now: Double): Float = pillX.value(now) - shift.value(now) + pillWide.value(now) * sunk(now) / 2
    fun pillWidth(now: Double): Float = (pillWide.value(now) * (1 - sunk(now))).coerceAtLeast(0f)

    /** Quanto a pílula afundou. */
    fun pillSunk(now: Double): Float = sunk(now)

    /** Num botão que não tinha a pílula (com o dedo ou o rato), ela nasce num instante; ao voltar a ele, apaga-se. */
    fun pillSeen(now: Double): Float = when {
        widths.isEmpty() -> 0f
        still -> openness(now)
        closing -> (open.value(now) / GONE).coerceIn(0f, 1f)
        else -> ramp(openedAt, openedAt + BORN, now) * inside(chosen, now)
    }

    /** O tamanho do visto da escolha de agora: salta quando muda. */
    fun checkScale(now: Double): Float = if (checkedAt == FAR) 1f else Moving.spring(now - checkedAt - 0.03, 0.40f, 0.52f)

    /** Já é outra vez a barra de sempre. */
    fun closed(now: Double): Boolean = closing && open.value(now) < 0.004f && now - leftAt > LEAVE

    /** Nada se mexe. */
    fun rests(now: Double): Boolean =
        !waiting && open.rests(now, 0.0005f) && pillX.rests(now, 0.3f) && pillWide.rests(now, 0.3f) && shift.rests(now, 0.3f) &&
            now - comesAt > COME_SEEN + MOST_TURNS * STAGGER && now - pressedAt > 0.8 && now - checkedAt > 1.0

    companion object {
        const val NEVER = 1e12
        private const val FAR = -1e6

        private const val OPEN = 0.44f
        private const val OPEN_DAMPING = 0.84f
        private const val CLOSE_DAMPING = 0.88f

        /** A pílula atrás da barra. */
        private const val FOLLOW = 0.46f
        private const val FOLLOW_DAMPING = 0.80f
        private const val BACK_DAMPING = 0.86f
        private const val FOLLOW_AFTER = 0.02
        private const val STEP = 0.30f
        private const val STEP_DAMPING = 0.84f
        private const val SLIDE = 0.34f

        /** Os outros botões já lá não estão a meio do caminho. */
        private const val AWAY = 2.1f
        private const val COME = 0.10
        private const val COME_SEEN = 0.34
        private const val STAGGER = 0.045
        private const val MOST_TURNS = 7
        private const val LEAVE = 0.14
        private const val TURN = 0.02
        private const val TURN_SEEN = 0.24

        /** Quanto a barra espera, escolhida uma coisa, até voltar ao que era. */
        private const val STAYS = 1.0
        private const val BORN = 0.05
        private const val GONE = 0.10f
        private const val PRESS = 0.05f
        private const val STILL = 0.12f
    }
}
