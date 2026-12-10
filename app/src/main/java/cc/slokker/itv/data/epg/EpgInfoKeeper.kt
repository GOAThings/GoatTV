package cc.slokker.itv.data.epg

import cc.slokker.itv.data.EpgInfo
import cc.slokker.itv.data.EpgInfoRules

/**
 * Junta os detalhes dos programas de um guia dentro dos limites de [EpgInfoRules] (janela à volta de [nowMs] e total
 * de letras). As descrições e os géneros repetem-se muito (reposições, séries): fica uma só String de cada.
 */
internal class EpgInfoKeeper(private val nowMs: Long) {
    private var total = 0
    private val texts = HashMap<String, String>()

    fun wants(startMs: Long, endMs: Long): Boolean = total < EpgInfoRules.MAX_TOTAL && EpgInfoRules.wanted(startMs, endMs, nowMs)

    fun keep(info: EpgInfo?): EpgInfo? {
        if (info == null) return null
        val summary = info.summary?.let { d -> texts[d] ?: d.also { texts[d] = d; total += d.length } }
        val category = info.category?.let { c -> texts.getOrPut(c) { c } }
        return if (summary === info.summary && category === info.category) info else info.copy(summary = summary, category = category)
    }
}
