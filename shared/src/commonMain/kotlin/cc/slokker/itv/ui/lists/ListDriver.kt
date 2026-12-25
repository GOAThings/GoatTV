package cc.slokker.itv.ui.lists

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** O que uma tecla pede a quem tem a lista. */
enum class ListAction { NONE, STEP, MOVED, GROUPS, GUIDE, CLOSE, PLAY, PICK, BUTTON, BACK, FAVORITE, OPTIONS }

/** O que a lista mostra. */
enum class ListLevel { CHANNELS, GROUPS, PLAYLISTS, OPTIONS }

/**
 * Uma das listas novas, para quem não a desenha com o Compose (a Apple TV): onde se está, o que cada tecla faz e o que se pinta em cada momento
 * ([scene]). As regras são as do Android (ListState e as classes de cada lista), sobre os mesmos movimentos. As horas são em segundos.
 *
 * [style]: "island" (ao lado), "beside" (a imagem dá lugar) ou "top" (na ilha).
 */
class ListDriver(val style: String) {
    private val side = SideIsland()
    private val beside = Beside()
    private val top = TopList()
    private val motion: ListMotion = when (style) {
        BESIDE -> beside
        TOP -> top
        else -> side
    }
    private val join = SoftJoin()

    /** A posição da roda ([ListWheel]). */
    var at = 0
        private set

    /** O canal em que se está; −1 sem nenhum. */
    val chosen: Int get() = ListWheel.item(at, motion.count)
    var count = 0
        private set
    var playing = -1
        private set
    var level = ListLevel.CHANNELS
        private set
    var opened = false
        private set
    var guided = false
        private set

    /** A linha escolhida nos grupos (ou nas listas de canais e nas opções), e quantas há. */
    var row = 0
        private set
    var rows = 0
        private set

    /** Os botões ao pé dos grupos: quantos em cada fila; o escolhido (−1: nenhum). Na lista da ilha são mais linhas: a primeira é [firstButton]. */
    var foot: List<Int> = emptyList()
        private set
    var footRow = -1
        private set
    var footAt = 0
        private set
    var firstButton = -1
        private set

    // ---- O que se sabe ----

    /** As medidas do ecrã (nas do desenho), a largura do guia, quanto cresce a letra, e se as animações estão desligadas. */
    fun fit(wide: Float, high: Float, guide: Float, text: Float, still: Boolean) {
        motion.screen = high
        motion.still = still
        side.guideWidth = guide
        side.rowHeight = SideIsland.ROW * text.coerceAtLeast(1f)
        beside.wide = wide
        beside.guideWidth = min(guide, wide * 0.46f)
        top.wide = wide
        top.guideWidth = guide
        top.line = TopList.LINE * text.coerceIn(1f, 1.3f)
    }

    /** As palavras do escolhido: a largura e a altura delas. */
    fun said(width: Float, height: Float, now: Double) {
        side.dropHeight = max(SideIsland.DROP, height + 2 * DROP_EDGE)
        if (opened) motion.fit(width, now)
    }

    /** Os canais: quantos, qual está a dar (−1 nenhum destes), e em qual se fica (o que estava escolhido, se ainda lá está). */
    fun channels(count: Int, playing: Int, keep: Int, now: Double) {
        this.count = count
        this.playing = playing
        motion.count = count
        at = keep.coerceIn(0, max(0, count - 1))
        if (opened && level == ListLevel.CHANNELS) motion.jump(at, now)
    }

    /** Mudou só o canal que está a dar. */
    fun nowPlaying(index: Int) {
        playing = index
    }

    /** As linhas de palavras: quantas, a escolhida, os botões ao pé delas ou (na lista da ilha) a partir de que linha são botões. */
    fun words(rows: Int, chosen: Int, foot: List<Int>, firstButton: Int, now: Double) {
        this.rows = rows
        this.foot = foot
        this.firstButton = firstButton
        top.groupsCount = rows
        row = chosen.coerceIn(0, max(0, rows - 1))
        motion.footRows = if (level == ListLevel.GROUPS || level == ListLevel.CHANNELS) foot.size else 0
        if (footRow >= foot.size) footRow = -1
        if (level != ListLevel.CHANNELS) motion.group(row, rows, now, jump = true)
    }

    // ---- Abrir, fechar e mudar de lado ----

    /** Abre no canal que está a dar, ou no primeiro. */
    fun open(words: Float, now: Double) {
        opened = true
        guided = false
        level = ListLevel.CHANNELS
        footRow = -1
        at = max(0, playing)
        motion.open(at, words, now)
    }

