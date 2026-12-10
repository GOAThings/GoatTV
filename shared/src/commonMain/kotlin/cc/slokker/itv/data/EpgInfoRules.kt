package cc.slokker.itv.data

/**
 * Os detalhes dos programas no guia (descrição, género, episódio, imagem), as mesmas regras no Android e na Apple.
 * Um guia de milhares de canais não cabe na memória da box com todas as descrições: guardam-se só as dos programas
 * de [BEFORE_MS] para trás até [AFTER_MS] para a frente, cada uma até [MAX_DESCRIPTION] letras, e no total até
 * [MAX_TOTAL] (depois disso os outros programas ficam só com o título).
 */
object EpgInfoRules {
    const val BEFORE_MS = 3 * 3_600_000L
    const val AFTER_MS = 24 * 3_600_000L
    const val MAX_DESCRIPTION = 600
    const val MAX_TOTAL = 4_000_000
    private const val MAX_SHORT = 60
    private const val MAX_URL = 1_000

    /** Guardar os detalhes deste programa (lido em [nowMs]). */
    fun wanted(startMs: Long, endMs: Long, nowMs: Long): Boolean = endMs > nowMs - BEFORE_MS && startMs < nowMs + AFTER_MS

    /** A descrição limpa (espaços seguidos num só) e cortada em [MAX_DESCRIPTION], ou null se vazia. */
    fun summary(raw: String?): String? {
        val text = raw?.let { collapse(it) }?.takeIf { it.isNotEmpty() } ?: return null
        if (text.length <= MAX_DESCRIPTION) return text
        val cut = text.lastIndexOf(' ', MAX_DESCRIPTION - 1).takeIf { it > MAX_DESCRIPTION / 2 } ?: (MAX_DESCRIPTION - 1)
        return text.substring(0, cut).trimEnd() + "…"
    }

    /** Género, sub-título e afins: uma linha curta, ou null. */
    fun shortText(raw: String?): String? = raw?.let { collapse(it) }?.takeIf { it.isNotEmpty() && it.length <= MAX_SHORT }

    /** O endereço da imagem, só http(s). */
    fun image(raw: String?): String? =
        raw?.trim()?.takeIf { it.length <= MAX_URL && (it.startsWith("http://", true) || it.startsWith("https://", true)) }

    /**
     * O episódio para mostrar. `xmltv_ns` conta de zero ("1.4.0/1" → "S2 E5"; ".4." → "E5"); `onscreen` (e
     * outros sem sistema) fica como vem, se for curto; os ids internos dos fornecedores (`dd_progid`…) não contam.
     */
    fun episode(system: String?, raw: String?): String? {
        val text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when (system?.trim()?.lowercase()) {
            "xmltv_ns" -> {
                val parts = text.split('.')
                fun n(i: Int) = parts.getOrNull(i)?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it in 0..9_999 }?.plus(1)
                val season = n(0)
                val episode = n(1)
                when {
                    season != null && episode != null -> "S$season E$episode"
                    episode != null -> "E$episode"
                    season != null -> "S$season"
                    else -> null
                }
            }
            null, "", "onscreen", "sxxexx" -> shortText(text)
            else -> null
        }
    }

    /** "S2 E5 · Drama": a linha por baixo do título (null se não há nada). */
    fun line(info: EpgInfo?): String? {
        if (info == null) return null
        return listOfNotNull(info.episode, info.category).joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    /** Os detalhes, ou null se não houver nenhum (assim um programa sem nada não gasta memória). */
    fun of(summary: String?, category: String?, episode: String?, image: String?): EpgInfo? =
        if (summary == null && category == null && episode == null && image == null) null else EpgInfo(summary, category, episode, image)

    private fun collapse(s: String): String {
        val sb = StringBuilder(s.length)
        var space = false
        for (c in s.trim()) {
            if (c.isWhitespace()) {
                if (!space) sb.append(' ')
                space = true
            } else {
                sb.append(c)
                space = false
            }
        }
        return sb.toString()
    }
}
