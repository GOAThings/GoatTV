package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.SideIsland
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min

/** Um retângulo, nas medidas de quem desenha (a contar da esquerda e de cima). */
class Spot(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
}

/**
 * Um menu que é o próprio botão a crescer (o "Mais" do leitor), ou a linha de um canal: a forma preta sai dele, para cima ou para baixo, a
 * pílula branca trepa de lá de dentro até à linha escolhida, e as linhas aparecem a começar pela mais perto. O nome do botão fica no pé da
 * forma, a fazer de título. Ao fechar volta tudo para dentro do botão. Uma linha com escolhas passa ela a título, e as escolhas abrem-se da
 * mesma maneira na mesma forma ([turn]). A linha de um canal não é um botão ([plain]): a forma é logo preta, e a pílula nasce com as linhas.
 *
 * Aqui estão só os sítios e os movimentos, iguais em todas as apps, nas medidas de quem desenha e com as horas em segundos. As linhas
 * contam-se do botão para fora: a 0 é a mais perto dele.
 */
class GrowShape(private val look: Look) {
    /** As medidas: de uma linha à seguinte, a pílula, o que fica dos lados dela, antes e depois das linhas, por baixo do pé, e os cantos. */
    class Look(val pitch: Float, val pill: Float, val side: Float, val pad: Float, val foot: Float, val round: Float)

    /** O botão de onde sai, e os cantos dele. */
    private var from = Spot(0f, 0f, 0f, 0f)
    private var fromRound = 0f

    /** Sai de uma linha (um canal, com o nome dele), e não de um botão. */
    private var plain = false

    /** Cresce para cima. */
    var up = true
        private set

    /** A maior altura que pode ter. */
    private var room = 0f

    /** Quantas linhas tem agora, e a escolhida. */
    var rows = 0
        private set
    var chosen = 0
        private set

    /** Com as animações desligadas no sistema não há molas: aparece e desaparece. */
    var still = false

    /** O botão já tinha a pílula branca (com o comando): isto vê-se logo por cima dele, sem nascer. */
    var lit = false

    private val open = Moving()

    /** Aberta: onde começa, a largura e a altura. */
    private val start = Moving()
    private val wide = Moving()
    private val tall = Moving()

    /** A pílula: 0 no botão, 1 na linha [at]. */
    private val climb = Moving()
    private val at = Moving()

    /** Quanto as linhas já deslizaram para o lado do botão. */
    private val shift = Moving()

    /** O título de umas escolhas: quanto acima ou abaixo do pé ainda está. */
    private val carry = Moving()

    /** 1 havendo o que escolher; 0 com uma só frase no lugar das linhas ([bare]): aí a pílula não tem onde ficar. */
    private val picks = Moving()
    private var bare = false

    private var openedAt = FAR
    private var rowsAt = FAR
    private var leftAt = FAR
    private var turnedAt = FAR
    private var into = false

    /** Em quantas páginas já se entrou, umas dentro das outras. */
    private var depth = 0
    private var pressedAt = FAR
    private var checkedAt = FAR
    private var checked = 0

    /** Quando a pílula, já no pé, volta a trepar (ver [turn]). */
    private var climbsAt = FAR

    /** A fechar, ou fechada. */
    val closing: Boolean get() = open.to == 0f

    /** A altura com [count] linhas. Não cabendo todas, a última que se vê fica a meio: assim percebe-se que há mais. */
    fun height(count: Int): Float {
        val all = whole(count)
        if (all <= room) return all
        val shown = floor((room - foot) / look.pitch - 0.5f) + 0.5f
        return foot + shown.coerceAtLeast(1.5f) * look.pitch
    }

    private fun whole(count: Int): Float = foot + count * look.pitch + look.pad

    /** O que fica antes da primeira linha: o título e as folgas dele. */
    private val foot: Float get() = look.pad + from.height + look.foot

