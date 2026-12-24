package cc.slokker.itv.ui.lists

import kotlin.math.abs

/**
 * A roda dos canais: o escolhido fica sempre no meio, e do último passa-se ao primeiro. Com canais que cheguem, a roda não tem fim: a
 * posição continua a contar, e o canal que lá está é o resto da divisão. Com poucos, o mesmo canal via-se duas vezes: aí é uma lista com
 * princípio e fim, e a volta passa por todos.
 */
object ListWheel {
    /** Quantos canais tem de haver para a roda não ter fim (os que se veem ao mesmo tempo, e mais um de cada lado). */
    const val ENDLESS_FROM = 10

    fun endless(count: Int): Boolean = count >= ENDLESS_FROM

    /** Que canal está na posição [at]; −1 se não há nenhum. */
    fun item(at: Int, count: Int): Int = when {
        endless(count) -> at.mod(count)
        at in 0 until count -> at
        else -> -1
    }

    /** A posição um passo ([by] = ±1, ou mais) depois de [at]. */
    fun step(at: Int, by: Int, count: Int): Int = when {
        count <= 0 -> 0
        endless(count) -> at + by
        else -> (at + by).mod(count)
    }

    /** A posição do canal [index] mais perto de [at]. */
    fun nearest(at: Int, index: Int, count: Int): Int {
        if (!endless(count)) return index.coerceIn(0, (count - 1).coerceAtLeast(0))
        val turn = at - at.mod(count) + index
        return listOf(turn - count, turn, turn + count).minBy { abs(it - at) }
    }
}
