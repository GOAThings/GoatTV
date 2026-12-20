package cc.slokker.itv.ui.i18n

/** Maiúsculas para títulos: como `uppercase()`, mas em grego sem os acentos ("Ήχος" → "ΗΧΟΣ"), como se escreve. */
fun String.capitals(): String {
    val upper = uppercase()
    if (upper.none { it in '\u0370'..'\u03FF' }) return upper
    return buildString(upper.length) {
        for (c in upper) {
            val i = ACCENTED.indexOf(c)
            if (c != '\u0301') append(if (i >= 0) PLAIN[i] else c)
        }
    }
}

private const val ACCENTED = "ΆΈΉΊΌΎΏ"
private const val PLAIN = "ΑΕΗΙΟΥΩ"
