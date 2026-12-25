package cc.slokker.itv.ui.morph

import cc.slokker.itv.ui.lists.Moving.Companion.mix
import cc.slokker.itv.ui.lists.Moving.Companion.smooth
import kotlin.math.abs

/**
 * O vídeo dos tablets a ir com o dedo: puxado para baixo encolhe e fica no canto de baixo para onde o levaram; em ecrã inteiro, puxá-lo sai dele. Deslizar
 * para um lado muda de canal, como no telemóvel (ver [PlayerPull.channel]).
 *
 * Só as contas, iguais no iPad e no Android, nas medidas de quem desenha. [by]/[dx], [dy]: quanto o dedo andou desde que lhe pegou. O caminho ([way]) é
 * quanto ele tem de descer até a imagem ter o tamanho pequeno.
 */
object CornerPull {
    /** Com o canal na página dele: até ao meio do mini-leitor. */
    fun way(big: Spot, small: Spot): Float = (small.top + small.height / 2 - big.top - big.height / 2).coerceAtLeast(big.height * SHORTEST)

    /** Em ecrã inteiro o sítio dele na página fica mais acima: aí conta só quanto se puxou, num ecrã com [height]. */
    fun wayOut(height: Float): Float = height * OUT

    /** Quanto já está pequena, de 0 a 1. */
    fun done(dy: Float, way: Float): Float = if (way <= 0f) 0f else (dy / way).coerceIn(0f, 1f)

    /** Onde se vê: o meio vai com o dedo, e o tamanho vai do grande ao pequeno. Para cima quase não anda. */
    fun picture(big: Spot, small: Spot, dx: Float, dy: Float, way: Float): Spot {
        val k = done(dy, way)
        val width = mix(big.width, small.width, k)
        val height = mix(big.height, small.height, k)
        // (Para o lado só quando já desceu um pouco: ao princípio ainda não se sabe se é para mudar de canal.)
        val x = big.left + big.width / 2 + dx * smooth(k / LOOSE)
        val y = big.top + big.height / 2 + if (dy < 0f) dy * UP else dy
        return Spot(x - width / 2, y - height / 2, width, height)
    }

    /** Largou-a, a descer a [speed] por segundo: true, fica pequena; false, volta para onde estava. */
    fun stays(dy: Float, speed: Float, way: Float): Boolean {
        if (way <= 0f) return false
        val fast = speed / way
        return if (abs(fast) > PlayerPull.FLICK) fast > 0f && dy > 0f else dy > way * PlayerPull.ENOUGH
    }

    /** O lado em que fica: o do meio dela ao largar, com o embalo do dedo ([speed] por segundo). true: a metade esquerda de um espaço de [from] a [to]. */
    fun left(middle: Float, speed: Float, from: Float, to: Float): Boolean = middle + speed * THROW < (from + to) / 2

    /**
     * Da página do canal (0) para a de onde se veio (1), com a imagem a [done] do caminho. A primeira apaga-se quase toda antes de a outra se ver ([page],
     * [behind]): as duas ao mesmo tempo eram letras por cima de letras. Ao largar, é isto que acaba de andar.
     */
    fun turned(done: Float): Float = (done / PAGE).coerceIn(0f, 1f)
    fun page(turned: Float): Float = 1 - smooth(turned / GONE)
    fun behind(turned: Float): Float = smooth((turned - COMES) / (1 - COMES))

    private const val SHORTEST = 0.6f
    private const val OUT = 0.45f
    private const val LOOSE = 0.12f
    private const val UP = 0.08f
    private const val THROW = 0.18f
    private const val PAGE = 0.5f
    private const val GONE = 0.55f
    private const val COMES = 0.4f
}