    fun close(now: Double) {
        if (!opened) return
        opened = false
        motion.close(now)
    }

    /** Dos canais para as palavras ([ListLevel]), entre elas, ou de volta. [words]: a largura das do canal escolhido. */
    fun turn(to: ListLevel, words: Float, now: Double) {
        if (to == level) return
        val was = level != ListLevel.CHANNELS
        val will = to != ListLevel.CHANNELS
        level = to
        footRow = -1
        motion.footRows = if (to == ListLevel.GROUPS || to == ListLevel.CHANNELS) foot.size else 0
        if (was && will) motion.renew(now) else motion.groups(will, at, words, now)
        if (will) motion.group(row, rows, now, jump = true)
    }

    fun guide(on: Boolean, now: Double) {
        guided = on
        motion.guide(on, now)
    }

    /** OK num canal: a lista sai com ele. */
    fun choose(now: Double) {
        opened = false
        motion.choose(now)
    }

    /** A forma já é da ilha dos avisos. */
    fun gone() {
        opened = false
        motion.gone()
    }

    fun tick(now: Double) = motion.tick(now)
    fun rests(now: Double): Boolean = motion.rests(now)

    // ---- As teclas ----

    /** Uma seta ([dx], [dy]: −1, 0 ou 1; [run]: a tecla está carregada). Diz o que mudou ou o que há a fazer. */
    fun press(dx: Int, dy: Int, run: Boolean, now: Double): ListAction = if (level == ListLevel.CHANNELS) inChannels(dx, dy, run) else inRows(dx, dy, run, now)

    /** O passo que [press] pediu ([ListAction.STEP]), já com a largura das palavras do canal a que se chegou. */
    fun step(words: Float, run: Boolean, now: Double) {
        motion.step(at, words, now, run)
    }

    /** OK. */
    fun select(): ListAction = when {
        level == ListLevel.CHANNELS -> if (chosen >= 0) ListAction.PLAY else ListAction.NONE
        footRow >= 0 -> ListAction.BUTTON
        row in 0 until rows -> ListAction.PICK
        else -> ListAction.NONE
    }

    /** OK a manter. */
    fun hold(): ListAction = when {
        level == ListLevel.CHANNELS -> if (chosen >= 0) ListAction.FAVORITE else ListAction.NONE
        level == ListLevel.PLAYLISTS && footRow < 0 -> ListAction.OPTIONS
        else -> ListAction.NONE
    }

    private fun inChannels(dx: Int, dy: Int, run: Boolean): ListAction = when {
        dx < 0 -> if (run) ListAction.NONE else ListAction.GROUPS
        // → abre o guia do canal (sem canal nenhum, fecha a lista).
        dx > 0 -> if (run) ListAction.NONE else if (chosen >= 0) ListAction.GUIDE else ListAction.CLOSE
        dy != 0 && count > 1 -> {
            at = ListWheel.step(at, dy, count)
            ListAction.STEP
        }
        else -> ListAction.NONE
    }

    private fun inRows(dx: Int, dy: Int, run: Boolean, now: Double): ListAction {
        if (footRow >= 0) return inFoot(dx, dy)
        return when {
            // Nas listas de canais ← volta atrás, e nos grupos vai para os botões.
            dx < 0 -> if (run) ListAction.NONE else if (level == ListLevel.GROUPS) toButtons(now) else ListAction.BACK
            dx > 0 -> if (level == ListLevel.GROUPS && !run && row in 0 until rows) ListAction.PICK else ListAction.NONE
            row + dy in 0 until rows && dy != 0 -> goTo(row + dy, now)
            // Por baixo do último grupo estão os botões (com a tecla carregada, pára-se nele).
            dy > 0 && level == ListLevel.GROUPS && !run && foot.isNotEmpty() -> toFoot()
            else -> ListAction.NONE
        }
    }

    private fun goTo(index: Int, now: Double): ListAction {
        row = index
        motion.group(row, rows, now, jump = false)
        return ListAction.MOVED
    }

    private fun toButtons(now: Double): ListAction = when {
        foot.isNotEmpty() -> toFoot()
        // São linhas a seguir aos grupos: a primeira delas (e, já nelas, o primeiro grupo).
        firstButton in 0 until rows -> goTo(if (row < firstButton) firstButton else 0, now)
        else -> ListAction.NONE
    }

    private fun toFoot(): ListAction {
        footRow = 0
        footAt = 0
        return ListAction.MOVED
    }

