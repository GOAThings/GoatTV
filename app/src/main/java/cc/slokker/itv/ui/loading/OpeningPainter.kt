package cc.slokker.itv.ui.loading

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import cc.slokker.itv.R
import cc.slokker.itv.opening.OpeningLogo
import cc.slokker.itv.opening.OpeningTimeline
import java.lang.ref.WeakReference

/** As imagens das aberturas, feitas uma vez e usadas pelas duas superfícies. */
internal class OpeningArt private constructor(resources: Resources) {
    /** O logo ao dobro do tamanho (ver [OpeningLogo]). Com versões pequenas, para o logo do canto não ficar serrilhado. */
    val logo: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.opening_logo, BitmapFactory.Options().apply { inScaled = false })
        .also { it.setHasMipMap(true) }

    /** A sombra do logo, já esbatida: num canal claro, o GOAT branco do canto não se lia. */
    val shadow: Bitmap = BitmapFactory.decodeResource(resources, R.drawable.opening_shadow, BitmapFactory.Options().apply { inScaled = false })
        .also { it.setHasMipMap(true) }

    /** Só a forma do T e do V, para a luz passar por cima deles. */
    val shine: Bitmap = mask { canvas, paint ->
        canvas.drawPath(polygon(OpeningLogo.t), paint)
        canvas.drawPath(polygon(OpeningLogo.v), paint)
    }

    /** A caixa do V com um buraco no sítio dele. */
    val aroundV: Bitmap = mask { canvas, paint ->
        canvas.drawColor(Color.BLACK)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        canvas.drawPath(polygon(OpeningLogo.v), paint)
    }.let { Bitmap.createBitmap(it, ((V_LEFT - T_LEFT) * SCALE).toInt(), 0, ((RIGHT - V_LEFT) * SCALE).toInt(), it.height) }

    private fun mask(draw: (Canvas, Paint) -> Unit): Bitmap {
        val out = Bitmap.createBitmap(((RIGHT - T_LEFT) * SCALE).toInt(), ((BOTTOM - TOP) * SCALE).toInt(), Bitmap.Config.ALPHA_8)
        val canvas = Canvas(out)
        canvas.scale(SCALE, SCALE)
        canvas.translate(-T_LEFT, -TOP)
        draw(canvas, Paint(Paint.ANTI_ALIAS_FLAG))
        return out
    }

    private fun polygon(p: FloatArray) = Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        close()
    }

    companion object {
        private var last: WeakReference<OpeningArt>? = null

        /** As da abertura servem ao ecrã de carregamento que vem a seguir: só se fazem outra vez se já ninguém as tiver. */
        @Synchronized
        fun of(resources: Resources): OpeningArt = last?.get() ?: OpeningArt(resources).also { last = WeakReference(it) }

        const val SCALE = 2f

        // As arestas do T e do V (ver OpeningLogo): a barra do T, o pé, e a caixa do V.
        const val T_LEFT = 631.5f
        const val T_RIGHT = 921f
        const val STEM_LEFT = 736.5f
        const val STEM_RIGHT = 814.5f
        const val TOP = 448.5f
        const val BAR_BOTTOM = 511.5f
        const val BOTTOM = 780f
        const val V_LEFT = 933f
        const val RIGHT = 1294.5f
    }
}

/**
 * Desenha as aberturas ([OpeningTimeline.frame]) num Canvas acelerado: retângulos e imagens prontas, sem máscaras nem
 * camadas à parte, que uma box fraca paga caro em cada frame. Um por thread.
 */
