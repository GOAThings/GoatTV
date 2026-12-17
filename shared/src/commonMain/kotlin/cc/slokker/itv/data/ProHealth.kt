package cc.slokker.itv.data

import kotlin.concurrent.Volatile

/**
 * Modo TV Pro: as fontes que falharam ("lista|canal" → quando, e quantas vezes seguidas), guardadas na TV (não vão para
 * a conta) para a próxima vez já começar pela que dá, em vez de esperar que a má caia outra vez. Uma fonte que falhou
 * não sai: passa para o fim da fila por um tempo que cresce com as vezes que falha ([PENALTIES_MS]: 30 min, 6 h, 3
 * dias), ou até a pessoa a escolher no painel das fontes. Uma falha só (o fornecedor foi abaixo um bocado, ou outro
 * aparelho da conta ocupou a única ligação) não deixa um canal na versão pior durante dias: meia hora depois, a melhor
 * volta a ser a primeira. Só conta como outra vez se voltar a falhar depois de cumprir o castigo, até [MEMORY_MS] depois
 * da última falha; passado isso, recomeça do princípio.
 *
 * Muitas vezes a falha é de uma versão inteira da lista (todos os "RTP 1 ᴴᴰ", "SIC ᴴᴰ"… de um fornecedor caem):
 * quando [VARIANT_FAILS] canais diferentes da mesma versão ([variantOf]: o que o nome tem além do canal) falharam na
 * mesma lista em [VARIANT_WINDOW_MS], todos os dessa versão passam para o fim, sem ter de falhar um a um (com o mesmo
 * castigo a crescer).
 *
 * O texto guardado ([encode]/[decode]) é uma linha por fonte: `<ms>\t<lista>|<canal>` (falhou uma vez) ou
 * `<ms>:<vezes>\t<lista>|<canal>`; as versões são `<lista>|~<versão>` (em baixo) e `<lista>|~<versão>~<canal>` (um
 * canal dela que falhou). As versões antigas só liam `<ms>`: saltam as linhas com vezes (ficam sem castigo, como antes
 * de falharem).
 */
class ProHealth(entries: Map<String, Long> = emptyMap()) {
    /** Uma falha: a última ([at], ms) e quantas vezes seguidas ([strikes], 1 = a primeira). */
    private class Mark(val at: Long, val strikes: Int)

    // Cópia nova a cada mudança: quem lê (a UI, o player) nunca vê o mapa a meio de uma escrita.
    @Volatile
    private var failed: Map<String, Mark> = LinkedHashMap<String, Mark>().apply { entries.forEach { (k, at) -> put(k, Mark(at, 1)) } }

    /**
     * A fonte [channelKey] de [playlistId] está em baixo (ainda a cumprir o castigo da última falha), ou a versão dela
     * ([channelName], ver [variantOf]) está nessa lista.
     */
    fun isDown(playlistId: String, channelKey: String, nowMs: Long, channelName: String? = null): Boolean {
        val map = failed
        fun penalized(k: String) = map[k]?.let { penalized(it, nowMs) } ?: false
        if (penalized(key(playlistId, channelKey))) return true
        val v = channelName?.let(::variantOf).orEmpty()
        return v.isNotEmpty() && penalized(variantKey(playlistId, v))
    }

    /** A fonte falhou agora (com [channelName], conta também para a versão dela). */
    fun markDown(playlistId: String, channelKey: String, nowMs: Long, channelName: String? = null) {
        val next = LinkedHashMap(failed)
        fun put(k: String) {
            val before = next.remove(k)
            next[k] = Mark(nowMs, strikesAfter(before, nowMs))
        }
        put(key(playlistId, channelKey))
        val v = channelName?.let(::variantOf).orEmpty()
        if (v.isNotEmpty()) {
            val prefix = variantKey(playlistId, v) + "~"
            // O canal que falhou só conta para a versão (não tem castigo próprio com esta chave).
            next.remove(prefix + channelKey)
            next[prefix + channelKey] = Mark(nowMs, 1)
            val fails = next.count { (k, m) -> k.startsWith(prefix) && nowMs - m.at in 0 until VARIANT_WINDOW_MS }
            if (fails >= VARIANT_FAILS) put(variantKey(playlistId, v))
        }
        // Não cresce sem fim: as mais antigas saem primeiro.
        while (next.size > MAX) next.remove(next.keys.first())
        failed = next
    }