    /** Quanto as linhas podem deslizar: as que não cabem. */
    val most: Float get() = (whole(rows) - height(rows)).coerceAtLeast(0f)

    /**
     * Sai de [button] (com os cantos [round]) e fica em [left], com [width]; [room]: a maior altura. [chosen]: a linha onde a pílula para.
     * [bare]: não há (ainda) o que escolher, só o que se diz no lugar disso.
     */
    fun open(button: Spot, round: Float, left: Float, width: Float, up: Boolean, room: Float, rows: Int, chosen: Int, now: Double, plain: Boolean = false, bare: Boolean = false) {
        from = button
        fromRound = round
        this.plain = plain
        start.snap(left)
        wide.snap(width)
        this.up = up
        this.room = room
        this.rows = rows
        this.chosen = chosen.coerceIn(0, (rows - 1).coerceAtLeast(0))
        openedAt = now
        rowsAt = now
        leftAt = FAR
        turnedAt = FAR
        pressedAt = FAR
        checkedAt = FAR
        climbsAt = FAR
        into = false
        depth = 0
        this.bare = bare
        picks.snap(if (bare) 0f else 1f)
        at.snap(this.chosen.toFloat())
        tall.snap(height(rows))
        shift.snap(shown(this.chosen, 0f))
        carry.snap(0f)
        climb.snap(if (still || plain) 1f else 0f)
        open.snap(0f)
        if (still) {
            open.ease(1f, STILL, now)
        } else {
            opens(now)
            if (!plain) climb.go(1f, CLIMB, CLIMB_DAMPING, now, after = CLIMB_AFTER)
        }
    }

    /** Um menu alto demora mais e ressalta menos: com o tempo dos pequenos saltava do botão. */
    private fun opens(now: Double) {
        if (plain) return open.go(1f, PLAIN, PLAIN_DAMPING, now)
        val far = ((height(rows) / look.pitch - SHORT) / (LONG - SHORT)).coerceIn(0f, 1f)
        open.go(1f, mix(OPEN, OPEN_LONG, far), mix(OPEN_DAMPING, OPEN_LONG_DAMPING, far), now)
    }

    /** Ia a fechar-se e afinal volta a abrir: daqui onde está. */
    fun again(now: Double) {
        if (!closing) return
        leftAt = FAR
        rowsAt = now
        climbsAt = FAR
        if (still) return open.ease(1f, STILL, now)
        opens(now)
        climb.go(1f, CLIMB, CLIMB_DAMPING, now)
    }

    /** Fechada de todo, sem se mexer. */
    fun shut() {
        open.snap(0f)
        climb.snap(0f)
        climbsAt = FAR
    }

    /** A largura mudou, com o que as linhas dizem; [rows]: quantas são agora. [room]: a maior altura, que com o teclado do ecrã à vista é menor. */
    fun fit(left: Float, width: Float, rows: Int, now: Double, room: Float = this.room, bare: Boolean = this.bare) {
        if (closing) return
        if (bare != this.bare) {
            strip(bare, now)
            // As linhas só chegaram agora.
            if (!bare) rowsAt = now
        }
        if (left != start.to) if (still) start.snap(left) else start.go(left, TALL, TALL_DAMPING, now)
        if (width != wide.to) if (still) wide.snap(width) else wide.go(width, TALL, TALL_DAMPING, now)
        if (rows == this.rows && room == this.room) return
        this.rows = rows
        this.room = room
        if (still) tall.snap(height(rows)) else tall.go(height(rows), TALL, TALL_DAMPING, now)
        shift.snap(shift.to.coerceIn(0f, most))
        if (chosen >= rows) choose((rows - 1).coerceAtLeast(0), now)
    }

    private fun strip(bare: Boolean, now: Double) {
        this.bare = bare
        picks.ease(if (bare) 0f else 1f, STILL, now)
    }