    private fun inFoot(dx: Int, dy: Int): ListAction {
        when {
            dx != 0 -> footAt = (footAt + dx).coerceIn(0, foot[footRow] - 1)
            dy < 0 && footRow == 0 -> footRow = -1
            footRow + dy in foot.indices -> {
                footRow += dy
                footAt = footAt.coerceAtMost(foot[footRow] - 1)
            }
        }
        return ListAction.MOVED
    }

    /** O sítio do guia de um canal, todo aberto. */
    val guidePlace: SceneBox get() = when (style) {
        BESIDE -> SceneBox(Beside.GUIDE_LEFT, GUIDE_EDGE, beside.guideWidth, beside.screen - 2 * GUIDE_EDGE, 0f)
        TOP -> {
            val from = TopList.TOP + TopList.HEIGHT + top.line - TopList.LINE + TopList.GUIDE_GAP
            SceneBox((top.wide - top.guideWidth) / 2, from, top.guideWidth, top.screen - TopList.GUIDE_EDGE - from, SideIsland.GUIDE_RADIUS)
        }
        else -> SceneBox(SideIsland.LEFT + SideIsland.WIDTH + SideIsland.GUIDE_GAP, side.centre - side.tall / 2, side.guideWidth, side.tall, SideIsland.GUIDE_RADIUS)
    }

    // ---- O voo para a ilha dos avisos ----

    /** A lista desta entrega a forma dela à ilha. */
    val flies: Boolean get() = style != BESIDE

    /** À hora certa, a forma que voa: esquerda, cimo, largura, altura, cantos, e o meio e a largura do mosaico dentro dela; antes disso, vazio. */
    fun flight(now: Double): List<Float> {
        if (style == TOP) {
            if (now < top.fliesAt) return emptyList()
            val w = top.width(now)
            return listOf(top.left(now), top.top(now), w, top.height(now), top.radius(now), TopList.ROW_LEFT + TopList.TILE_WIDTH / 2 - (TopList.WIDTH - w) / 2, TopList.TILE_WIDTH)
        }
        if (style != SIDE || now < side.fliesAt) return emptyList()
        val h = side.dropHeight
        return listOf(SideIsland.LEFT, side.centre - h / 2, SideIsland.WIDTH + side.dropLength(now), h, h / 2, SideIsland.WIDTH / 2, SideIsland.TILE_WIDTH * side.tileScale(0f, now))
    }

    // ---- O que se pinta ----

    /** Vê-se alguma coisa. */
    fun seen(now: Double): Boolean = when (style) {
        BESIDE -> beside.seen(now)
        TOP -> top.seen(now)
        else -> side.seen(now)
    }

    fun scene(now: Double): ListScene = ListScene().also {
        if (seen(now)) when (style) {
            BESIDE -> besideScene(it, now)
            TOP -> topScene(it, now)
            else -> sideScene(it, now)
        }
    }

    private fun near(position: Float, reach: Float): IntRange = ceil(position - reach).toInt()..floor(position + reach).toInt()