    /**
     * A pessoa escolheu a fonte no painel: deixa de estar em baixo, e a versão dela também (a pessoa diz que dá).
     * Devolve true se mudou alguma coisa.
     */
    fun markUp(playlistId: String, channelKey: String, channelName: String? = null): Boolean {
        val v = channelName?.let(::variantOf).orEmpty()
        val keys = listOf(key(playlistId, channelKey)) +
            if (v.isNotEmpty()) failed.keys.filter { it == variantKey(playlistId, v) || it.startsWith(variantKey(playlistId, v) + "~") } else emptyList()
        if (keys.none { it in failed }) return false
        failed = LinkedHashMap(failed).apply { keys.forEach { remove(it) } }
        return true
    }

    /** "Limpar failovers": nenhuma fonte fica castigada. Devolve true se havia alguma. */
    fun clear(): Boolean {
        if (failed.isEmpty()) return false
        failed = LinkedHashMap()
        return true
    }

    /** O texto a guardar, sem as que já não contam ([MEMORY_MS] depois da última falha). */
    fun encode(nowMs: Long): String =
        failed.entries.filter { nowMs - it.value.at in 0 until MEMORY_MS }.joinToString("\n") { (k, m) ->
            if (m.strikes <= 1) "${m.at}\t$k" else "${m.at}:${m.strikes}\t$k"
        }

    private fun key(playlistId: String, channelKey: String) = "$playlistId|$channelKey"

    private fun variantKey(playlistId: String, variant: String) = "$playlistId|~$variant"

    companion object {
        /** Quanto tempo uma fonte fica no fim depois da 1.ª, 2.ª e 3.ª (ou mais) falha seguida: 30 min, 6 h, 3 dias. */
        val PENALTIES_MS = listOf(30L * 60 * 1000, 6L * 60 * 60 * 1000, 3L * 24 * 60 * 60 * 1000)

        /** Até quanto tempo depois da última falha uma nova conta como "outra vez" (e se guarda). */
        const val MEMORY_MS = 3L * 24 * 60 * 60 * 1000

        /** As falhas de canais da mesma versão que contam juntas para a versão toda ir para o fim. */
        const val VARIANT_WINDOW_MS = 6L * 60 * 60 * 1000

        private const val MAX = 500

        /** Quantos canais diferentes de uma versão têm de falhar na mesma lista para a versão toda ir para o fim. */
        const val VARIANT_FAILS = 2

        /** O castigo de quem falhou [strikes] vezes seguidas. */
        fun penaltyMs(strikes: Int): Long = PENALTIES_MS[(strikes - 1).coerceIn(0, PENALTIES_MS.size - 1)]

        private fun penalized(m: Mark, nowMs: Long) = nowMs - m.at in 0 until penaltyMs(m.strikes)

        /**
         * As vezes depois de uma falha agora, com a anterior [before]: a meio do castigo fica igual (ainda é a mesma
         * avaria, ex.: todas as fontes em baixo); depois dele, mas dentro de [MEMORY_MS], é mais uma; senão é a primeira.
         */
        private fun strikesAfter(before: Mark?, nowMs: Long): Int = when {
            before == null || nowMs - before.at !in 0 until MEMORY_MS -> 1
            penalized(before, nowMs) -> before.strikes
            else -> (before.strikes + 1).coerceAtMost(PENALTIES_MS.size)
        }

        /**
         * A versão de um canal numa lista: o que o nome tem além do canal, como está escrito ("SIC ᴴᴰ" → "ᴴᴰ",
         * "PT| RTP 1 FHD" → "FHD"); vazia se o nome é só o canal (aí não se junta nada: pode ser qualquer um).
         */
        fun variantOf(name: String): String =
            name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && ChannelMatch.parse(it).base.isEmpty() }.joinToString(" ")

        fun decode(text: String?, nowMs: Long): ProHealth {
            val marks = LinkedHashMap<String, Mark>()
            text.orEmpty().lineSequence().forEach { line ->
                val tab = line.indexOf('\t')
                if (tab <= 0) return@forEach
                val head = line.substring(0, tab)
                val colon = head.indexOf(':')
                val at = (if (colon < 0) head else head.substring(0, colon)).toLongOrNull() ?: return@forEach
                val strikes = if (colon < 0) 1 else head.substring(colon + 1).toIntOrNull()?.coerceIn(1, PENALTIES_MS.size) ?: return@forEach
                val key = line.substring(tab + 1)
                if ('|' in key && nowMs - at in 0 until MEMORY_MS) marks[key] = Mark(at, strikes)
            }
            return ProHealth().also { it.failed = marks }
        }
    }
}