    /** Volta para dentro do botão, que entretanto pode ter andado para o lado: está em [left], com [width]. */
    fun close(now: Double, left: Float = from.left, width: Float = from.width) {
        if (closing) return
        from = Spot(left, from.top, width, from.height)
        leftAt = now
        climbsAt = FAR
        if (still) {
            open.ease(0f, STILL, now)
        } else if (plain) {
            open.go(0f, PLAIN_BACK, PLAIN_BACK_DAMPING, now)
        } else {
            open.go(0f, CLOSE, CLOSE_DAMPING, now)
            climb.go(0f, CLIMB_BACK, 1f, now)
        }
    }

    /**
     * Outras [rows] no lugar destas, com a pílula na [row]. [into]: a linha escolhida passa a título e estas são as escolhas dela; senão
     * volta-se atrás, e o título sobe outra vez para a linha dele, que é a [row]. [depth]: em quantas páginas já se entrou, com esta.
     */
    fun turn(rows: Int, row: Int, into: Boolean, now: Double, depth: Int = if (into) 1 else 0, bare: Boolean = false) {
        val pill = pillHome(now)
        val old = rowTop(chosen, now)
        if (bare != this.bare) strip(bare, now)
        this.rows = rows
        this.into = into
        this.depth = depth
        chosen = row.coerceIn(0, (rows - 1).coerceAtLeast(0))
        shift.snap(shown(chosen, 0f))
        at.snap(chosen.toFloat())
        checkedAt = FAR
        turnedAt = now
        rowsAt = now + if (still) 0.0 else TURN
        if (still) {
            tall.snap(height(rows))
            carry.snap(0f)
            climb.snap(1f)
            return
        }
        tall.go(height(rows), TALL, TALL_DAMPING, now)
        // A pílula continua de onde está.
        val far = rowTop(chosen, now) - middle
        climb.snap(if (abs(far) < 1f) 1f else (pill - middle) / far)
        if (into) {
            // Desce com o título até ao pé, e trepa de lá para a escolha de agora.
            carry.snap(old - middle)
            carry.go(0f, CARRY, CARRY_DAMPING, now)
            climb.go(0f, CARRY, 1f, now)
            climbsAt = now + TURN
        } else {
            carry.snap(0f)
            carry.go(rowTop(chosen, now) - middle, CARRY, CARRY_DAMPING, now)
            climb.go(1f, CLIMB, CLIMB_DAMPING, now)
            climbsAt = FAR
        }
    }

    /** Em cada frame, antes de se desenhar: o que tem hora marcada. */
    fun tick(now: Double) {
        if (climbsAt == FAR || now < climbsAt) return
        climbsAt = FAR
        climb.go(1f, CLIMB, CLIMB_DAMPING, now)
    }

    /** A pílula vai para a linha [row]; se ela não se vê, as linhas deslizam até se ver. */
    fun choose(row: Int, now: Double) {
        if (row !in 0 until rows || row == chosen) return
        chosen = row
        if (still) at.snap(row.toFloat()) else at.go(row.toFloat(), PICK, PICK_DAMPING, now)
        val to = shown(row, shift.to)
        if (to != shift.to) if (still) shift.snap(to) else shift.go(to, SLIDE, 1f, now)
    }

    /** Carregou-se na linha escolhida: a pílula afunda e volta. */
    fun press(now: Double) {
        if (!still) pressedAt = now
    }

    /** O visto passou para a linha escolhida: salta para lá. */
    fun check(now: Double) {
        if (still) return
        checked = chosen
        checkedAt = now
    }

    /** O dedo, ou a roda do rato, desliza as linhas [by]; devolve o que se usou. */
    fun slide(by: Float): Float {
        val before = shift.to
        shift.snap((before + by).coerceIn(0f, most))
        return shift.to - before
    }

