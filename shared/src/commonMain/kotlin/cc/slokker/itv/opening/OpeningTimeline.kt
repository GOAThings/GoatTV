package cc.slokker.itv.opening

import cc.slokker.itv.data.Prefs
import kotlin.concurrent.Volatile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * As aberturas da app na TV ([Prefs.Openings]), iguais no Android e na Apple TV. Aqui está só o tempo: os números que
 * cada um desenha ([frame]), em segundos desde a primeira imagem, num ecrã de 1920×1080. Três montam o mesmo logo e
 * saem dele de maneiras diferentes; a quarta é uma TV antiga ([oldTv], com os números em [OldTv]):
 *  - [Prefs.Openings.DOORS]: uma linha entre o GOAT e o TV, e as duas metades afastam-se;
 *  - [Prefs.Openings.THROUGH]: o canal aparece dentro do T e do V, e entra-se pelo T;
 *  - [Prefs.Openings.CORNER]: o logo encolhe para o canto de cima à direita, fica um momento e apaga-se;
 *  - [Prefs.Openings.OLD_TV] e [Prefs.Openings.OLD_TV_SILENT]: o logo desfaz-se em chuva, que abre para o canal.
 *
 * Com o logo montado, espera-se pela imagem do canal ([ready]), com a luz a passar de vez em quando. Sem canal (as
 * boas-vindas, o PIN, um erro, as listas ainda a carregar) desvanece-se, sem mais.
 *
 * As três primeiras são só imagens prontas que andam, crescem ou se apagam: nada que uma box fraca não faça.
 */
class OpeningTimeline(val style: String) {
    /** A TV antiga: desenha-se à parte ([OldTv]). */
    val oldTv = style == Prefs.Openings.OLD_TV || style == Prefs.Openings.OLD_TV_SILENT

    /** O canal já tem imagem (ou toca, numa rádio), ou o player já tem o que mostrar (um erro). */
    @Volatile var ready = false

    /** Não há canal por baixo. */
    @Volatile var nothing = false

    /** Há um player por baixo (o canal pode estar lento). */
    @Volatile var player = false

    /**
     * Quem desenha tem uma fotografia do canal (antes de [ready]): abre para ela sem deixar de tapar o ecrã, e só no fim
     * passa ao canal ao vivo. Ver covers.
     */
    @Volatile var photo = false

    /**
     * Na TV antiga, quem desenha tapa sempre o ecrã (não se vê o canal através da chuva): sem [photo], ela desfaz-se em
     * preto e o preto desvanece-se.
     */
    @Volatile var veiled = false

    /** Já é hora de tirar a fotografia: tirada muito antes de abrir, no fim via-se o canal dar um salto. */
    @Volatile var wantsPhoto = false
        private set

    /** Quando sai para o canal; -1 por decidir. */
    @Volatile var openAt = -1.0
        private set

    /** Quando se desvanece, por não haver canal; -1 se não. */
    @Volatile var fadeAt = -1.0
        private set

    /** Quando uma tecla a saltou; -1 se não. */
    @Volatile var skipAt = -1.0
        private set

    /** O logo está montado. */
    private val built = when (style) {
        Prefs.Openings.THROUGH -> 0.95
        Prefs.Openings.CORNER -> 1.12
        Prefs.Openings.OLD_TV, Prefs.Openings.OLD_TV_SILENT -> OldTv.STATIC
        else -> 1.02
    }

    val decided: Boolean get() = openAt >= 0 || fadeAt >= 0 || skipAt >= 0

    private val lead = if (oldTv) OldTv.TUNE_LEAD else LEAD

    fun step(t: Double) {
        if (!wantsPhoto && t >= (if (oldTv) built - PHOTO_LEAD else 0.0)) wantsPhoto = true
        if (decided || t < built - lead - 1e-6) return
        // Na TV antiga o som de sintonizar começa já, e a imagem vem a seguir.
        val at = maxOf(built, t + if (photo && ready && !nothing && !oldTv) 0.02 else lead)
        when {
            nothing -> fadeAt = at
            ready -> openAt = at
            // A TV antiga abre na mesma para o player, com o que ele tiver.
            t >= built + (if (player) MAX_CHANNEL else MAX_LOADING) -> if (oldTv && player) openAt = at else fadeAt = at
        }
    }

