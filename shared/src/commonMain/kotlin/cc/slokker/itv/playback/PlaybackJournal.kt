package cc.slokker.itv.playback

/**
 * O diário do player neste aparelho: cada canal aberto, as falhas, as quedas, as mudanças para outra fonte e de
 * formato de imagem, com a hora. O registo do sistema só guarda uns minutos; isto fica [KEEP_MS] (as últimas [MAX]
 * linhas) e vai no relatório (Enviar relatório), para se saber o que se passou de manhã num canal que já dá bem.
 * Sem URLs nem credenciais: quem escreve só põe nomes de canais e de listas, erros e formatos. O mesmo no Android e
 * na Apple.
 *
 * Quem o usa guarda-o ([encode]/[decode]) e não o partilha entre threads sem um lock.
 */
class PlaybackJournal(lines: List<Line> = emptyList()) {
    /** Uma linha: [count] vezes seguidas o mesmo [text] (a última às [atMs]). */
    class Line(val atMs: Long, val text: String, val count: Int = 1)

    private val list = ArrayList(lines)

    val lines: List<Line> get() = list.toList()

    /**
     * Junta [text] às [nowMs]. O mesmo texto numa das últimas [REPEAT_LOOKBACK] linhas, há menos de [REPEAT_MS], não
     * faz outra linha: essa passa para o fim e conta (×3). Assim um canal que falha em ciclo (as mesmas 2 ou 3 linhas a
     * cada tentativa, a noite toda) não apaga o resto. Devolve false se não havia nada para juntar.
     */
    fun add(nowMs: Long, text: String): Boolean {
        val clean = clean(text)
        if (clean.isEmpty()) return false
        // Não passa para lá da última abertura ([OPEN]): o formato igual noutro canal é outra linha.
        var same: Int? = null
        for (i in list.size - 1 downTo maxOf(0, list.size - REPEAT_LOOKBACK)) {
            val l = list[i]
            if (l.text == clean && nowMs - l.atMs in 0 until REPEAT_MS) { same = i; break }
            if (l.text.startsWith(OPEN)) break
        }
        if (same != null) {
            val old = list.removeAt(same)
            list += Line(nowMs, clean, old.count + 1)
        } else {
            list += Line(nowMs, clean)
        }
        trim(nowMs)
        return true
    }

    /** O texto a guardar: uma linha por entrada, `<ms>\t<vezes>\t<texto>`, sem as que já passaram de [KEEP_MS]. */
    fun encode(nowMs: Long): String {
        trim(nowMs)
        return list.joinToString("\n") { "${it.atMs}\t${it.count}\t${it.text}" }
    }

    /**
     * As últimas [maxLines] linhas para o relatório, da mais antiga para a mais recente, com o dia e a hora locais
     * ("12-10 10:42:07"; [offsetMs] = o fuso do aparelho); vazio sem nada.
     */
    fun report(nowMs: Long, offsetMs: Long, maxLines: Int = REPORT_LINES): String {
        trim(nowMs)
        return list.takeLast(maxLines).joinToString("\n") { l -> stamp(l.atMs + offsetMs) + "  " + l.text + if (l.count > 1) " (×${l.count})" else "" }
    }

    private fun trim(nowMs: Long) {
        // Um relógio mudado para trás não apaga o que fica "à frente".
        list.removeAll { nowMs - it.atMs >= KEEP_MS }
        if (list.size > MAX) list.subList(0, list.size - MAX).clear()
    }

    companion object {
        /** Quantas linhas se guardam. */
        const val MAX = 600

        /** Quanto tempo fica uma linha (3 dias: chega para contar o que se passou ontem de manhã). */
        const val KEEP_MS = 3L * 24 * 60 * 60 * 1000

        /** Quantas linhas vão no relatório (o relatório tem um tamanho máximo, e o resto é o registo do sistema). */
        const val REPORT_LINES = 250

        /** O mesmo texto dentro deste tempo (desde a última vez) conta na linha que já há (ver [add]). */
        const val REPEAT_MS = 10L * 60 * 1000

        /** Quantas das últimas linhas se procuram para juntar uma repetida (um ciclo de tentativas tem até 3). */
        const val REPEAT_LOOKBACK = 4

        /** Como começa a linha de um canal aberto (quem escreve põe-na assim): as repetidas não se juntam para lá dela. */
        const val OPEN = "Open "

        private const val MAX_TEXT = 200

        /** "MM-dd HH:mm:ss" de [ms] (já no fuso local). */
        internal fun stamp(ms: Long): String {
            val days = ms.floorDiv(86_400_000L)
            val s = (ms - days * 86_400_000L) / 1000
            // Os dias desde 1970 em mês e dia (H. Hinnant, "civil_from_days").
            val z = days + 719_468
            val era = z.floorDiv(146_097L)
            val doe = z - era * 146_097
            val yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
            val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
            val mp = (5 * doy + 2) / 153
            val day = doy - (153 * mp + 2) / 5 + 1
            val month = if (mp < 10) mp + 3 else mp - 9
            fun two(n: Long) = n.toString().padStart(2, '0')
            return "${two(month)}-${two(day)} ${two(s / 3600)}:${two(s / 60 % 60)}:${two(s % 60)}"
        }

        /** Numa linha só e sem separadores do texto guardado. */
        internal fun clean(text: String): String =
            text.map { if (it == '\t' || it == '\n' || it == '\r') ' ' else it }.joinToString("").trim().take(MAX_TEXT)

        /** Lê o que [encode] guardou, sem as linhas estragadas nem as de há mais de [KEEP_MS]. */
        fun decode(text: String?, nowMs: Long): PlaybackJournal {
            if (text.isNullOrEmpty()) return PlaybackJournal()
            val lines = text.split('\n').mapNotNull { row ->
                val parts = row.split('\t', limit = 3)
                if (parts.size != 3) return@mapNotNull null
                val at = parts[0].toLongOrNull() ?: return@mapNotNull null
                val count = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
                parts[2].takeIf { it.isNotBlank() }?.let { Line(at, it, count) }
            }
            return PlaybackJournal(lines).also { it.trim(nowMs) }
        }
    }
}
