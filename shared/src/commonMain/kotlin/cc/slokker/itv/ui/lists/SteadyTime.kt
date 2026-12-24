package cc.slokker.itv.ui.lists

/**
 * A conta da hora dos movimentos, em segundos; os instantes que recebe são em ns. Um frame demorado no meio de outros (o que se compõe com uma tecla) não faz
 * saltar o que se mexe: continua quase de onde estava. Parar um instante pouco se vê; um salto vê-se sempre.
 */
class SteadyTime(private var last: Long) {
    var time = 0.0
        private set

    /** A velocidade das animações do sistema (2: tudo demora o dobro). */
    var scale = 1f

    /** Quanto tempo passa de um frame para o seguinte: o do ecrã (que tanto pode estar a 60 como a 24 imagens por segundo), e o que tem passado. */
    var screen = 1e9 / 60
    private var usual = screen

    /** Nada se mexeu até agora: conta o tempo todo. */
    fun rest(nanos: Long) {
        pass(nanos, Double.MAX_VALUE)
        usual = screen
    }

    /** Um frame: anda o tempo que passou, até ao dobro do costume. Se forem todos demorados, o costume passa a ser esse. */
    fun frame(nanos: Long): Double {
        val step = nanos - last
        pass(nanos, 2 * usual)
        if (step > 0) usual += (step - usual) / 4
        return time
    }

    private fun pass(nanos: Long, most: Double) {
        if (nanos <= last) return
        time += minOf((nanos - last).toDouble(), most) / 1e9 / scale
        last = nanos
    }
}