    /** Quanto as linhas têm de deslizar para se ver a [row] e um bocado da seguinte, estando em [now]. */
    private fun shown(row: Int, now: Float): Float {
        val far = (row + 1.5f) * look.pitch - (height(rows) - foot)
        val near = (row - 0.5f) * look.pitch
        return now.coerceAtMost(near).coerceAtLeast(far).coerceIn(0f, most)
    }

    // ---- Onde está cada coisa ----

    /** Quanto está aberta (passa um pouco de 1, e volta). */
    fun openness(now: Double): Float = if (still) 1f else open.value(now)

    /**
     * Quanto se vê de tudo isto por cima do botão: nasce num instante (com o dedo ou o rato ele não tinha a pílula branca) e desaparece
     * quando já tem outra vez o tamanho dele.
     */
    fun seen(now: Double): Float = when {
        still -> open.value(now).coerceIn(0f, 1f)
        closing -> (open.value(now) / GONE).coerceIn(0f, 1f)
        lit && !plain -> 1f
        else -> ramp(openedAt, openedAt + BORN, now)
    }

    fun left(now: Double): Float = mix(from.left, start.value(now), openness(now))
    fun width(now: Double): Float = mix(from.width, wide.value(now), openness(now)).coerceAtLeast(1f)
    fun right(now: Double): Float = left(now) + width(now)

    fun height(now: Double): Float = mix(from.height, tall.value(now), openness(now)).coerceAtLeast(1f)
    fun top(now: Double): Float = if (up) bottom(now) - height(now) else mix(from.top, from.top - look.foot, openness(now))
    fun bottom(now: Double): Float = if (up) mix(from.bottom, from.bottom + look.foot, openness(now)) else top(now) + height(now)

    /** Os cantos. */
    fun round(now: Double): Float = min(mix(fromRound, look.round, openness(now).coerceIn(0f, 1f)), min(width(now), height(now)) / 2)

    /** Quanto a sombra e a orla já se veem. */
    fun edge(now: Double): Float = openness(now).coerceIn(0f, 1f)

    /** Quanto a pílula branca já não está noutro sítio: só há uma, e é aqui. */
    fun taken(now: Double): Float = if (still) seen(now) else open.value(now).coerceIn(0f, 1f)

    /** O cimo da linha [row], com o que as linhas já deslizaram. */
    fun rowTop(row: Int, now: Double): Float = rowTop(row.toFloat(), now)

    private fun rowTop(row: Float, now: Double): Float {
        val slid = shift.value(now)
        val first = look.pad + from.height
        return if (up) from.bottom - first - look.pitch * (row + 1) + slid else from.top + first + look.pitch * row - slid
    }

    /** O cimo da pílula, ou do título, no sítio do botão. */
    private val middle: Float get() = from.top + (from.height - look.pill) / 2

    /** Entre onde as linhas se veem: do título à ponta. */
    fun bandTop(now: Double): Float = if (up) top(now) else from.bottom + look.pad / 2
    fun bandBottom(now: Double): Float = if (up) from.top - look.pad / 2 else bottom(now)

    /** Quanto a linha [row] está dentro do que se vê: as que deslizam para fora apagam-se nas pontas. */
    fun inside(row: Int, now: Double): Float {
        if (most <= 0f) return 1f
        val top = rowTop(row, now)
        return (min(top + look.pill - bandTop(now), bandBottom(now) - top) / look.pill).coerceIn(0f, 1f).let { it * it }
    }

    /** A linha que está em [y]; −1 se nenhuma. */
    fun rowAt(y: Float, now: Double): Int {
        if (y < bandTop(now) || y > bandBottom(now)) return -1
        val far = (y - rowTop(0, now)) / look.pitch
        val row = if (up) -floor(far).toInt() else floor(far).toInt()
        return if (row in 0 until rows) row else -1
    }

    /** Das linhas que há, a primeira e a última que se podem ver agora: com muitas, as outras nem se escrevem. */
    fun first(now: Double): Int = (floor(shift.value(now) / look.pitch).toInt() - 1).coerceAtLeast(0)
    fun last(now: Double): Int = first(now) + (room / look.pitch).toInt() + 3

