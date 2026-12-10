package cc.slokker.itv.data

/**
 * A espera longa por mudanças na conta (`GET /api/goattv/wait?etag=…`): o servidor segura o pedido até a config mudar
 * (200 `{"etag"}`, o ETag que a próxima `/config` dá) ou até 55 s (204, pede-se de novo). As mesmas regras no Android e
 * na Apple; o site manda a mudança em menos de meio segundo, em vez de esperar que a pessoa volte à app.
 */
object LiveWait {
    /** O tempo de leitura do pedido: o servidor responde aos 55 s, com folga para a rede. */
    const val READ_TIMEOUT_MS = 70_000L

    /** 200: a config mudou (lê-se a `/config`). */
    const val CHANGED = 0
    /** 204: nada mudou nos 55 s; pede-se logo outra vez. */
    const val AGAIN = 1
    /** 401/403: sem sessão (até voltar a entrar); 404: servidor antigo (fica como antes, a reler ao voltar à app). */
    const val STOP = 2
    /** Outro erro ou sem rede: tenta de novo daqui a [retryDelayMs]. */
    const val RETRY = 3

    fun next(status: Int): Int = when (status) {
        200 -> CHANGED
        204 -> AGAIN
        401, 403, 404 -> STOP
        else -> RETRY
    }

    /** Depois de [failures] erros seguidos (1 = o primeiro): 5 s, 30 s, depois 2 min, cada um com ±20 % ([random] em 0..1). */
    fun retryDelayMs(failures: Int, random: Double): Long {
        val base = when {
            failures <= 1 -> 5_000L
            failures == 2 -> 30_000L
            else -> 120_000L
        }
        return (base * (0.8 + 0.4 * random.coerceIn(0.0, 1.0))).toLong()
    }
}
