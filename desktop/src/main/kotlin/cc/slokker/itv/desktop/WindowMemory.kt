package cc.slokker.itv.desktop

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import cc.slokker.itv.ui.theme.Looks
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** Onde a janela ficou da última vez, neste computador: o sítio, o tamanho, se enchia o ecrã, e a janela pequena. */
internal class WindowMemory(context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("window", Context.MODE_PRIVATE).also(MenuSize::load).also { Looks.load(it, isSystemLight()) }
    private val saved = Rectangle(store.getInt("x", 0), store.getInt("y", 0), store.getInt("width", 0), store.getInt("height", 0))

    val maximized = store.getBoolean("maximized", false)
    val size = if (saved.isEmpty) DpSize(1360.dp, 820.dp) else DpSize(saved.width.dp, saved.height.dp)

    /** No mesmo sítio, se esse ecrã ainda estiver ligado; senão ao meio do principal. */
    val position: WindowPosition
        get() {
            val top = Rectangle(saved.x + saved.width / 4, saved.y, saved.width / 2, 40)
            val there = !saved.isEmpty && GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.any { it.defaultConfiguration.bounds.intersects(top) }
            return if (there) WindowPosition(saved.x.dp, saved.y.dp) else WindowPosition(Alignment.Center)
        }

    /** A janela pequena, em píxeis do ecrã (ver GoatNative.chromeMode). */
    var small: IntArray
        get() = SMALL.map { store.getInt(it, 0) }.toIntArray()
        set(value) {
            store.edit().apply { SMALL.forEachIndexed { i, key -> putInt(key, value[i]) } }.apply()
        }

    fun keep(state: WindowState) {
        val edit = store.edit().putBoolean("maximized", state.placement == WindowPlacement.Maximized)
        val at = state.position
        // Maximizada, o tamanho é o do ecrã: fica guardado o que tinha antes.
        if (state.placement == WindowPlacement.Floating && at.isSpecified && state.size.isSpecified) {
            edit.putInt("x", at.x.value.toInt()).putInt("y", at.y.value.toInt()).putInt("width", state.size.width.value.toInt()).putInt("height", state.size.height.value.toInt())
        }
        edit.apply()
    }

    private companion object {
        val SMALL = listOf("small_x", "small_y", "small_width", "small_height")
    }
}

/**
 * O tamanho dos menus. Os ecrãs são os dos tablets, feitos para o dedo: com um rato, mais perto dos olhos, ficam mais
 * pequenos. Ctrl + e Ctrl − mudam-no (uma TV ligada ao computador vê-se de longe), e Ctrl 0 volta ao normal.
 */
internal object MenuSize {
    /** Os tamanhos que há, em percentagem do normal. */
    val STEPS = listOf(75, 85, 100, 110, 125, 150, 175, 200)
    private const val KEY = "menu_size"
    private var store: SharedPreferences? = null

    var percent by mutableIntStateOf(100)
        private set

    /** O que os dp dos tablets passam a valer. */
    val scale: Float get() = percent * 0.0086f

    fun load(from: SharedPreferences) {
        store = from
        percent = from.getInt(KEY, 100).takeIf { it in STEPS } ?: 100
    }

    fun step(by: Int) = set(STEPS[(STEPS.indexOf(percent) + by).coerceIn(STEPS.indices)])

    fun set(next: Int) {
        percent = next
        store?.edit()?.putInt(KEY, next)?.apply()
    }
}

/** O ícone da app nos tamanhos que o Windows usa (a barra das tarefas, o Alt+Tab), cada um encolhido a partir do grande. */
internal fun appIcons(): List<Image> {
    val large = WindowMemory::class.java.getResource("/ic_launcher.png")?.let(ImageIO::read) ?: return emptyList()
    return listOf(16, 20, 24, 32, 40, 48, 64, 96, 128).map { shrink(large, it) } + large
}

private fun shrink(from: BufferedImage, size: Int): BufferedImage {
    var image = from
    // Aos poucos, a metade de cada vez: de uma só vez perdiam-se linhas.
    while (image.width / 2 >= size) image = draw(image, image.width / 2)
    return if (image.width == size) image else draw(image, size)
}

private fun draw(from: BufferedImage, size: Int) = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).also {
    val g = it.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g.drawImage(from, 0, 0, size, size, null)
    g.dispose()
}