    fun skip(t: Double) {
        if (skipAt < 0) skipAt = if (covers(t)) t + SKIP_LEAD else t
    }

    /** Ainda tapa o ecrã inteiro, sem transparência nenhuma. */
    fun covers(t: Double): Boolean = when {
        skipAt >= 0 && t >= skipAt -> false
        oldTv && fadeAt >= 0 -> t < fadeAt + OldTv.OFF_LENGTH
        oldTv && openAt >= 0 -> t < openAt + if (veiled) OldTv.TUNE_LENGTH else 0.0
        fadeAt >= 0 -> t < fadeAt
        openAt >= 0 -> t < openAt + if (photo) photoLength else if (doors) LINE else 0.0
        else -> true
    }

    /**
     * Já é hora de o canal ir para o ecrã, quando a abertura o mostra a mexer-se: um pouco antes de ela sair (as imagens
     * vão para o ecrã 50 ms antes da hora), ou já, se afinal não se abre para ele.
     */
    fun lands(t: Double): Boolean = skipAt >= 0 || fadeAt >= 0 && t >= fadeAt || openAt >= 0 && t >= openAt + photoLength - LAND_LEAD

    /** O que fica por cima do canal (o logo no canto) já tem de estar também na janela: a camada vai sair. */
    fun joins(t: Double): Boolean = style == Prefs.Openings.CORNER && openAt >= 0 && t >= openAt + photoLength - 2 * LAND_LEAD

    /** A abertura acabou, mas ainda pode esperar que o canal chegue ao ecrã. */
    fun waits(t: Double): Boolean = skipAt < 0 && openAt >= 0 && t < openAt + photoLength + MAX_LANDING

    /** O ecrã de baixo já está à vista: as teclas são para ele. */
    fun landed(t: Double): Boolean = finished(t) || style == Prefs.Openings.CORNER && openAt >= 0 && t >= openAt + MOVE

    fun finished(t: Double): Boolean =
        skipAt >= 0 && t >= skipAt + SKIP_FADE || fadeAt >= 0 && t >= fadeAt + (if (oldTv) OldTv.OFF_LENGTH + OldTv.OFF_FADE else FADE) ||
            openAt >= 0 && t >= openAt + length + if (oldTv && veiled && !photo) OldTv.OFF_FADE else 0.0

    /** [veiled]: a opacidade do preto que fica depois de a camada da TV antiga sair. */
    fun veil(t: Double): Double {
        val black = OldTv.veil(t, fadeAt, skipAt)
        // Aberta para a fotografia: por baixo está já o canal.
        if (openAt >= 0 && photo) return 0.0
        return if (openAt < 0) black else black * (1 - OldTv.sine(OldTv.seg(t, openAt + length, openAt + length + OldTv.OFF_FADE)))
    }

    /** Na TV antiga com som: o volume do canal, que entra com a imagem e não por baixo da chuva. */
    fun channelGain(t: Double): Double = when {
        skipAt >= 0 -> maxOf(seg(t, skipAt, skipAt + SKIP_FADE), 0.01)
        fadeAt >= 0 -> if (t >= fadeAt + OldTv.OFF_LENGTH) 1.0 else 0.0
        openAt >= 0 -> seg(t, openAt + 0.20, openAt + OldTv.TUNE_LENGTH)
        else -> 0.0
    }

    private val length = when (style) {
        Prefs.Openings.THROUGH -> 1.20
        Prefs.Openings.CORNER -> LEAVE + 0.40
        Prefs.Openings.OLD_TV, Prefs.Openings.OLD_TV_SILENT -> OldTv.TUNE_LENGTH
        else -> LINE + OPEN
    }

    /** Até quando se abre para a fotografia: até ao fim, ou até o logo pousar no canto. */
    private val photoLength = if (style == Prefs.Openings.CORNER) MOVE + 0.05 else length