    /** Quanto há de linhas escondidas do lado longe do botão ([far]) ou do lado dele. */
    fun hidden(far: Boolean, now: Double): Float = shift.value(now).let { if (far) most - it else it }.coerceAtLeast(0f)

    /** Quanto se vê da linha [row]: a abrir, nasce quando a ponta da forma passa por ela; depois nascem umas atrás das outras. Saem todas juntas. */
    fun rowSeen(row: Int, now: Double): Float {
        if (!still && !plain && rowsAt == openedAt) return passed(row, now) * said(now)
        // (As que ficaram para trás, por estarem deslizadas, não contam para a vez das outras.)
        val turn = if (still) 0.0 else (row - shift.value(now) / look.pitch).coerceAtLeast(0f) * STAGGER
        val born = if (still) ramp(rowsAt, rowsAt + STILL, now) else ramp(rowsAt + ROW + turn, rowsAt + ROW_SEEN + turn, now)
        return born * said(now)
    }

    private fun passed(row: Int, now: Double): Float {
        val whole = (tall.to - from.height).coerceAtLeast(1f)
        val here = ((foot + look.pitch * (row + 1) - shift.value(now) - from.height) / whole).coerceIn(0f, 1f)
        val seen = ((openness(now) - 0.9f * here) / (0.38f - 0.3f * here)).coerceIn(0f, 1f)
        return seen * seen * (3 - 2 * seen)
    }

    /** Quanto já se vê do campo onde se procura, no lugar do título da página dele: chega com a primeira linha. */
    fun fieldSeen(now: Double): Float = if (still) ramp(rowsAt, rowsAt + STILL, now) else ramp(rowsAt + ROW, rowsAt + ROW_SEEN, now)

    /** Quanto ainda se vê das linhas que saíram com [turn]. */
    fun oldSeen(now: Double): Float = if (turnedAt == FAR || still) 0f else (1 - ramp(turnedAt, turnedAt + LEAVE, now)) * said(now)

    /** O que está escrito sai antes da forma. */
    private fun said(now: Double): Float = if (leftAt == FAR || still) 1f else 1 - ramp(leftAt - 0.03, leftAt + LEAVE, now)

    /** O nome do botão, no pé: sai quando umas escolhas põem lá o título delas, e volta com ele. */
    fun wordSeen(now: Double): Float = when {
        turnedAt == FAR -> 1f
        depth == 0 -> ramp(turnedAt, turnedAt + LEAVE, now)
        depth == 1 && into -> (1 - ramp(turnedAt, turnedAt + LEAVE, now)).coerceAtLeast(leftOver(now))
        else -> leftOver(now)
    }

    /** O mesmo do título que está parado no pé, com páginas dentro de páginas: o da que se deixou, ou o da que se voltou a abrir. */
    fun footSeen(now: Double): Float =
        if (turnedAt == FAR || depth == 0 || depth == 1 && into) 0f else ramp(turnedAt, turnedAt + LEAVE, now).let { if (into) 1 - it else it } * (1 - leftOver(now))

    /** O título das escolhas: quanto se vê, e quanto acima (menos do que 0) ou abaixo do pé está. */
    fun titleSeen(now: Double): Float = if (turnedAt == FAR) 0f else if (into) 1 - leftOver(now) else 1 - ramp(turnedAt + LEAVE, turnedAt + 2 * LEAVE, now)
    fun titleShift(now: Double): Float = carry.value(now)

    /** A fechar a partir de umas escolhas, o título volta a ser o nome do botão. */
    private fun leftOver(now: Double): Float = if (leftAt == FAR) 0f else ramp(leftAt, leftAt + LEAVE, now)

    // ---- A pílula ----

    private fun sunk(now: Double) = SideIsland.bump(now - pressedAt) * PRESS

