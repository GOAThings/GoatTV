package cc.slokker.itv.data

import kotlin.math.abs

// Um só horário por canal. Muitos fornecedores juntam no mesmo guia dois ou mais horários do mesmo canal, de origens
// diferentes: vêm um a seguir ao outro no ficheiro, iguais ou com uns minutos de diferença, e na grelha os programas ficavam
// uns por cima dos outros (num guia a sério, em 1354 de 3184 canais). O mesmo no Swift, com os mesmos testes: OneSchedule.swift.

/** Dois programas que se pisam até este tanto são só horas mal acertadas: o primeiro acaba quando o outro começa. */
private const val SLACK = 5 * 60_000L

/** Um programa deste tamanho para cima pode ser só um tapa-buracos ("Pausa na programação"). */
private const val LONG = 3 * 3_600_000L

private val EpgEntry.length: Long get() = endMs - startMs

/** Quanto se podem pisar estes dois: nos programas curtos, menos do que nos outros. */
private fun slack(a: EpgEntry, b: EpgEntry): Long = minOf(SLACK, a.length / 4, b.length / 4)

/**
 * O horário do canal, por ordem e sem programas ao mesmo tempo, a partir dos programas como vêm no guia: fica o primeiro
 * horário, e os outros só enchem as horas que ele não tem. Se já é assim, devolve a própria lista.
 */
fun List<EpgEntry>.oneSchedule(): List<EpgEntry> {
    if ((1 until size).all { this[it].startMs > this[it - 1].startMs && this[it].startMs >= this[it - 1].endMs }) return this
    val late = fillers()
    val out = ArrayList<EpgEntry>(size)
    val run = ArrayList<EpgEntry>()
    for (i in indices) {
        // As horas voltaram atrás: começa outro horário.
        if (i > 0 && this[i].startMs < this[i - 1].startMs) {
            join(out, untangled(run))
            run.clear()
        }
        if (i !in late && this[i].length > 0) run += this[i]
    }
    join(out, untangled(run))
    for (i in late) {
        val p = this[i]
        val at = out.firstAfter(p.startMs)
        if (at > 0 && out[at - 1].endMs > p.startMs) continue
        val end = if (at < out.size) minOf(p.endMs, out[at].startMs) else p.endMs
        if (end - p.startMs >= SLACK) out.add(at, p.copy(endMs = end))
    }
    return out
}

/** Um horário só, sem os programas que se pisam dentro dele ([run], por ordem de início). */
private fun untangled(run: List<EpgEntry>): List<EpgEntry> {
    val out = ArrayList<EpgEntry>(run.size)
    for (i in run.indices) {
        val p = run[i]
        val k = out.lastOrNull()
        if (k == null || p.startMs >= k.endMs) {
            out += p
            continue
        }
        val slack = slack(k, p)
        val endTogether = abs(p.endMs - k.endMs) <= slack
        if (p.startMs - k.startMs <= slack) {
            // Começam e acabam juntos: é o mesmo, dito por outra origem.
            if (endTogether) continue
            // Um curto e um comprido: o curto se o resto vem contado a seguir ("Programa 21:15–23:59" e depois cada um dos que
            // dão), senão o comprido.
            val (short, long) = if (p.endMs < k.endMs) p to k else k to p
            val next = (i + 1 until run.size).firstOrNull { run[it].startMs >= short.endMs - slack }
            out[out.size - 1] = if (next != null && run[next].startMs < long.endMs - slack) short else long
            continue
        }
        val over = k.endMs - p.startMs
        if (over > slack) {
            // O mesmo outra vez, com a hora de outra origem.
            if (p.title == k.title || endTogether && over * 4 > k.length * 3) continue
            // O que vem depois de [k] no horário dele. Se [p] o pisa, [p] é que é de outro horário.
            var next = i + 1
            while (next < run.size && run[next].startMs < k.endMs - slack) next++
            if (next < run.size && run[next].startMs < p.endMs - slack) continue
            // [p] acaba a meio de [k]: só fica se ele e os que vêm até ao fim de [k] contam a maior parte dessas horas.
            if (p.endMs < k.endMs - slack) {
                var covered = 0L
                var until = p.startMs
                for (j in i until next) {
                    val end = minOf(run[j].endMs, k.endMs)
                    if (end > until) {
                        covered += end - maxOf(run[j].startMs, until)
                        until = end
                    }
                }
                if (covered * 2 < over) continue
            }
        }
        out[out.size - 1] = k.copy(endMs = p.startMs)
        out += p
    }
    return out
}

/** Junta a [out] os programas de outro horário que cabem nas horas vazias dele. */
private fun join(out: ArrayList<EpgEntry>, run: List<EpgEntry>) {
    if (out.isEmpty()) {
        out += run
        return
    }
    for (p in run) {
        val at = out.firstAfter(p.startMs)
        val before = out.getOrNull(at - 1)
        val after = out.getOrNull(at)
        if (before?.startMs == p.startMs) continue
        if (before != null && before.endMs - p.startMs > slack(before, p)) continue
        if (after != null && p.endMs - after.startMs > slack(after, p)) continue
        if (before != null && before.endMs > p.startMs) out[at - 1] = before.copy(endMs = p.startMs)
        out.add(at, if (after != null && after.startMs < p.endMs) p.copy(endMs = after.startMs) else p)
    }
}

/**
 * Os programas compridos que outros contam ao pormenor ("Pausa na programação" das 18 às 22, com o que dá em outro horário):
 * só ficam nas horas em que mais ninguém diz nada.
 */
private fun List<EpgEntry>.fillers(): Set<Int> {
    if (none { it.length >= LONG }) return emptySet()
    val sorted = sortedBy { it.startMs }
    return indices.filterTo(LinkedHashSet()) { i ->
        val q = this[i]
        if (q.length < LONG) return@filterTo false
        var count = 0
        var covered = 0L
        var until = q.startMs
        for (p in sorted) {
            if (p.startMs < q.startMs) continue
            if (p.startMs >= q.endMs) break
            if (p.endMs > q.endMs + SLACK || p.length * 2 > q.length || p.endMs <= until) continue
            count++
            covered += p.endMs - maxOf(p.startMs, until)
            until = p.endMs
        }
        count >= 3 && covered * 2 >= q.length
    }
}

/** A posição do primeiro que começa depois de [t] (a lista vem por ordem). */
private fun List<EpgEntry>.firstAfter(t: Long): Int {
    var low = 0
    var high = size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (this[mid].startMs <= t) low = mid + 1 else high = mid
    }
    return low
}