    /** Com [photo]: quanto ela está aumentada (aproxima-se do canal enquanto se abre) e quanto se vê do resto do ecrã. */
    fun photoZoom(t: Double): Double = 1 + 0.035 * (1 - sine(seg(t - openAt, 0.0, photoLength)))
    fun photoRest(t: Double): Double = sine(seg(t - openAt, photoLength - 0.4, photoLength - 0.05))

    /** O mesmo valor enquanto a imagem não muda (o logo parado no canto): quem desenha não precisa de repetir. */
    fun moment(t: Double): Double {
        if (style != Prefs.Openings.CORNER || openAt < 0 || skipAt >= 0) return t
        val settled = openAt + SWEEP_EVERY * SWEEP_PART + 0.05
        return if (t > settled && t < openAt + LEAVE) settled else t
    }

    private val doors: Boolean get() = style != Prefs.Openings.THROUGH && style != Prefs.Openings.CORNER

    /** Os números da imagem em [t], pela ordem das constantes F_* (na TV antiga, as de [OldTv]). */
    fun frame(t: Double): FloatArray {
        if (oldTv) return OldTv.frame(t, openAt, fadeAt, skipAt)
        val out = FloatArray(FRAME_SIZE)
        val o = if (openAt >= 0) t - openAt else -1.0
        out[F_LIGHT] = sine(seg(t, 0.0, 0.25))
        out[F_BG] = 1.0
        out[F_ALPHA] = 1.0
        out[F_ZOOM] = 1.0
        out[F_SWEEP] = sweep(t)
        letters(out, t)
        when (style) {
            Prefs.Openings.THROUGH -> through(out, o)
            Prefs.Openings.CORNER -> corner(out, o)
            else -> doors(out, o)
        }
        if (fadeAt >= 0) out[F_ALPHA] = 1 - sine(seg(t, fadeAt, fadeAt + FADE))
        if (skipAt >= 0) out[F_ALPHA] = out[F_ALPHA] * (1.0 - seg(t, skipAt, skipAt + SKIP_FADE))
        return out
    }

    /** Como cada letra entra: o T e o V sobem, o GOAT aparece a seguir (nas portas, abre a partir do centro). */
    private fun letters(out: FloatArray, t: Double) {
        val first = if (doors) 0.10 else 0.05
        for (i in 0 until 6) {
            val goat = i >= 2
            val at = if (goat) (if (doors) 0.04 else 0.25) + (i - 2) * 0.05 else first + i * 0.09
            val e = quint(seg(t, at, at + when { goat && doors -> 0.66; goat -> 0.54; else -> 0.56 }))
            if (goat && doors) out[F_LETTER + i * 3] = (CENTRE_X - GOAT_CENTRES[i - 2]) * 0.35 * (1 - e)
            else out[F_LETTER + i * 3 + 1] = (if (goat) 24 else 42) * (1 - e)
            out[F_LETTER + i * 3 + 2] = cubic(seg(t, at, at + 0.30))
        }
    }

    /** A luz que atravessa o TV: uma vez ao montar, e de vez em quando enquanto se espera. -1: não há. */
    private fun sweep(t: Double): Double {
        val first = built - if (doors) 0.36 else 0.48
        if (t < first) return -1.0
        val turn = floor((t - first) / SWEEP_EVERY)
        val from = first + turn * SWEEP_EVERY
        val until = listOf(openAt, fadeAt, skipAt).filter { it >= 0 }.minOrNull()
        if (turn > 0 && until != null && from > until) return -1.0
        val p = (t - from) / (SWEEP_EVERY * SWEEP_PART)
        // A primeira é mais rápida: faz parte de montar o logo.
        return (if (turn == 0.0) (t - from) / 0.5 else p).takeIf { it < 1 } ?: -1.0
    }

    private fun doors(out: FloatArray, o: Double) {
        if (o < 0) return
        val open = inOut(seg(o, LINE, LINE + OPEN))
        out[F_LINE] = (1920 + 40) * inOut(seg(o, 0.0, LINE))
        out[F_LINE_ALPHA] = 0.9 * (1 - seg(open, 0.55, 1.0))
        out[F_LINE_HEIGHT] = if (open > 0) 2.0 else 3.0
        out[F_DOOR_TOP] = SPLIT_Y * open
        out[F_DOOR_BOTTOM] = (1080 - SPLIT_Y) * open
    }