    private fun pillHome(now: Double) = mix(middle, rowTop(at.value(now), now), climb.value(now))

    private fun pillSide(now: Double) = mix(0f, look.side, openness(now).coerceIn(0f, 1f))

    private fun pillWide(now: Double) = (width(now) - 2 * pillSide(now)).coerceAtLeast(0f)

    fun pillTop(now: Double): Float = pillHome(now) + look.pill / 2 * sunk(now)
    fun pillHeight(now: Double): Float = look.pill * (1 - sunk(now))
    fun pillLeft(now: Double): Float = left(now) + pillSide(now) + pillWide(now) * sunk(now) / 2
    fun pillWidth(now: Double): Float = pillWide(now) * (1 - sunk(now))

    /** Com as linhas deslizadas pelo dedo, a pílula pode ter ido com a dela para fora. Sem um botão de onde sair, nasce e vai com as linhas. */
    fun pillSeen(now: Double): Float = picks.value(now) * mix(1f, inside(chosen, now), climb.value(now).coerceIn(0f, 1f)) * when {
        !plain || still -> 1f
        turnedAt == FAR -> rowSeen(chosen, now)
        else -> said(now)
    }

    /** O tamanho do visto da linha [row]: salta quando ela o ganha. */
    fun checkScale(row: Int, now: Double): Float = if (checkedAt == FAR || row != checked) 1f else Moving.spring(now - checkedAt - 0.03, 0.40f, 0.52f)

    /** Já voltou toda para dentro do botão. */
    fun closed(now: Double): Boolean = closing && open.value(now) < 0.004f && now - leftAt > LEAVE

    /** Nada se mexe. */
    fun rests(now: Double): Boolean =
        climbsAt == FAR && open.rests(now, 0.0005f) && climb.rests(now, 0.0005f) && carry.rests(now, 0.3f) && at.rests(now, 0.002f) &&
            start.rests(now, 0.3f) && wide.rests(now, 0.3f) && tall.rests(now, 0.3f) && shift.rests(now, 0.3f) && picks.rests(now, 0.01f) &&
            now - rowsAt > ROW_SEEN + min(rows.toFloat(), room / look.pitch) * STAGGER && now - pressedAt > 0.8 && now - checkedAt > 1.0

    private companion object {
        const val OPEN = 0.44f
        const val OPEN_DAMPING = 0.76f

        /** O mesmo com [LONG] linhas de altura (até [SHORT] é o de cima). */
        const val OPEN_LONG = 0.64f
        const val OPEN_LONG_DAMPING = 0.90f
        const val SHORT = 4f
        const val LONG = 12f
        const val CLOSE = 0.36f
        const val CLOSE_DAMPING = 0.96f

        /** O mesmo, a sair de uma linha. */
        const val PLAIN = 0.48f
        const val PLAIN_DAMPING = 0.78f
        const val PLAIN_BACK = 0.42f
        const val PLAIN_BACK_DAMPING = 0.86f
        const val CLIMB = 0.42f
        const val CLIMB_DAMPING = 0.80f
        const val CLIMB_AFTER = 0.04
        const val CLIMB_BACK = 0.34f
        const val PICK = 0.28f
        const val PICK_DAMPING = 0.86f
        const val SLIDE = 0.30f

        /** Quando a primeira linha começa a ver-se e se vê toda, e quanto cada uma espera pela de antes. */
        const val ROW = 0.07
        const val ROW_SEEN = 0.26
        const val STAGGER = 0.022
        const val LEAVE = 0.10

        const val BORN = 0.05
        const val GONE = 0.10f

        /** Umas linhas no lugar de outras. */
        const val TURN = 0.12
        const val TALL = 0.44f
        const val TALL_DAMPING = 0.80f
        const val CARRY = 0.30f
        const val CARRY_DAMPING = 0.92f

        const val PRESS = 0.04f
        const val STILL = 0.12f
        const val FAR = -1e6
    }
}
