package cc.slokker.itv.data

/**
 * Manter ← ou → no guia em grelha: salta um dia, para a mesma hora, e mais um a cada [EVERY_MS] enquanto se mantém. Conta-se de onde se estava ao
 * carregar ([press]): a tecla já andou um programa entretanto. Igual no Android e na Apple.
 */
class DayJump {
    private var from = 0L
    private var next = 0L

    /** Carregou-se na tecla às [at] ms, com o guia em [time]. */
    fun press(time: Long, at: Long) {
        from = time
        next = at + FIRST_MS
    }

    /**
     * Ainda carregada às [at] ms: a hora para onde saltar, ou null se não é para saltar agora. Sem um dia inteiro pela frente vai até onde o guia
     * guarda ([min] a [max]), um bocado antes do fim: mesmo no fim já não há programas.
     */
    fun held(forward: Boolean, at: Long, min: Long, max: Long): Long? {
        if (at < next) return null
        next = at + EVERY_MS
        val to = if (forward) minOf(from + DAY_MS, max - END_MS) else maxOf(from - DAY_MS, min)
        if (if (forward) to <= from else to >= from) return null
        from = to
        return to
    }

    companion object {
        const val FIRST_MS = 380L
        const val EVERY_MS = 800L
        const val DAY_MS = 86_400_000L
        private const val END_MS = 3_600_000L
    }
}
