package cc.slokker.itv.data

import kotlin.math.abs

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
    const val MAX_SHORT = 60
    const val MAX_URL = 1_000
    private const val FILM_MS = 75 * 60_000L
    private const val SCENE = 16f / 9
    private const val POSTER = 2f / 3
    private const val SQUEEZED = 840f / 1040

    /** Guardar os detalhes deste programa (lido em [nowMs]). */
    fun wanted(startMs: Long, endMs: Long, nowMs: Long): Boolean = endMs > nowMs - BEFORE_MS && startMs < nowMs + AFTER_MS

    /**
     * Um texto a que o fornecedor comeu a barra de um \\u00e7: "O Preu00e7o Certo" é "O Preço Certo". Só as letras acentuadas e o º e o ª, e
     * só encostadas a uma letra ou a um número (um texto normal nunca traz isto).
     */
    fun mend(text: String): String {
        if (!text.contains("u00")) return text
        return LOST_ESCAPE.replace(text) { found ->
            val from = found.range.first
            val to = found.range.last + 1
            val beside = from > 0 && text[from - 1].isLetterOrDigit() || to < text.length && text[to].isLetterOrDigit()
            if (beside) found.groupValues[1].toInt(16).toChar().toString() else found.value
        }
    }

    private val LOST_ESCAPE = Regex("u00([c-fC-F][0-9a-fA-F]|[abAB][aA])")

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

    /** Um filme: sem episódio e com hora e um quarto ou mais. A imagem dele costuma ser o cartaz, ao alto. */
    fun isFilm(entry: EpgEntry): Boolean = entry.info?.episode == null && entry.endMs - entry.startMs >= FILM_MS

    /**
     * A forma verdadeira da imagem de um programa (largura ÷ altura). Há guias que as mandam todas apertadas em 840×1040, que
     * não é a medida de imagem nenhuma: essas voltam à de uma cena de TV (16:9), ou à de um cartaz (2:3) se for um filme.
     */
    fun pictureRatio(width: Int, height: Int, film: Boolean): Float {
        if (width <= 0 || height <= 0) return SCENE
        val ratio = width.toFloat() / height
        return when {
            abs(ratio - SQUEEZED) > 0.01f -> ratio
            film -> POSTER
            else -> SCENE
        }
    }

    /** "S2 E5 · Drama": a linha por baixo do título (null se não há nada). */
    fun line(info: EpgInfo?): String? {
        if (info == null) return null
        return listOfNotNull(info.episode, info.category).joinToString(" · ").takeIf { it.isNotEmpty() }
    }

    /**
     * A descrição para mostrar por baixo de [line]: sem o episódio, que já lá está, nem a data que alguns guias lhe põem à
     * frente ("S3 E20 Filipa Leal…", "qui 24-dez, 02:10 Quando…").
     */
    fun text(info: EpgInfo?): String? {
        val all = info?.summary ?: return null
        var text = DATE_FIRST.replaceFirst(all, "")
        info.episode?.let { if (text.startsWith(it, ignoreCase = true)) text = text.substring(it.length) }
        text = DATE_FIRST.replaceFirst(text.trimStart(*AFTER_EPISODE), "").trimStart(*AFTER_EPISODE)
        return text.takeIf { it.isNotEmpty() }
    }

    private val DATE_FIRST = Regex("^\\p{L}{2,4}\\.? \\d{1,2}-\\p{L}{3,4}\\.?,? \\d{1,2}:\\d{2}\\s*")
    private val AFTER_EPISODE = charArrayOf(' ', '-', '–', '—', ':', '·', '.', ',')

    /** Os detalhes, ou null se não houver nenhum (assim um programa sem nada não gasta memória). */
    fun of(summary: String?, category: String?, episode: String?, image: String?): EpgInfo? =
        if (summary == null && category == null && episode == null && image == null) null else EpgInfo(summary, category, episode, image)

    private fun collapse(s: String): String {
        val sb = StringBuilder(s.length)
        var space = false
        for (c in mend(s.trim())) {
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
