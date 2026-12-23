package cc.slokker.itv.ui.tablet

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size

/**
 * Onde fica cada um de [count] canais ao mesmo tempo (até quatro) num espaço de [size], todos a 16:9 e com [gap] entre eles,
 * na grelha que os deixa maiores: dois ficam lado a lado numa imagem larga e um por cima do outro num tablet ao alto. Com
 * [big], esse fica na imagem grande e os outros numa tira por baixo (ou ao lado, se assim ela ficar maior). O mesmo do iPad
 * (TileGrid.swift).
 */
internal fun tileFrames(count: Int, size: Size, big: Int?, gap: Float): List<Rect> {
    if (count <= 1) return listOf(Rect(Offset.Zero, size))
    if (big != null && big in 0 until count) return framesWithBig(big, count, size, gap)
    // Quantas colunas deixam as imagens maiores (com um empate, mais colunas: lado a lado antes de por cima).
    var cols = 1
    var width = 0f
    for (c in 1..count) {
        val rows = (count + c - 1) / c
        val w = minOf((size.width - gap * (c - 1)) / c, (size.height - gap * (rows - 1)) / rows * 16 / 9)
        if (w > width - 4) {
            cols = c
            width = w
        }
    }
    val height = width * 9 / 16
    val rows = (count + cols - 1) / cols
    val top = (size.height - height * rows - gap * (rows - 1)) / 2
    return (0 until count).map { i ->
        val row = i / cols
        // A última linha pode não estar cheia: fica ao centro.
        val across = if (row == rows - 1) count - row * cols else cols
        val left = (size.width - width * across - gap * (across - 1)) / 2
        Rect(Offset(left + (i % cols) * (width + gap), top + row * (height + gap)), Size(width, height))
    }
}

private fun framesWithBig(big: Int, count: Int, size: Size, gap: Float): List<Rect> {
    val small = count - 1
    // A tira por baixo (cabem três lado a lado) e a tira ao lado (cabem três umas por cima das outras).
    val underWidth = minOf((size.width - 2 * gap) / 3, size.height * 0.3f * 16 / 9)
    val underHeight = underWidth * 9 / 16
    val sideWidth = minOf(size.width * 0.28f, (size.height - 2 * gap) / 3 * 16 / 9)
    val sideHeight = sideWidth * 9 / 16
    val overBig = minOf(size.width, (size.height - underHeight - gap) * 16 / 9)
    val besideBig = minOf(size.width - sideWidth - gap, size.height * 16 / 9)
    val others = (0 until count).filter { it != big }
    val frames = arrayOfNulls<Rect>(count)
    if (overBig >= besideBig) {
        val height = overBig * 9 / 16
        val top = (size.height - height - gap - underHeight) / 2
        val left = (size.width - small * underWidth - (small - 1) * gap) / 2
        frames[big] = Rect(Offset((size.width - overBig) / 2, top), Size(overBig, height))
        others.forEachIndexed { k, i -> frames[i] = Rect(Offset(left + k * (underWidth + gap), top + height + gap), Size(underWidth, underHeight)) }
    } else {
        val height = besideBig * 9 / 16
        val left = (size.width - besideBig - gap - sideWidth) / 2
        val top = (size.height - small * sideHeight - (small - 1) * gap) / 2
        frames[big] = Rect(Offset(left, (size.height - height) / 2), Size(besideBig, height))
        others.forEachIndexed { k, i -> frames[i] = Rect(Offset(left + besideBig + gap, top + k * (sideHeight + gap)), Size(sideWidth, sideHeight)) }
    }
    return frames.map { it!! }
}