    private fun sideScene(s: ListScene, now: Double) {
        val m = side
        s.alpha = m.alpha(now)
        s.shade = m.shade(now)
        val left = m.left(now)
        val w = m.width(now)
        val end = left + w
        val half = m.height(now) / 2
        val middle = m.centre
        s.forms += SceneBox(left, middle - half, w, 2 * half, m.radius(now))
        val aside = m.guideSeen(now)
        val to = if (aside) m.guideRight(now) else end + m.dropLength(now)
        val dropHalf = (if (aside) m.guideHeight(now) else m.dropHeight) / 2
        val dropRound = if (aside) m.guideRadius(now) else dropHalf
        val soft = if (aside) m.guideFillet(now) else m.fillet(now)
        val joined = to - end > 1 && soft > 0.5f && join.fit(end, half, m.radius(now), to, dropHalf, dropRound, soft)
        if (joined || aside) {
            val from = if (joined) max(left, end - 2 * dropRound) else m.guideLeft(now)
            // (Quando mal começou a sair ainda é mais estreita do que alta.)
            s.forms += SceneBox(from, middle - dropHalf, to - from, 2 * dropHalf, min(dropRound, (to - from) / 2))
            s.joinedAt = end
            s.folded = joined && m.folded(now)
        }
        if (joined && join.sweep < -1) s.corner = listOf(join.x, middle + join.y, join.r, join.from, join.sweep, middle)
        if (aside) {
            val guideLeft = m.guideLeft(now)
            s.guide = SceneBox(guideLeft, middle - dropHalf, to - guideLeft, 2 * dropHalf, dropRound)
            s.guideAlpha = m.guideWords(now) * s.alpha
        }
        if (m.words(now)) return sideRows(s, now, left, w)
        // Enquanto a cápsula cresce ou se dobra, só o do meio está de certeza dentro dela.
        val clear = if (m.whole(now)) CLEAR else 0.5f
        val cut = half - 14
        val inside = if (cut > 0) s.clip(left, middle - cut, w, 2 * cut) else 0
        val at = m.position(now)
        val x = left + w / 2
        fun tile(i: Int, clip: Int) {
            if (ListWheel.item(i, count) < 0) return
            val d = i - at
            val alpha = m.tileAlpha(d, now)
            val scale = m.tileScale(d, now)
            val y = middle + m.tileY(d)
            s.put(SpriteKind.TILE, i, x, y, alpha, scale, clip)
            // O que está a dar, quando não é o escolhido: um ponto ao lado.
            if (playing >= 0 && ListWheel.item(i, count) == playing && abs(d) > 0.5f) s.put(SpriteKind.DOT, i, x - SideIsland.TILE_WIDTH * scale / 2 - 8, y, alpha, clip = clip)
        }
        if (inside > 0) for (i in near(at, SideIsland.REACH)) if (abs(i - at) > clear) tile(i, inside)
        s.capAlpha = ((m.fade(now) - 8) / 66).coerceIn(0f, 1f)
        for (i in near(at, clear)) tile(i, 0)
        // As palavras da gota: as de antes saem, as novas chegam.
        val from = SideIsland.LEFT + SideIsland.WIDTH + SideIsland.WORDS
        val room = SideIsland.LEFT + SideIsland.WIDTH + m.dropLength(now) - 18 - from
        if (room < 20) return
        val drop = s.clip(from, middle - m.dropHeight / 2, room, m.dropHeight)
        s.put(SpriteKind.LEFT_WORDS, 0, from, middle + m.oldY(now), m.oldAlpha(now), clip = drop)
        s.put(SpriteKind.WORDS, if (m.running) at.roundToInt() else this.at, from, middle + m.wordsY(now), m.wordsAlpha(now), clip = drop)
    }

    private fun sideRows(s: ListScene, now: Double, left: Float, w: Float) {
        val m = side
        val from = left + ROW_EDGE
        val quiet = if (footRow >= 0) 0.6f else 1f
        if (w - 2 * ROW_EDGE > 40) {
            val inside = s.clip(from, 0f, w - 2 * ROW_EDGE, m.screen)
            for (i in 0 until rows) s.put(SpriteKind.ROW, i, from, m.rowY(i, rows, now), m.rowAlpha(i, rows, now) * quiet, clip = inside)
        }
        val alpha = m.footAlpha(now)
        if (m.footRows == 0) {
            s.put(SpriteKind.TITLE, 0, from, m.titleY, alpha * 0.62f)
            s.put(SpriteKind.HINT, 0, from, m.hintY, alpha * 0.46f)
        }
        else foot.forEachIndexed { line, count -> for (i in 0 until count) button(s, line, i, left + m.buttonX(i, count), m.buttonY(line), alpha, left + SideIsland.GROUPS / 2, m.captionY, SpriteKind.CAPTION_MIDDLE) }
    }

    /** Um botão redondo, e o nome dele se é o escolhido. */
    private fun button(s: ListScene, line: Int, i: Int, x: Float, y: Float, alpha: Float, captionX: Float, captionY: Float, caption: SpriteKind) {
        val on = footRow == line && footAt == i
        s.put(SpriteKind.BUTTON, line * 100 + i, x, y, alpha, if (on) 1.06f else 1f)
        if (on) s.put(caption, line * 100 + i, captionX, captionY, alpha)
    }

