package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.SideIsland
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Uma lista em que se pega numa linha para a mudar de sítio: a pílula branca (que é a linha em que se está) levanta-se com ela, e as outras
 * abrem-lhe caminho. Só os sítios e os movimentos, contados em linhas, com as horas em segundos.
 */
class LiftList {
    /** Com as animações desligadas no sistema tudo muda logo de sítio. */
    var still = false

    /** A linha em que se está; pode passar da última (os botões por baixo da lista são de quem a tem). */
    var chosen = 0
        private set

    /** A linha está na mão. */
    var lifted = false
        private set

    private var keys = emptyList<String>()
    private val places = HashMap<String, Moving>()
    private val pill = Moving()
    private val held = Moving()
    private var pressedAt = FAR

    /** As linhas, pela ordem de agora: as que mudaram de lugar vão para lá. */
    fun lay(keys: List<String>, now: Double) {
        if (keys == this.keys) return
        val at = this.keys.getOrNull(chosen)
        this.keys = keys
        places.keys.retainAll(keys.toSet())
        keys.forEachIndexed { i, key ->
            val place = places[key]
            when {
                place == null -> places[key] = Moving(i.toFloat())
                place.to == i.toFloat() -> {}
                still || lifted && key == at && dragged -> place.snap(i.toFloat())
                else -> place.go(i.toFloat(), MOVE, MOVE_DAMPING, now)
            }
        }
        // A que está na mão leva a pílula com ela.
        if (lifted && at != null) keys.indexOf(at).takeIf { it >= 0 }?.let { choose(it, now) }
    }

    fun choose(row: Int, now: Double) {
        if (row == chosen && pill.to == row.toFloat()) return
        chosen = row
        if (still || dragged) pill.snap(row.toFloat()) else pill.go(row.toFloat(), if (lifted) MOVE else SlidingPill.STEP, if (lifted) MOVE_DAMPING else SlidingPill.STEP_DAMPING, now)
    }

    /** Pegar na linha em que se está, ou pousá-la. */
    fun lift(on: Boolean, now: Double) {
        if (lifted == on) return
        lifted = on
        // Larga-se onde está, e daí vai para o lugar dela.
        if (dragged) for (it in listOfNotNull(keys.getOrNull(chosen)?.let(places::get), pill)) {
            it.snap(it.value(now) + drag)
            if (still) it.snap(chosen.toFloat()) else it.go(chosen.toFloat(), MOVE, MOVE_DAMPING, now)
        }
        drag = 0f
        dragged = false
        if (still) held.snap(if (on) 1f else 0f) else if (on) held.go(1f, 0.28f, 0.7f, now) else held.go(0f, 0.30f, 0.8f, now)
    }

    /** Quanto a linha que se arrasta (com o dedo ou o rato) está fora do lugar dela, em linhas. */
    private var drag = 0f
    private var dragged = false

    /** A arrastar: [by] linhas mais para baixo. Devolve quantos lugares muda (−1, 0 ou 1). */
    fun drag(by: Float): Int {
        dragged = true
        val lowest = keys.size - 1f - chosen
        drag = (drag + by).coerceIn(-chosen - 0.4f, lowest + 0.4f)
        val step = drag.coerceIn(-1f, 1f).roundToInt()
        if (abs(drag) < 0.5f || chosen + step !in keys.indices) return 0
        drag -= step
        return step
    }

    /** Carregou-se. */
    fun press(now: Double) {
        if (!still) pressedAt = now
    }

    fun sunk(now: Double): Float = SideIsland.bump(now - pressedAt) * 0.03f

    /** Onde está a linha [key], e onde está a pílula. */
    fun place(key: String, now: Double): Float {
        val at = places[key]?.value(now) ?: return 0f
        return if (dragged && keys.getOrNull(chosen) == key) at + drag else at
    }

    fun pill(now: Double): Float = pill.value(now) + if (dragged) drag else 0f

    /** Quanto a linha da mão já se levantou. */
    fun held(now: Double): Float = held.value(now)

    /** A linha [key], a trocar de lugar com a que passa por cima dela, apaga-se um pouco a meio. */
    fun dim(key: String, now: Double): Float {
        val place = places[key] ?: return 1f
        if (keys.getOrNull(chosen) == key) return 1f
        val off = abs(place.value(now) - place.to).coerceIn(0f, 1f)
        return if (off < 0.02f) 1f else mix(1f, 0.55f, sin(PI.toFloat() * off))
    }

    fun rests(now: Double): Boolean =
        places.values.all { it.rests(now, 0.003f) } && pill.rests(now, 0.003f) && held.rests(now, 0.004f) && now - pressedAt > 0.8

    private companion object {
        const val MOVE = 0.38f
        const val MOVE_DAMPING = 0.80f
        const val FAR = -1e6
    }
}