internal class OpeningPainter(private val art: OpeningArt) {
    private val background = Paint().apply {
        isDither = true
        isFilterBitmap = true
        shader = RadialGradient(OpeningLogo.BG_X, 0f, OpeningLogo.BG_RADIUS, OpeningLogo.bgColors, OpeningLogo.bgStops, Shader.TileMode.CLAMP)
    }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = EDGE
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.SQUARE
    }
    private val bar = Paint().apply { color = EDGE }
    private val light = LinearGradient(
        -90f, OpeningArt.TOP, 75f, OpeningArt.TOP + 58f,
        intArrayOf(0x00E1F3FF, 0xFFE1F3FF.toInt(), 0x00E1F3FF), floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP,
    )
    private val sweep = Paint(Paint.FILTER_BITMAP_FLAG).apply { shader = light }
    private val src = Rect()
    private val dst = RectF()
    private val matrix = Matrix()
    private val edges = OpeningLogo.t to OpeningLogo.v
    private val lines = FloatArray((OpeningLogo.t.size + OpeningLogo.v.size) * 2)

    /**
     * Desenha uma vez, minúsculo e quase invisível, o que só aparece ao abrir: a primeira vez de cada coisa a GPU prepara-a,
     * e na SHIELD isso parava a abertura 0,2 s mesmo a começar a sair.
     */
    fun warm(canvas: Canvas) {
        val f = OpeningTimeline.still(0.5)
        f[OpeningTimeline.F_INSIDE] = 0.5f
        f[OpeningTimeline.F_EDGE] = 0.02f
        f[OpeningTimeline.F_SHADE] = 0.02f
        f[OpeningTimeline.F_ALPHA] = 0.02f
        canvas.save()
        canvas.scale(0.004f, 0.004f)
        background.alpha = 5
        around(canvas, f, 0f, H)
        letters(canvas, f, 0.02f, 1f)
        edges(canvas, f, 1f)
        canvas.restore()
    }

    /** O ecrã de baixo parado, a encher tudo: [photo] aumentada [zoom] vezes, e [rest] do resto da janela por cima. */
    fun photo(canvas: Canvas, width: Float, height: Float, photo: OpeningPhoto, zoom: Float, rest: Float) {
        canvas.drawColor(Color.BLACK)
        val s = width / W
        canvas.save()
        canvas.scale(s, s)
        canvas.save()
        canvas.scale(zoom, zoom, W / 2, height / s / 2)
        dst.set(photo.place)
        picture.alpha = 255
        photo.video?.let { canvas.drawBitmap(it, null, dst, picture) }
        canvas.restore()
        if (photo.window != null && rest > 0f) {
            dst.set(0f, 0f, W, height / s)
            picture.alpha = (rest * 255).toInt().coerceIn(0, 255)
            canvas.drawBitmap(photo.window, null, dst, picture)
        }
        canvas.restore()
    }

    /** [solid]: não há nada por baixo, o fundo acende-se da cor da app a arrancar. [sweepAlpha]: quanto se vê a luz a passar. */
    fun draw(canvas: Canvas, width: Float, height: Float, f: FloatArray, solid: Boolean = false, sweepAlpha: Float = 1f) {
        val s = width / W
        val top = (height / s - H) / 2
        canvas.save()
        canvas.scale(s, s)
        canvas.translate(0f, top)
        val from = -top
        val to = H + top
        val alpha = f[OpeningTimeline.F_ALPHA]
        if (solid) canvas.drawColor(START)
        val bg = f[OpeningTimeline.F_BG] * alpha * if (solid) f[OpeningTimeline.F_LIGHT] else 1f
        background.alpha = (bg * 255).toInt().coerceIn(0, 255)
        val open = f[OpeningTimeline.F_DOOR_TOP]
        when {
            open > 0f -> doors(canvas, f, from, to, alpha, sweepAlpha)
            f[OpeningTimeline.F_INSIDE] > 0f -> {
                around(canvas, f, from, to)
                letters(canvas, f, alpha, sweepAlpha)
                edges(canvas, f, alpha)
            }
            else -> {
                if (background.alpha > 0) canvas.drawRect(0f, from, W, to, background)
                letters(canvas, f, alpha, sweepAlpha)
                line(canvas, f, SPLIT, alpha)
            }
        }
        canvas.restore()
    }

    private fun doors(canvas: Canvas, f: FloatArray, from: Float, to: Float, alpha: Float, sweepAlpha: Float) {
        // Num ecrã que não seja 16:9 anda-se mais um pouco, para sair todo.
        val up = f[OpeningTimeline.F_DOOR_TOP] * (SPLIT - from) / SPLIT
        val down = f[OpeningTimeline.F_DOOR_BOTTOM] * (to - SPLIT) / (H - SPLIT)
        half(canvas, f, from, SPLIT - up, -up, from, to, alpha, sweepAlpha)
        half(canvas, f, SPLIT + down, to, down, from, to, alpha, sweepAlpha)
        line(canvas, f, SPLIT - up, alpha)
        line(canvas, f, SPLIT + down, alpha)
    }

    private fun half(canvas: Canvas, f: FloatArray, y0: Float, y1: Float, dy: Float, from: Float, to: Float, alpha: Float, sweepAlpha: Float) {
        if (y1 <= y0) return
        canvas.save()
        canvas.clipRect(0f, y0, W, y1)
        canvas.translate(0f, dy)
        canvas.drawRect(0f, from - 1f, W, to + 1f, background)
        letters(canvas, f, alpha, sweepAlpha)
        canvas.restore()
    }

    private fun line(canvas: Canvas, f: FloatArray, y: Float, alpha: Float) {
        val w = f[OpeningTimeline.F_LINE] / 2
        if (w <= 0f) return
        val h = f[OpeningTimeline.F_LINE_HEIGHT] / 2
        bar.alpha = (f[OpeningTimeline.F_LINE_ALPHA] * alpha * 255).toInt().coerceIn(0, 255)
        canvas.drawRect(W / 2 - w, y - h, W / 2 + w, y + h, bar)
    }

    private fun letters(canvas: Canvas, f: FloatArray, alpha: Float, sweepAlpha: Float) {
        canvas.save()
        canvas.translate(f[OpeningTimeline.F_CAM_X], f[OpeningTimeline.F_CAM_Y])
        canvas.scale(f[OpeningTimeline.F_ZOOM], f[OpeningTimeline.F_ZOOM])
        canvas.translate(-f[OpeningTimeline.F_ANCHOR_X], -f[OpeningTimeline.F_ANCHOR_Y])
        val filled = alpha * (1 - f[OpeningTimeline.F_INSIDE])
        val dark = (f[OpeningTimeline.F_SHADE] * alpha * 255).toInt().coerceIn(0, 255)
        if (dark > 0) {
            picture.alpha = dark
            dst.set(OpeningLogo.LEFT, OpeningLogo.TOP, OpeningLogo.RIGHT, OpeningLogo.BOTTOM)
            dst.inset(-OpeningLogo.SHADOW, -OpeningLogo.SHADOW)
            canvas.drawBitmap(art.shadow, null, dst, picture)
        }
        for (i in 0 until 6) {
            val at = OpeningTimeline.F_LETTER + i * 3
            val a = ((if (i < 2) filled else alpha) * f[at + 2] * 255).toInt().coerceIn(0, 255)
            if (a == 0) continue
            val box = OpeningLogo.letters[i]
            src.set(
                ((box[0] - OpeningLogo.LEFT) * OpeningArt.SCALE).toInt(), ((box[1] - OpeningLogo.TOP) * OpeningArt.SCALE).toInt(),
                ((box[2] - OpeningLogo.LEFT) * OpeningArt.SCALE).toInt(), ((box[3] - OpeningLogo.TOP) * OpeningArt.SCALE).toInt(),
            )
            dst.set(box[0], box[1], box[2], box[3])
            dst.offset(f[at], f[at + 1])
            picture.alpha = a
            canvas.drawBitmap(art.logo, src, dst, picture)
        }
        val p = f[OpeningTimeline.F_SWEEP]
        if (p in 0f..1f && filled * sweepAlpha > 0f) {
            matrix.setTranslate(OpeningArt.T_LEFT - 190f + p * (OpeningArt.RIGHT - OpeningArt.T_LEFT + 380f), 0f)
            light.setLocalMatrix(matrix)
            sweep.shader = light
            sweep.alpha = (0.7f * filled * sweepAlpha * 255).toInt().coerceIn(0, 255)
            dst.set(OpeningArt.T_LEFT, OpeningArt.TOP, OpeningArt.RIGHT, OpeningArt.BOTTOM)
            canvas.drawBitmap(art.shine, null, dst, sweep)
        }
        canvas.restore()
    }

    /**
     * O fundo à volta do T e do V, com o canal a ver-se dentro deles. O que rodeia o T são só retângulos; à volta do V, uma
     * imagem pronta com o buraco dele. (Um Path do tamanho do ecrã, em cada frame, a GPU de muitas boxes não o faz: era o
     * processador a pintá-lo.) As arestas são exatamente as mesmas de peça para peça: sem AA não fica risca entre elas.
     */
    private fun around(canvas: Canvas, f: FloatArray, from: Float, to: Float) {
        val z = f[OpeningTimeline.F_ZOOM]
        val ox = f[OpeningTimeline.F_CAM_X] - f[OpeningTimeline.F_ANCHOR_X] * z
        val oy = f[OpeningTimeline.F_CAM_Y] - f[OpeningTimeline.F_ANCHOR_Y] * z
        val left = ox + OpeningArt.T_LEFT * z
        val barRight = ox + OpeningArt.T_RIGHT * z
        val stemLeft = ox + OpeningArt.STEM_LEFT * z
        val stemRight = ox + OpeningArt.STEM_RIGHT * z
        val vLeft = ox + OpeningArt.V_LEFT * z
        val right = ox + OpeningArt.RIGHT * z
        val y0 = oy + OpeningArt.TOP * z
        val yBar = oy + OpeningArt.BAR_BOTTOM * z
        val y1 = oy + OpeningArt.BOTTOM * z
        fun piece(x0: Float, a: Float, x1: Float, b: Float) {
            val l = x0.coerceIn(0f, W)
            val r = x1.coerceIn(0f, W)
            val t = a.coerceIn(from, to)
            val d = b.coerceIn(from, to)
            if (r > l && d > t) canvas.drawRect(l, t, r, d, background)
        }
        piece(0f, from, W, y0)
        piece(0f, y1, W, to)
        piece(0f, y0, left, y1)
        piece(right, y0, W, y1)
        piece(barRight, y0, vLeft, y1)
        piece(left, yBar, stemLeft, y1)
        piece(stemRight, yBar, barRight, y1)
        if (vLeft < W) {
            dst.set(vLeft, y0, right, y1)
            canvas.drawBitmap(art.aroundV, null, dst, background)
        }
    }

    private fun edges(canvas: Canvas, f: FloatArray, alpha: Float) {
        val a = (f[OpeningTimeline.F_EDGE] * alpha * 255).toInt().coerceIn(0, 255)
        if (a == 0) return
        val z = f[OpeningTimeline.F_ZOOM]
        val ox = f[OpeningTimeline.F_CAM_X] - f[OpeningTimeline.F_ANCHOR_X] * z
        val oy = f[OpeningTimeline.F_CAM_Y] - f[OpeningTimeline.F_ANCHOR_Y] * z
        var n = 0
        for (p in listOf(edges.first, edges.second)) {
            for (i in p.indices step 2) {
                val j = (i + 2) % p.size
                lines[n++] = ox + p[i] * z
                lines[n++] = oy + p[i + 1] * z
                lines[n++] = ox + p[j] * z
                lines[n++] = oy + p[j + 1] * z
            }
        }
        line.alpha = a
        line.strokeWidth = 2.4f
        canvas.drawLines(lines, line)
    }

    companion object {
        /** A cor da janela a arrancar (res/values/colors.xml, background): a abertura acende-se dela, sem piscar no preto. */
        const val START = 0xFF0B1020.toInt()

        private const val W = 1920f
        private const val H = 1080f
        private const val SPLIT = OpeningTimeline.SPLIT_Y.toFloat()
        private const val EDGE = 0xFFCFE3FF.toInt()
    }
}