    private fun through(out: FloatArray, o: Double) {
        val u = seg(o, 0.50, 1.20)
        val k = inOut(seg(o, 0.50, 1.0))
        out[F_ANCHOR_X] = STEM_X
        out[F_ANCHOR_Y] = STEM_Y
        out[F_CAM_X] = lerp(STEM_X, 960.0, k)
        out[F_CAM_Y] = lerp(STEM_Y, 540.0, k)
        out[F_ZOOM] = exp(ln(27.0) * u.pow(1.75))
        out[F_INSIDE] = sine(seg(o, 0.0, 0.30))
        out[F_EDGE] = out[F_INSIDE] * 0.9 * (1 - seg(u, 0.2, 0.7))
        for (i in 2 until 6) out[F_LETTER + i * 3 + 2] = out[F_LETTER + i * 3 + 2] * (1 - seg(u, 0.35, 0.75))
    }

    private fun corner(out: FloatArray, o: Double) {
        val m = inOut(seg(o, 0.0, MOVE))
        val gone = 1 - sine(seg(o, LEAVE, LEAVE + 0.40))
        out[F_BG] = 1 - sine(seg(o, 0.03, 0.48))
        out[F_ANCHOR_X] = CENTRE_X
        out[F_ANCHOR_Y] = CENTRE_Y
        out[F_CAM_X] = lerp(CENTRE_X, CORNER_X, m)
        out[F_CAM_Y] = lerp(CENTRE_Y, CORNER_Y, m) + 46 * sin(PI * m)
        out[F_ZOOM] = lerp(1.0, 0.235, m)
        out[F_SHADE] = sine(seg(o, 0.03, 0.48)) * gone
        for (i in 0 until 6) out[F_LETTER + i * 3 + 2] = out[F_LETTER + i * 3 + 2] * gone
    }

    private operator fun FloatArray.set(i: Int, v: Double) = set(i, v.toFloat())

    companion object {
        /** O logo montado e parado, com a luz em [sweep] (-1: sem luz): o ecrã de carregamento. */
        fun still(sweep: Double): FloatArray = OpeningTimeline(Prefs.Openings.DOORS).frame(1.0).also { it[F_SWEEP] = sweep.toFloat(); for (i in 0 until 6) { it[F_LETTER + i * 3] = 0f; it[F_LETTER + i * 3 + 1] = 0f; it[F_LETTER + i * 3 + 2] = 1f } }

        /** Decide-se um pouco antes: dá tempo a quem desenha de preparar a parte com transparência. */
        const val LEAD = 0.12
        /** Na TV antiga, quanto antes de abrir se fotografa o canal (demora umas dezenas de ms). */
        private const val PHOTO_LEAD = 0.42
        private const val SKIP_LEAD = 0.06
        private const val LAND_LEAD = 0.05
        /** Um canal que pára mesmo no fim: até quando fica a última imagem dele. */
        private const val MAX_LANDING = 1.5
        const val SKIP_FADE = 0.25
        const val FADE = 0.45
        /** Quanto se espera a mais por um canal lento, e pelas listas. */
        const val MAX_CHANNEL = 3.5
        const val MAX_LOADING = 2.5
        private const val LINE = 0.34
        private const val OPEN = 0.70
        private const val MOVE = 0.80
        private const val LEAVE = 2.48
        private const val SWEEP_EVERY = 1.8
        private const val SWEEP_PART = 0.6

        /** A cor do fundo a acender-se do preto (0–1). */
        const val F_LIGHT = 0
        /** A opacidade do fundo, por cima do canal. */
        const val F_BG = 1
        /** A opacidade de tudo. */
        const val F_ALPHA = 2
        /** O ponto [F_ANCHOR_X], [F_ANCHOR_Y] do logo desenha-se em [F_CAM_X], [F_CAM_Y], [F_ZOOM] vezes maior. */
        const val F_CAM_X = 3
        const val F_CAM_Y = 4
        const val F_ZOOM = 5
        const val F_ANCHOR_X = 6
        const val F_ANCHOR_Y = 7
        /** Quanto do canal se vê dentro do T e do V, e o contorno deles. */
        const val F_INSIDE = 8
        const val F_EDGE = 9
        /** Quanto cada metade já se afastou, e a linha entre as duas (largura, opacidade, altura). */
        const val F_DOOR_TOP = 10
        const val F_DOOR_BOTTOM = 11
        const val F_LINE = 12
        const val F_LINE_ALPHA = 13
        const val F_LINE_HEIGHT = 14
        /** A sombra por trás do logo no canto. */
        const val F_SHADE = 15
        /** Onde vai a luz pelo TV (0–1); -1: não há. */
        const val F_SWEEP = 16
        /** Seis letras (T, V, G, O, A, T): x, y e opacidade. */
        const val F_LETTER = 17
        const val FRAME_SIZE = F_LETTER + 6 * 3

        /** Onde o ecrã se parte em dois (entre o GOAT e o TV). */
        const val SPLIT_Y = 411.0
        const val CENTRE_X = 963.0
        const val CENTRE_Y = 532.0
        const val CORNER_X = 1732.0
        const val CORNER_Y = 126.0
        private const val STEM_X = 775.5
        private const val STEM_Y = 645.0
        private val GOAT_CENTRES = doubleArrayOf(676.0, 868.2, 1066.8, 1255.0)

        private fun seg(t: Double, a: Double, b: Double) = ((t - a) / (b - a)).coerceIn(0.0, 1.0)
        private fun lerp(a: Double, b: Double, t: Double) = a + (b - a) * t
        private fun sine(t: Double) = 0.5 - 0.5 * cos(PI * t)
        private fun cubic(t: Double) = 1 - (1 - t).pow(3)
        private fun quint(t: Double) = 1 - (1 - t).pow(5)
        private fun inOut(t: Double) = if (t < 0.5) 16 * t.pow(5) else 1 - (2 - 2 * t).pow(5) / 2
    }
}

