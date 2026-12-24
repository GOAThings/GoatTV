package cc.slokker.itv.ui.theme

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Como um logótipo se pinta no mosaico dele. */
enum class LogoInk {
    /** Com as cores dele. */
    OWN,

    /** Só a forma, em branco ou em preto. */
    WHITE,
    BLACK,

    /** É uma caixa fechada de uma cor: a imagem dela inteira, num mosaico da mesma cor. */
    BOX,

    /** É uma imagem fechada (com um degradê, uma fotografia): cobre o mosaico todo. */
    COVER,
}

/**
 * O mosaico de um logótipo nas listas novas da TV: a cor (0xRRGGBB) e como ele se pinta por cima. [left], [top], [right] e [bottom] (0 a 1)
 * dizem onde ele está mesmo dentro da imagem, sem as margens transparentes: é essa parte que se desenha.
 *
 * - De uma cor só: em branco, num mosaico dessa cor (em preto, se ela for clara). Branco, cinzento ou preto: em branco, em grafite.
 * - De várias cores: ficam, num tom profundo da principal (azul, roxo, verde, vermelho) ou em grafite (amarelo, laranja, castanho).
 * - Se aí não se via (letras escuras), num mosaico claro.
 */
data class LogoTile(
    val color: Int,
    val ink: LogoInk,
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 1f,
    val bottom: Float = 1f,
) {
    companion object {
        const val GRAPHITE = 0x20242E
        const val LIGHT = 0xE9EBF0

        /** O lado maior da cópia que basta para medir. */
        const val SAMPLE = 32

        /** Quanto do mosaico (largura e altura) o logótipo ocupa no máximo; uma caixa enche-o quase todo. */
        const val WIDTH = 0.72f
        const val HEIGHT = 0.60f
        const val BOX_WIDTH = 0.96f
        const val BOX_HEIGHT = 0.92f

        /**
         * O que se escreve no mosaico de um canal sem logótipo: o nome dele se é curto ("SIC", "RTP 1" fica "RTP1"), com a letra que o
         * distingue dos irmãos ("SIC Notícias" fica "SIC N"), ou as iniciais ("Extra Sports" fica "ES"). Sem o país nem a qualidade que as
         * listas lhe juntam ("PT: Eurosport HD" fica "EU").
         */
        fun initials(name: String): String {
            val words = ArrayList<String>()
            var word = StringBuilder()
            fun end() {
                if (word.isNotEmpty()) words += word.toString()
                word = StringBuilder()
            }
            for (c in name.substringAfter(": ", name)) {
                val kept = c.isLetterOrDigit()
                if (!kept || word.isNotEmpty() && word.last().isDigit() != c.isDigit()) end()
                if (kept) word.append(c)
            }
            end()
            val said = words.filterNot { it.uppercase() in QUALITY }.ifEmpty { words }
            // "4K" e "H265" partem-se em duas: sobra só a parte que não é da qualidade.
            val first = said.firstOrNull() ?: return name.trim().take(2).uppercase()
            val number = said.getOrNull(1)?.takeIf { it[0].isDigit() && it.length <= 2 }
            // Curto só é o nome se for uma sigla ("BBC One"), e não uma palavra ("The Movies") nem uma letra ("V+ TVI").
            val sign = first.length > 1 && first.none { it.isLowerCase() }
            val short = first.length <= SHORT && !first[0].isDigit() && (said.size == 1 || number != null || sign)
            return when {
                short -> first + (number ?: said.getOrNull(1)?.let { " " + it.take(1) }.orEmpty())
                said.size == 1 -> first.take(2)
                else -> said.joinToString("") { if (it[0].isDigit()) it.take(2) else it.take(1) }.take(SHORT)
            }.uppercase()
        }

        private const val SHORT = 3
        private val QUALITY = setOf("HD", "FHD", "UHD", "SD", "HEVC", "FPS", "RAW", "VIP", "HDR")

        /** Mede uma cópia pequena do logótipo ([pixels] em ARGB, por linhas). null: não se vê nada nele, é como não haver. */
        fun of(pixels: IntArray, width: Int, height: Int): LogoTile? {
            if (width <= 0 || height <= 0 || pixels.size < width * height) return null
            val seen = (0 until width * height).filter { (pixels[it] ushr 24) >= 128 }
            if (seen.isEmpty()) return null
            val colors = seen.map { Tone(pixels[it]) }
            closed(seen, pixels, width, height)?.let { return it }

            // Onde ele está, com as letras finas, que na cópia pequena quase não têm cor.
            val any = (0 until width * height).filter { (pixels[it] ushr 24) >= FAINT }
            val box = LogoTile(
                0, LogoInk.OWN,
                ((any.minOf { it % width } - 0.5f) / width).coerceAtLeast(0f), ((any.minOf { it / width } - 0.5f) / height).coerceAtLeast(0f),
                ((any.maxOf { it % width } + 1.5f) / width).coerceAtMost(1f), ((any.maxOf { it / width } + 1.5f) / height).coerceAtMost(1f),
            )

            val colored = colors.filter { it.chroma >= COLORED }
            if (colored.size < colors.size * FEW) return neutral(colors, plain = colored.size < colors.size * ACCENT, box)
            val hue = mainHue(colored)
            val main = colored.filter { near(it.hue, hue) }
            val middle = colors.map { it.light }.sorted()[colors.size / 2]
            val flat = colors.count { abs(it.light - middle) < SAME_LIGHT } >= colors.size * FLAT
            if (flat && main.size >= colors.size * ONE) {
                val color = Tone(mean(main)).calm().atLeast(MIN_LIGHT)
                return box.copy(color = color.rgb, ink = if (color.light > PALE) LogoInk.BLACK else LogoInk.WHITE)
            }
            val dark = if (hue in MUDDY_FROM..MUDDY_TO) GRAPHITE else hsv(hue, DEEP_SATURATION, DEEP_VALUE)
            return box.copy(color = legible(colors, if (fades(colors, dark)) GRAPHITE else dark), ink = LogoInk.OWN)
        }

        /** Boa parte do logótipo tem pouco contraste com o tom profundo da cor dele (letras vermelhas em vermelho escuro): em grafite lê-se. */
        private fun fades(colors: List<Tone>, tile: Int): Boolean =
            Tone(tile).let { t -> colors.count { it.contrast(t) < READABLE } } >= colors.size * MAY_FADE

        /** De um só cinzento (ou branco, ou preto) passa a branco; com vários, ou com um pormenor de cor (não [plain]), fica como é. */
        private fun neutral(colors: List<Tone>, plain: Boolean, box: LogoTile): LogoTile {
            val middle = colors.map { it.light }.sorted()[colors.size / 2]
            val flat = colors.count { abs(it.light - middle) < SAME_LIGHT || max(it.light, middle) < BLACKISH } >= colors.size * FLAT
            return if (plain && flat) box.copy(color = GRAPHITE, ink = LogoInk.WHITE) else box.copy(color = legible(colors, GRAPHITE), ink = LogoInk.OWN)
        }

        /** O primeiro mosaico em que quase todo o logótipo se vê: o escolhido, em grafite ou claro. */
        private fun legible(colors: List<Tone>, first: Int): Int {
            fun lost(tile: Int): Int = Tone(tile).let { t -> colors.count { it.distance(t) < LOST } }
            val tiles = listOf(first, GRAPHITE, LIGHT).distinct()
            return tiles.firstOrNull { lost(it) <= colors.size * MAY_LOSE } ?: tiles.minBy(::lost)
        }

        /** Se o logótipo é uma caixa fechada (os cantos podem ser redondos), o mosaico com a cor da borda dela; null se não é. */
        private fun closed(seen: List<Int>, pixels: IntArray, width: Int, height: Int): LogoTile? {
            val x0 = seen.minOf { it % width }
            val x1 = seen.maxOf { it % width }
            val y0 = seen.minOf { it / width }
            val y1 = seen.maxOf { it / width }
            val w = x1 - x0 + 1
            val h = y1 - y0 + 1
            if (w < 4 || h < 4 || seen.size < w * h * FULL) return null
            val sides = listOf(
                (x0..x1).map { y0 * width + it }, (x0..x1).map { y1 * width + it },
                (y0..y1).map { it * width + x0 }, (y0..y1).map { it * width + x1 },
            ).map { side -> side.map { pixels[it] }.filter { (it ushr 24) >= 128 }.map(::Tone) }
            val rim = sides.flatten()
            if (rim.size < 2 * (w + h) * CLOSED) return null
            fun middle(channel: (Tone) -> Float) = (rim.map(channel).sorted()[rim.size / 2] * 255).roundToInt()
            val color = (middle { it.r } shl 16) or (middle { it.g } shl 8) or middle { it.b }
            val even = Tone(color).let { c -> rim.count { it.distance(c) < EVEN } } >= rim.size * FLAT
            // Só cobre o mosaico se a borda muda devagar (letras encostadas a ela cortavam-se) e a forma é parecida com a dele.
            val smooth = sides.all { side -> side.zipWithNext().all { (a, b) -> a.distance(b) < STEP } }
            return LogoTile(
                color, if (!even && smooth && w.toFloat() / h in COVER_FROM..COVER_TO) LogoInk.COVER else LogoInk.BOX,
                x0 / width.toFloat(), y0 / height.toFloat(), (x1 + 1) / width.toFloat(), (y1 + 1) / height.toFloat(),
            )
        }

        /** O tom que mais pesa, pelas cores mais vivas. */
        private fun mainHue(colored: List<Tone>): Float {
            val bins = FloatArray(BINS)
            colored.forEach { bins[(it.hue / 360f * BINS).toInt() % BINS] += it.chroma }
            val best = bins.indices.maxBy { bins[it] + bins[(it + 1) % BINS] + bins[(it + BINS - 1) % BINS] }
            val centre = (best + 0.5f) * 360f / BINS
            val around = colored.filter { near(it.hue, centre) }
            val off = around.sumOf { (turn(it.hue - centre) * it.chroma).toDouble() } / around.sumOf { it.chroma.toDouble() }
            return (centre + off.toFloat() + 360f) % 360f
        }

        private fun mean(colors: List<Tone>): Int {
            fun of(channel: (Tone) -> Float) = (colors.sumOf { channel(it).toDouble() } / colors.size * 255).roundToInt().coerceIn(0, 255)
            return (of { it.r } shl 16) or (of { it.g } shl 8) or of { it.b }
        }

        private fun near(hue: Float, to: Float) = abs(turn(hue - to)) <= SAME_HUE

        /** A volta mais curta entre dois tons. */
        private fun turn(degrees: Float): Float = ((degrees + 540f) % 360f) - 180f

        private fun hsv(hue: Float, saturation: Float, value: Float): Int {
            fun channel(n: Int): Int {
                val k = (n + hue / 60f) % 6f
                return ((value - value * saturation * max(0f, min(min(k, 4f - k), 1f))) * 255).roundToInt()
            }
            return (channel(5) shl 16) or (channel(3) shl 8) or channel(1)
        }

        /** Uma cor: os canais de 0 a 1, o tom em graus, quanto tem de cor, e o brilho com que se vê. */
        private class Tone(val rgb: Int) {
            val r = ((rgb ushr 16) and 0xFF) / 255f
            val g = ((rgb ushr 8) and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f
            private val top = max(r, max(g, b))
            val chroma = top - min(r, min(g, b))
            val hue = when {
                chroma == 0f -> 0f
                top == r -> ((g - b) / chroma * 60f + 360f) % 360f
                top == g -> (b - r) / chroma * 60f + 120f
                else -> (r - g) / chroma * 60f + 240f
            }
            val light = sqrt(0.299f * r * r + 0.587f * g * g + 0.114f * b * b)

            /** Uma cor berrante baixa um pouco: num mosaico inteiro era demais. */
            fun calm(): Tone = if (top == 0f) this else Tone(hsv(hue, min(chroma / top, CALM_SATURATION), min(top, CALM_VALUE)))

            /** Uma cor muito escura sobe até se ver no preto da lista. */
            fun atLeast(light: Float): Tone {
                if (this.light >= light) return this
                val up = if (this.light > 0f) light / this.light else return Tone(GRAPHITE)
                fun channel(c: Float) = (c * up * 255).roundToInt().coerceIn(0, 255)
                return Tone((channel(r) shl 16) or (channel(g) shl 8) or channel(b))
            }

            /** O contraste das regras de acessibilidade, de 1 a 21. */
            fun contrast(o: Tone): Float = (max(shine, o.shine) + 0.05f) / (min(shine, o.shine) + 0.05f)

            private val shine: Float
                get() {
                    fun linear(c: Float) = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)
                    return 0.2126f * linear(r) + 0.7152f * linear(g) + 0.0722f * linear(b)
                }

            fun distance(o: Tone): Float = sqrt((2 * (r - o.r) * (r - o.r) + 4 * (g - o.g) * (g - o.g) + 3 * (b - o.b) * (b - o.b)) / 9f)
        }

        /** Menos opaco do que isto não se vê (a sombra de um logótipo, o alisar das letras). */
        private const val FAINT = 28

        /** Com menos cor do que isto é cinzento, e com menos do que esta parte de cor o logótipo é branco ou cinzento. */
        private const val COLORED = 0.16f
        private const val FEW = 0.18f
        private const val ACCENT = 0.02f

        /** Um tom é o mesmo até a esta distância, em graus; os tons contam-se em fatias. */
        private const val SAME_HUE = 24f
        private const val BINS = 24

        /** De uma cor só: quase tudo no mesmo tom e com o mesmo brilho. */
        private const val ONE = 0.90f
        private const val FLAT = 0.85f
        private const val SAME_LIGHT = 0.15f
        private const val MIN_LIGHT = 0.30f
        private const val CALM_SATURATION = 0.88f
        private const val CALM_VALUE = 0.93f
        private const val PALE = 0.68f
        private const val BLACKISH = 0.42f

        /** Do laranja ao amarelo, um tom profundo fica cor de lama. */
        private const val MUDDY_FROM = 13f
        private const val MUDDY_TO = 74f
        private const val DEEP_SATURATION = 0.76f
        private const val DEEP_VALUE = 0.33f

        /** Uma parte do logótipo perde-se num mosaico quase da mesma cor. */
        private const val LOST = 0.19f
        private const val MAY_LOSE = 0.34f

        /** Letras com menos contraste do que isto leem-se mal ao longe; se são esta parte do logótipo, o mosaico dele não serve. */
        private const val READABLE = 3f
        private const val MAY_FADE = 0.40f

        /** Uma caixa: cheia, e com a borda fechada (menos os cantos). */
        private const val FULL = 0.90f
        private const val CLOSED = 0.80f
        private const val EVEN = 0.10f
        private const val STEP = 0.18f
        private const val COVER_FROM = 1.05f
        private const val COVER_TO = 2.1f
    }
}
