package cc.slokker.itv.ui.lists

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Onde a gota sai da cápsula: um canto de dentro redondo que toca nas duas sem bico nenhum, também quando a gota ainda mal se vê ou a cápsula já
 * só tem a altura dela. Assim as duas são uma forma só, com um contorno só.
 *
 * Medidas a contar do meio delas (de cima a baixo), e só o canto de cima: o de baixo é o espelho. Ângulos em graus como os dos arcos que se
 * desenham: 0 à direita, -90 em cima.
 */
class SoftJoin {
    /** O meio do círculo do canto, e o raio. */
    var x = 0f
        private set
    var y = 0f
        private set
    var r = 0f
        private set

    /** O arco dele que se desenha, da cápsula para a gota (anda para trás: [sweep] é negativo ou 0). */
    var from = 0f
        private set
    var sweep = 0f
        private set

    /** Até onde vai o arco da ponta da cápsula (que começa em -90), e de onde parte o da ponta da gota (que vai até 0). */
    var capsuleTo = 0f
        private set
    var dropFrom = 0f
        private set

    /**
     * [side]: o lado direito da cápsula, com [half] de altura para cada lado e os cantos com [round]; a gota vai até [end], com [dropHalf] e
     * [dropRound]; [soft]: o raio do canto. false: a gota é mais alta do que a cápsula, e não há onde lhe fazer um canto.
     */
    fun fit(side: Float, half: Float, round: Float, end: Float, dropHalf: Float, dropRound: Float, soft: Float): Boolean {
        if (dropHalf > half + 0.01f) return false
        r = soft.coerceAtLeast(0.01f)
        // Os meios das pontas redondas; por fora delas, o canto anda a [r] de distância.
        val ax = side - round
        val ay = round - half
        val bx = end - dropRound
        val by = dropRound - dropHalf
        val a = round + r
        val b = dropRound + r
        // Do lado a direito da cápsula ao cimo a direito da gota: o mais das vezes.
        x = side + r
        y = -(dropHalf + r)
        if (y < ay) x = ax + root(a * a - (y - ay) * (y - ay))
        if (x > bx) {
            // A gota ainda é só a ponta dela, uma bossa no lado da cápsula.
            x = side + r
            y = by - root(b * b - (x - bx) * (x - bx))
            if (y < ay) both(ax, ay, a, bx, by, b)
        }
        capsuleTo = if (y >= ay) 0f else degrees(y - ay, x - ax)
        dropFrom = if (x <= bx) -90f else degrees(y - by, x - bx)
        from = capsuleTo + 180
        sweep = (dropFrom + 180 - from).coerceAtMost(0f)
        return true
    }

    /** Entre as duas pontas redondas: onde se cruzam os círculos à volta delas, do lado de cima. */
    private fun both(ax: Float, ay: Float, a: Float, bx: Float, by: Float, b: Float) {
        val dx = bx - ax
        val dy = by - ay
        val d = sqrt(dx * dx + dy * dy).coerceAtLeast(0.001f)
        val along = ((d * d + a * a - b * b) / (2 * d)).coerceIn(-a, a)
        val away = root(a * a - along * along)
        x = ax + (along * dx + away * dy) / d
        y = ay + (along * dy - away * dx) / d
    }

    private fun root(v: Float) = sqrt(v.coerceAtLeast(0f))

    private fun degrees(dy: Float, dx: Float) = (atan2(dy, dx) * 180 / PI).toFloat().coerceIn(-90f, 0f)
}
