package cc.slokker.itv.data

/**
 * Os grupos e canais de uma lista, para o site da conta os poder organizar (o servidor não descarrega as listas:
 * os fornecedores bloqueiam IPs de datacenter). A TV envia-o depois de carregar a lista, só quando o [hash] é
 * diferente do `index_hash` que a conta tem (ver PUT /api/goattv/playlists/{pid}/index). Igual no Android e na Apple:
 * o mesmo hash para a mesma lista, para as TVs não estarem sempre a substituir o índice umas das outras.
 */
class ChannelIndex private constructor(
    val hash: String,
    /** O hash só dos grupos e de que canais há em cada um: não muda quando só mudam os nomes, os números ou os logótipos. */
    val shape: String,
    private val categories: List<Category>,
    private val channels: List<Channel>,
) {

    /**
     * Vale a pena mandá-lo à conta, que tem o índice [accountHash]? Se só mudaram nomes (os canais de eventos mudam de
     * nome a toda a hora) e esta TV já mandou esta forma ([sentShape]) há menos de [RESEND_MS] ([sentAt]), não: numa
     * lista de dezenas de milhares de canais eram megabytes em cada arranque por causa de um jogo.
     */
    fun worthSending(accountHash: String?, sentShape: String?, sentAt: Long, now: Long): Boolean = when {
        hash == accountHash -> false
        accountHash == null || shape != sentShape -> true
        else -> now - sentAt !in 0 until RESEND_MS
    }

    /**
     * O corpo do pedido (JSON; o Android manda-o em gzip). [generatedAt]: segundos Unix. Só se monta aqui: quase
     * sempre o hash é igual ao da conta e não se manda nada, e numa lista de dezenas de milhares de canais montá-lo
     * em cada arranque levava segundos (e o GC parava a imagem).
     */
    fun body(generatedAt: Long): String = StringBuilder(channels.size * 160 + 1024).apply {
        append("{\"hash\":\"").append(hash).append("\",\"generated_at\":").append(generatedAt).append(",\"groups\":[")
        categories.forEachIndexed { i, c ->
            if (i > 0) append(',')
            append("{\"id\":")
            quote(c.id)
            append(",\"name\":")
            quote(c.name)
            append('}')
        }
        append("],\"channels\":[")
        channels.forEachIndexed { i, ch ->
            if (i > 0) append(',')
            append("{\"key\":")
            quote(ch.key)
            append(",\"name\":")
            quote(ch.name)
            append(",\"group\":")
            quote(ch.categoryId)
            append(",\"num\":").append(ch.num)
            logoOf(ch)?.let {
                append(",\"logo\":")
                quote(it)
            }
            epgOf(ch)?.let {
                append(",\"epg\":")
                quote(it)
            }
            append('}')
        }
        append("]}")
    }.toString()

    private fun StringBuilder.quote(s: String) {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c < ' ' -> append("\\u").append(c.code.toString(16).padStart(4, '0'))
            else -> append(c)
        }
        append('"')
    }

    companion object {
        /** Os limites do servidor. */
        private const val MAX_CHANNELS = 100_000
        private const val MAX_GROUPS = 10_000

        /** De quanto em quanto tempo se volta a mandar um índice onde só mudaram os nomes. */
        const val RESEND_MS = 12 * 3600_000L

        private fun logoOf(ch: Channel) = ch.logo?.takeIf { it.startsWith("http://") || it.startsWith("https://") }

        /** O id do guia: o site usa-o para emparelhar os canais com os da lista de reserva (ver ChannelMatch). */
        private fun epgOf(ch: Channel) = ch.epgId?.trim()?.takeIf { it.isNotEmpty() }

        /** O índice dos grupos [categories] e canais [channels] pela ordem do fornecedor; null se passar os limites do servidor. */
        fun of(categories: List<Category>, channels: List<Channel>): ChannelIndex? {
            if (channels.size > MAX_CHANNELS || categories.size > MAX_GROUPS) return null
            // O hash vem de um texto simples (uma linha por grupo e por canal), não do JSON, e não se junta em memória.
            val all = Sha1()
            val shape = Sha1()
            fun both(text: String) {
                all.add(text)
                shape.add(text)
            }
            for (c in categories) {
                both("g\t")
                both(c.id)
                both("\t")
                both(c.name)
                both("\n")
            }
            for (ch in channels) {
                all.add("c\t")
                both(ch.key)
                both("\t")
                all.add(ch.name)
                all.add("\t")
                both(ch.categoryId)
                all.add("\t")
                all.add(ch.num.toString())
                all.add("\t")
                logoOf(ch)?.let(all::add)
                all.add("\t")
                epgOf(ch)?.let(all::add)
                both("\n")
            }
            return ChannelIndex(Sha1.hex(all.finish()), Sha1.hex(shape.finish()), categories, channels)
        }
    }
}
