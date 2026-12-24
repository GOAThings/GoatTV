package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving
import cc.slokker.itv.ui.lists.Moving.Companion.ramp

/** Como está uma das fontes de um canal, enquanto se procura uma que dê. */
enum class SourceMark { WAITING, TRYING, FAILED, ON }

/** O caminho de fonte em fonte: quando uma falha, corre uma luz dela para a seguinte. Só os movimentos, com as horas em segundos. */
class SourceRoute {
    private var marks = emptyList<SourceMark>()
    private var changed = DoubleArray(0)

    /** Como estão todas agora. O que muda conta-se a partir de [now]. */
    fun mark(marks: List<SourceMark>, now: Double) {
        if (marks == this.marks) return
        val before = this.marks
        changed = DoubleArray(marks.size) { if (it < before.size && before[it] == marks[it]) changed[it] else now }
        this.marks = marks
    }

    /** Uma fonte só se vê a tentar quando a luz chega a ela. */
    fun shown(k: Int, now: Double): SourceMark {
        val mark = marks.getOrElse(k) { SourceMark.WAITING }
        return if (mark == SourceMark.TRYING && k > 0 && now - changed[k] < LIGHT * 0.8) SourceMark.WAITING else mark
    }

    /** O sinal da fonte [k] a saltar para o lugar. */
    fun pop(k: Int, now: Double): Float = if (k >= changed.size) 1f else Moving.spring(now - changed[k], 0.40f, 0.5f)

    /** Quanto a luz já andou da fonte [k] para a seguinte. */
    fun light(k: Int, now: Double): Float = if (marks.getOrNull(k) != SourceMark.FAILED) 0f else ramp(changed[k] + 0.02, changed[k] + LIGHT, now)

    fun rests(now: Double): Boolean = changed.all { now - it > 1.0 }

    private companion object {
        const val LIGHT = 0.25
    }
}
