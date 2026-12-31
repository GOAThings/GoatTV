package cc.slokker.itv.data.stalker

import cc.slokker.itv.data.BadJson
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.JsonRows

/**
 * Os canais de um portal, juntados resposta a resposta (`get_all_channels` e as páginas dos géneros adultos) e lidos aos
 * poucos: cada canal traz uns 60 campos, e um portal de 60 000 manda 90 MB. Guardar o texto e a árvore dele acabava com
 * a memória da TV; assim só ficam os canais. Um canal repetido fica como veio da primeira vez.
 */
class StalkerChannels(private val channelName: (String) -> String) {
    private val seen = HashSet<String>()
    private val all = ArrayList<Channel>()

    /** Todos até agora (a mesma lista, que continua a crescer). */
    val list: List<Channel> get() = all

    /**
     * Junta os canais da resposta que [input] dá (enche o buffer e devolve quantos caracteres pôs, ou -1 no fim).
     * [endpoint]: o do portal, para os logótipos com caminho. [arrived]: chama-se de tantos em tantos canais.
     * Uma resposta que não é a de um portal dá [BadJson].
     */
    @Throws(BadJson::class)
    fun read(input: (CharArray) -> Int, endpoint: String, arrived: (List<Channel>) -> Unit = {}): StalkerPage {
        // O princípio da resposta: a recusa do portal vem em texto simples, ou numa lista vazia com ela ao lado.
        val head = StringBuilder()
        val noted = { buf: CharArray -> input(buf).also { n -> if (n > 0 && head.length < HEAD) head.appendRange(buf, 0, minOf(n, HEAD - head.length)) } }
        // (O resto do princípio pode ainda não ter chegado.)
        fun refused(): Boolean {
            val more = CharArray(HEAD)
            while (head.length < HEAD && noted(more) > 0) Unit
            return StalkerRules.refused(head)
        }
        var rows = 0
        val js = try {
            JsonRows(noted, KEYS).eachInJs(TOTALS) { c ->
                rows++
                val channel = StalkerRules.channel(c, all.size, endpoint, channelName)
                if (channel != null && seen.add(channel.key)) {
                    all += channel
                    if (all.size % ARRIVED_STEP == 0) arrived(all)
                }
            }
        } catch (e: BadJson) {
            if (rows == 0 && refused()) return StalkerPage(0, 0, 0, refused = true)
            throw e
        }
        if (rows == 0 && refused()) return StalkerPage(0, 0, 0, refused = true)
        if (js == null) throw BadJson()
        return StalkerPage(
            rows,
            total = js["total_items"]?.trim()?.toIntOrNull() ?: 0,
            perPage = js["max_page_items"]?.trim()?.toIntOrNull()?.takeIf { it > 0 } ?: rows,
        )
    }

    private companion object {
        const val HEAD = 4096
        const val ARRIVED_STEP = 500
        val KEYS = StalkerRules.CHANNEL_KEYS + StalkerRules.CMDS_URL
        val TOTALS = setOf("total_items", "max_page_items")
    }
}

/** O que uma resposta com canais disse: quantos trouxe, quantos há ao todo e por página. [refused]: o portal já não aceita o token. */
class StalkerPage(val rows: Int, val total: Int, val perPage: Int, val refused: Boolean = false) {
    /** Não há mais páginas depois desta, a [page] (a contar de 1). */
    fun last(page: Int): Boolean = rows == 0 || page.toLong() * perPage >= total
}