    private fun besideScene(s: ListScene, now: Double) {
        val m = beside
        s.alpha = m.alpha(now)
        s.picture = SceneBox(m.pictureX(now), m.pictureY(now), m.pictureWidth(now), m.pictureHeight(now), m.pictureRound(now))
        val words = m.words(now)
        val at = m.position(now)
        val quiet = if (words && footRow >= 0) 0.6f else 1f
        for (i in near(at, Beside.REACH)) {
            if (if (words) i !in 0 until rows else ListWheel.item(i, count) < 0) continue
            val d = i - at
            val alpha = m.rowAlpha(d, now) * m.edge(m.rowY(d), now) * quiet
            val dx = m.rowX(d, now)
            val nameAlpha = alpha * m.nameAlpha(d)
            val more = alpha * m.moreAlpha(d)
            if (words) {
                s.put(SpriteKind.ROW_NAME, i, Beside.TILE_LEFT + dx * 1.25f, m.nameY(d), nameAlpha, m.near(d))
                s.put(SpriteKind.ROW_MORE, i, Beside.TILE_LEFT + 1 + dx * 1.4f, m.moreY(d), more)
            } else {
                s.put(SpriteKind.TILE, i, Beside.TILE_LEFT + Beside.TILE_WIDTH / 2 + dx, m.rowY(d), alpha * m.tileAlpha(d), m.tileScale(d, now))
                s.put(SpriteKind.NAME, i, Beside.NAME_LEFT + dx * 1.25f, m.nameY(d), nameAlpha, m.near(d))
                s.put(SpriteKind.MORE, i, Beside.NAME_LEFT + 1 + dx * 1.4f, m.moreY(d), more)
            }
        }
        val alpha = m.footAlpha(now)
        if (words && m.footRows > 0) foot.forEachIndexed { line, count ->
            for (i in 0 until count) button(s, line, i, m.buttonX(i), m.buttonY(line), alpha, Beside.TILE_LEFT + 2, m.captionY, SpriteKind.CAPTION)
        }
        else if (words) {
            s.put(SpriteKind.TITLE, 0, Beside.TILE_LEFT, 70f, alpha * 0.62f)
            s.put(SpriteKind.HINT, 0, Beside.TILE_LEFT, m.screen - 80, alpha * 0.46f)
        }
        val guide = m.guideAlpha(now)
        if (guide > 0.01f) {
            s.guide = SceneBox(m.guideX(now), GUIDE_EDGE, m.guideWidth, m.screen - 2 * GUIDE_EDGE, 0f)
            s.guideAlpha = guide * s.alpha
        }
    }

    private fun topScene(s: ListScene, now: Double) {
        val m = top
        s.alpha = m.alpha(now)
        s.shade = m.shade(now)
        val left = m.left(now)
        val up = m.top(now)
        val w = m.width(now)
        val h = m.height(now)
        s.forms += SceneBox(left, up, w, h, m.radius(now))
        if (m.guideSeen(now)) {
            val box = SceneBox(m.guideLeft(now), m.guideTop(now), m.guideWidth, m.guideBottom(now) - m.guideTop(now), m.guideRadius(now))
            if (box.h > 1) s.forms += box
            s.guide = box
            s.guideAlpha = m.guideWords(now) * s.alpha
        }
        s.plateAlpha = m.markAlpha(now) * 0.115f
        val high = m.line - TopList.MARK_LESS
        s.plate = SceneBox(left + TopList.MARK_EDGE, up + (h - high) / 2, w - 2 * TopList.MARK_EDGE, high, TopList.MARK_RADIUS)
        val inside = s.clip(left + CUT, up + CUT, w - 2 * CUT, h - 2 * CUT)
        val words = m.words(now)
        val at = m.position(now)
        // Uma linha tem sempre a largura da ilha aberta, e encolhe à volta do meio dela.
        fun x(from: Float, scale: Float) = m.wide / 2 + (from - TopList.WIDTH / 2) * scale
        for (i in near(at, 3.2f)) {
            if (if (words) i !in 0 until rows else ListWheel.item(i, count) < 0) continue
            val d = i - at
            val y = m.rowY(d, now)
            if (y + m.line / 2 < up || y - m.line / 2 > up + h) continue
            val alpha = m.rowAlpha(d, now)
            val scale = m.rowScale(d, now)
            s.put(if (words) SpriteKind.ROW_TILE else SpriteKind.TILE, i, x(TopList.ROW_LEFT + TopList.TILE_WIDTH / 2, scale), y, alpha, scale, inside)
            s.put(if (words) SpriteKind.ROW else SpriteKind.WORDS, i, x(TopList.ROW_LEFT + TopList.TILE_WIDTH + TopList.ROW_GAP, scale), y, alpha, scale, inside)
        }
    }

    companion object {
        const val SIDE = "island"
        const val BESIDE = "beside"
        const val TOP = "top"

        /** O que sobra da gota por cima e por baixo das palavras, as margens de um grupo na cápsula, e até onde os logótipos estão longe das pontas dela. */
        private const val DROP_EDGE = 20f
        private const val ROW_EDGE = 32f
        private const val CLEAR = 2.2f

        /** Onde as linhas da ilha se cortam: já por dentro dos cantos redondos. */
        private const val CUT = 9f

        /** A margem do guia que toma o lugar da lista. */
        private const val GUIDE_EDGE = 40f
    }
}