/**
 * O logo das aberturas, num ecrã de 1920×1080: a imagem opening_logo (ao dobro do tamanho) é a caixa [LEFT], [TOP] …
 * [RIGHT], [BOTTOM], com cada letra no seu sítio.
 */
object OpeningLogo {
    const val LEFT = 624f
    const val TOP = 276f
    const val RIGHT = 1302f
    const val BOTTOM = 788f

    /** Quanto a imagem opening_shadow (a sombra, a metade do tamanho) sai para fora dessa caixa. */
    const val SHADOW = 110f

    /** Onde está cada letra (T, V, G, O, A, T): esquerda, cima, direita, baixo. */
    val letters: List<FloatArray> = listOf(
        floatArrayOf(624f, 440f, 927f, 788f), floatArrayOf(927f, 440f, 1302f, 788f),
        floatArrayOf(624f, 276f, 770f, 388f), floatArrayOf(770f, 276f, 967f, 388f), floatArrayOf(967f, 276f, 1166f, 388f), floatArrayOf(1166f, 276f, 1302f, 388f),
    )

    /** Os cantos do T e do V (x, y, x, y…): por eles se vê o canal. */
    val t: FloatArray = floatArrayOf(631.5f, 448.5f, 921f, 448.5f, 921f, 511.5f, 814.5f, 511.5f, 814.5f, 780f, 736.5f, 780f, 736.5f, 511.5f, 631.5f, 511.5f)
    val v: FloatArray = floatArrayOf(933f, 448.5f, 1017f, 448.5f, 1116.5f, 681f, 1216.5f, 448.5f, 1294.5f, 448.5f, 1152f, 780f, 1075.5f, 780f)

    /** O fundo: um azul-escuro que vem do canto (raio em x a partir de [BG_X], 0), em cores ARGB e onde está cada uma. */
    const val BG_X = 384f
    const val BG_RADIUS = 2208f
    val bgColors: IntArray = intArrayOf(0xFF142248.toInt(), 0xFF0C1530.toInt(), 0xFF070B1A.toInt(), 0xFF04060F.toInt())
    val bgStops: FloatArray = floatArrayOf(0f, 0.35f, 0.75f, 1f)
}
