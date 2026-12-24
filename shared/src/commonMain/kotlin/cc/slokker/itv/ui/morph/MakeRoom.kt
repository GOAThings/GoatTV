package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.ramp
import cc.slokker.itv.ui.lists.SideIsland

/**
 * A imagem afasta-se para o lado e as escolhas ficam no preto que ela deixou (as legendas e o aspeto delas, o brilho e as cores): o que se
 * escolhe vê-se logo nela. A de agora está em grande; as outras, mais pequenas e mais apagadas.
 *
 * Só os sítios e os movimentos, com as horas em segundos.
 */
class MakeRoom {
    /** Com as animações desligadas no sistema a imagem muda logo de sítio. */
    var still = false

    /** A linha em que se está. */
    var chosen = 0
        private set

    private val part = Moving()
    private val at = Moving()
    private var openedAt = FAR
    private var leftAt = FAR
    private var pressedAt = FAR
    private var checkedAt = FAR

    val closing: Boolean get() = part.to == 0f

    fun open(chosen: Int, now: Double) {
        this.chosen = chosen
        // (Se ainda ia a voltar, os botões que já se viam saem daí onde estão.)
        openedAt = if (still) now else now - HUD * (1 - hud(now))
        leftAt = FAR
        checkedAt = FAR
        at.snap(chosen.toFloat())
        if (still) part.snap(1f) else part.go(1f, OPEN, OPEN_DAMPING, now)
    }

    /** A imagem no sítio dela, sem se mexer. */
    fun shut() {
        part.snap(0f)
        openedAt = FAR
    }

    fun close(now: Double) {
        if (closing) return
        leftAt = now
        if (still) part.snap(0f) else part.go(0f, CLOSE, CLOSE_DAMPING, now)
    }

    fun choose(row: Int, now: Double) {
        if (row == chosen) return
        chosen = row
        if (still) at.snap(row.toFloat()) else at.go(row.toFloat(), STEP, STEP_DAMPING, now)
    }

    /** O visto passou para outra linha. */
    fun check(now: Double) {
        if (!still) checkedAt = now
    }

    /** Quanto a imagem já se afastou (passa um pouco). */
    fun part(now: Double): Float = part.value(now)

    /** De [from] (o sítio dela) para [to] (o que tem ao lado). */
    fun between(from: Float, to: Float, now: Double): Float = mix(from, to, part(now))

    /** Os cantos da imagem, de [round] ao lado: arredondam-se logo ao sair. */
    fun round(round: Float, now: Double): Float = round * (part(now) * 3).coerceIn(0f, 1f)

    /** Quanto se veem os botões do leitor, que saem primeiro e voltam no fim, e quanto abaixo do sítio deles estão (de 1 a 0). */
    fun hud(now: Double): Float = when {
        openedAt == FAR -> 1f
        still -> if (closing) 1f else 0f
        else -> (1 - ramp(openedAt, openedAt + HUD, now) + (if (leftAt == FAR) 0f else ramp(leftAt + 0.35, leftAt + 0.60, now))).coerceIn(0f, 1f)
    }

    /** Quanto se vê da linha [row], e quanto ainda está para fora (de 1 a 0). */
    fun rowSeen(row: Int, now: Double): Float {
        val turn = if (still) 0.0 else row.coerceAtMost(8) * STAGGER
        val born = if (still) ramp(openedAt, openedAt + STILL, now) else ramp(openedAt + ROW + turn, openedAt + ROW_SEEN + turn, now)
        return born * (if (leftAt == FAR) 1f else 1 - ramp(leftAt - 0.02, leftAt + 0.16, now))
    }

    /** Quanto a linha [row] é a de agora: 1 é ela, 0 não. */
    fun near(row: Int, now: Double): Float = (1 - kotlin.math.abs(at.value(now) - row)).coerceIn(0f, 1f)

    fun rowScale(row: Int, now: Double): Float = mix(SMALL, 1f, near(row, now))
    fun rowAlpha(row: Int, now: Double): Float = rowSeen(row, now) * mix(DIM, 1f, near(row, now))

    fun checkScale(now: Double): Float = if (checkedAt == FAR) 1f else Moving.spring(now - checkedAt - 0.03, 0.40f, 0.52f)

    /** Um toque numa das bolas: afunda e volta. */
    fun press(now: Double) {
        if (!still) pressedAt = now
    }

    fun sunk(now: Double): Float = SideIsland.bump(now - pressedAt) * 0.10f

    fun closed(now: Double): Boolean = closing && part.value(now) < 0.002f && now - leftAt > (if (still) STILL.toDouble() else 0.62)

    fun rests(now: Double): Boolean =
        part.rests(now, 0.0004f) && at.rests(now, 0.002f) && now - openedAt > ROW_SEEN + 9 * STAGGER && now - leftAt > 0.7 && now - checkedAt > 1.0 && now - pressedAt > 0.8

    companion object {
        /** Quanto do ecrã a imagem tem ao lado, e o que fica livre à direita dela (partes da largura). */
        const val PICTURE = 736f / 1280
        const val EDGE = 36f / 1280

        /** Onde as escolhas começam, e os cantos da imagem, num ecrã com 1280 de largura. */
        const val WORDS = 64f / 1280
        const val ROUND = 30f

        private const val OPEN = 0.58f
        private const val OPEN_DAMPING = 0.88f
        private const val CLOSE = 0.56f
        private const val CLOSE_DAMPING = 0.94f
        private const val STEP = 0.34f
        private const val STEP_DAMPING = 0.86f
        /** Quanto demoram os botões do leitor a sair. */
        private const val HUD = 0.20
        private const val ROW = 0.16
        private const val ROW_SEEN = 0.44
        private const val STAGGER = 0.05
        private const val SMALL = 0.76f
        private const val DIM = 0.58f
        private const val STILL = 0.12f
        private const val FAR = -1e6
    }
}
