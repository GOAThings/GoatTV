package cc.slokker.itv.data

/**
 * A assinatura da conta Xtream (o `exp_date` do fornecedor): a página da lista diz até quando dura e, na última
 * semana, a app avisa uma vez ao abrir a lista. As mesmas regras no Android e na Apple.
 */
object SubscriptionRules {
    const val WARN_DAYS = 7
    private const val DAY_MS = 86_400_000L

    /** Acaba dentro de [WARN_DAYS] dias (e ainda não acabou: acabada, o fornecedor já recusa a conta). */
    fun endsSoon(expiresAtMs: Long, nowMs: Long): Boolean = expiresAtMs > nowMs && expiresAtMs - nowMs <= WARN_DAYS * DAY_MS
}
