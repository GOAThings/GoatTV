package cc.slokker.itv.ui.lists

import cc.slokker.itv.ui.lists.Moving.Companion.mix

/**
 * Uma forma preta que voa de uma lista para a ilha dos avisos, e passa a ser ela: a gota da ilha ao lado, ou a linha da lista em cima.
 * Começa exatamente onde a lista a deixou ([left], [top], [width], [height]) e acaba onde a ilha se quer. As medidas são as de quem desenha.
 */
class IslandFlight(left: Float, top: Float, width: Float, height: Float, private val now: Double) {
    private val x = Moving(left + width / 2)
    private val y = Moving(top + height / 2)
    private val w = Moving(width)
    private val h = Moving(height)

    /** Quanto já fez do caminho (o logótipo vai com ele): 0 na lista, 1 na ilha; passa um pouco. */
    private val way = Moving(0f)
    private var going = false

    /** Para onde a ilha vai (o meio de cima, e o tamanho do que ela diz). Outra vez, a meio, muda o destino sem um salto. */
    fun go(centreX: Float, top: Float, width: Float, height: Float, now: Double) {
        x.go(centreX, SIDE, SIDE_DAMPING, now)
        w.go(width, SIDE, SIDE_DAMPING, now)
        y.go(top + height / 2, UP, UP_DAMPING, now)
        h.go(height, UP, UP_DAMPING, now)
        if (!going) way.go(1f, UP, UP_DAMPING, now)
        going = true
    }

    fun centreX(now: Double) = x.value(now)
    fun centreY(now: Double) = y.value(now)
    fun width(now: Double) = w.value(now).coerceAtLeast(1f)
    fun height(now: Double) = h.value(now).coerceAtLeast(1f)

    /** De onde estava na lista para onde fica na ilha. */
    fun travel(from: Float, to: Float, now: Double) = mix(from, to, way.value(now).coerceIn(0f, 1.05f))

    /** Quanto se vê do que a ilha diz: só depois de a forma ir a meio. */
    fun words(now: Double): Float = Moving.ramp(this.now + WORDS_FROM, this.now + WORDS_TO, now)

    /** Já pousou. */
    fun landed(now: Double): Boolean = going && x.rests(now, NEAR) && y.rests(now, NEAR) && w.rests(now, NEAR) && h.rests(now, NEAR) && way.rests(now, 0.002f)

    private companion object {
        const val SIDE = 0.56f
        const val SIDE_DAMPING = 0.86f
        const val UP = 0.50f
        const val UP_DAMPING = 0.92f
        const val WORDS_FROM = 0.12
        const val WORDS_TO = 0.38
        const val NEAR = 0.4f
    }
}
