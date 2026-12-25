package cc.slokker.itv.data

/**
 * Os separadores que muitas listas trazem no meio dos canais ("##### 4K UHD #####", "--- SPORT ---", "▬▬ PT ▬▬"): têm endereço
 * como um canal, mas não dão nada. Continuam na lista, no sítio deles; só não servem para sugerir a quem vê.
 */
object ListDividers {
    private const val SIGNS = "#=-–—_*•●○◉★☆▬━─═│┃|~+.:»«►◄▶◀✦✧◆◇■□⚫⚪❖ "

    fun isDivider(name: String): Boolean {
        val text = name.trim()
        val before = text.takeWhile { it in SIGNS }.count { it != ' ' }
        val after = text.takeLastWhile { it in SIGNS }.count { it != ' ' }
        // Só sinais, ou sinais dos dois lados (um canal pode acabar em "+", ou começar por "|PT|").
        return before > 0 && before == text.count { it != ' ' } || before >= 2 && after >= 2
    }
}
