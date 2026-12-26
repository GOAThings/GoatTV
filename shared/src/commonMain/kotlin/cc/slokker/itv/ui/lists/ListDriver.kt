package cc.slokker.itv.ui.lists

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** O que uma tecla pede a quem tem a lista. */
enum class ListAction { NONE, STEP, MOVED, GROUPS, GUIDE, CLOSE, PLAY, PICK, SHORTCUT, BACK, FAVORITE, OPTIONS }

/** O que a lista mostra. */
enum class ListLevel { CHANNELS, GROUPS, PLAYLISTS, OPTIONS }

/**
 * A lista ao lado da imagem ([Beside]) para quem não a desenha com o Compose (a Apple TV): onde se está, o que cada tecla faz e o que se pinta em cada
 * momento ([scene]). As regras são as do Android (ListState e ListFace), sobre os mesmos movimentos. As horas são em segundos.
 */
class ListDriver {
    private val motion = Beside()

    /** A posição da roda ([ListWheel]). */
    var at = 0
        private set

    /** O canal em que se está; −1 sem nenhum. */
    val chosen: Int get() = ListWheel.item(at, count)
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

    /** Os atalhos, à esquerda dos grupos: quantos, onde começam os escolhidos nas definições, e o que é escolhido ao chegar (as Definições). */
    var shortcuts = 0
        private set
    private var own = 0
    private var home = 0

    /** Está-se neles, e em qual. */
    var inShortcuts = false
        private set
    var pick = 0
        private set

    // ---- O que se sabe ----

    /** As medidas do ecrã (nas do desenho), e se as animações estão desligadas. */
    fun fit(wide: Float, high: Float, still: Boolean) {
        motion.wide = wide
        motion.screen = high
        motion.still = still
    }

    /** Os canais: quantos, qual está a dar (−1 nenhum destes), e em qual se fica (o que estava escolhido, se ainda lá está). */
    fun channels(count: Int, playing: Int, keep: Int) {
        this.count = count
        this.playing = playing
        at = keep.coerceIn(0, max(0, count - 1))
        if (opened && level == ListLevel.CHANNELS) motion.jump(at)
    }

    /** Mudou só o canal que está a dar. */
    fun nowPlaying(index: Int) {
        playing = index
    }

    /** As linhas de palavras: quantas, e a escolhida. */
    fun words(rows: Int, chosen: Int, now: Double) {
        this.rows = rows
        row = chosen.coerceIn(0, max(0, rows - 1))
        if (level != ListLevel.CHANNELS) motion.group(row, now, jump = true)
    }

    fun shortcuts(count: Int, own: Int, home: Int) {
        shortcuts = count
        this.own = own
        this.home = home.coerceIn(0, max(0, count - 1))
        pick = pick.coerceIn(0, max(0, count - 1))
    }

    // ---- Abrir, fechar e mudar de lado ----

    /** Abre no canal que está a dar, ou no primeiro. */
    fun open(now: Double) {
        opened = true
        guided = false
        inShortcuts = false
        level = ListLevel.CHANNELS
        at = max(0, playing)
        motion.open(at, now)
    }

    fun close(now: Double) {
        if (!opened) return
        opened = false
        motion.close(now)
    }

    /** Com as definições abertas a imagem fica ao lado, também sem a lista. */
    fun keep(on: Boolean, now: Double) = motion.keep(on, now)

    /** Dos canais para as palavras ([ListLevel]), entre elas, ou de volta. */
    fun turn(to: ListLevel, now: Double) {
        if (to == level) return
        val was = level != ListLevel.CHANNELS
        val will = to != ListLevel.CHANNELS
        level = to
        if (will) motion.group(row, now, jump = true)
        if (inShortcuts) {
            inShortcuts = false
            if (will) motion.shortcuts(false, now) else motion.words(false, at, now)
        } else if (was && will) motion.renew(now) else motion.words(will, at, now)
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

    fun rests(now: Double): Boolean = motion.rests(now)

    // ---- As teclas ----

    /** Uma seta ([dx], [dy]: −1, 0 ou 1; [run]: a tecla está carregada). Diz o que mudou ou o que há a fazer. */
    fun press(dx: Int, dy: Int, run: Boolean, now: Double): ListAction = when {
        level == ListLevel.CHANNELS -> inChannels(dx, dy, run)
        inShortcuts -> inShortcuts(dx, dy, run, now)
        else -> inRows(dx, dy, run, now)
    }

    /** O passo que [press] pediu ([ListAction.STEP]). */
    fun step(run: Boolean, now: Double) = motion.step(at, now, run)

    /** OK. */
    fun select(): ListAction = when {
        level == ListLevel.CHANNELS -> if (chosen >= 0) ListAction.PLAY else ListAction.NONE
        inShortcuts -> if (pick in 0 until shortcuts) ListAction.SHORTCUT else ListAction.NONE
        row in 0 until rows -> ListAction.PICK
        else -> ListAction.NONE
    }

    /** OK a manter. */
    fun hold(): ListAction = when (level) {
        ListLevel.CHANNELS -> if (chosen >= 0) ListAction.FAVORITE else ListAction.NONE
        ListLevel.PLAYLISTS -> ListAction.OPTIONS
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

    private fun inRows(dx: Int, dy: Int, run: Boolean, now: Double): ListAction = when {
        // Nas listas de canais ← volta atrás, e nos grupos vai para os atalhos, já em cima das Definições.
        dx < 0 -> when {
            run -> ListAction.NONE
            level != ListLevel.GROUPS -> ListAction.BACK
            shortcuts == 0 -> ListAction.NONE
            else -> {
                inShortcuts = true
                pick = home
                motion.pick(pick, now, jump = true)
                motion.shortcuts(true, now)
                ListAction.MOVED
            }
        }
        dx > 0 -> if (level == ListLevel.GROUPS && !run && row in 0 until rows) ListAction.PICK else ListAction.NONE
        dy != 0 && row + dy in 0 until rows -> {
            row += dy
            motion.group(row, now, jump = false)
            ListAction.MOVED
        }
        else -> ListAction.NONE
    }

    private fun inShortcuts(dx: Int, dy: Int, run: Boolean, now: Double): ListAction = when {
        dx > 0 && !run -> {
            inShortcuts = false
            motion.shortcuts(false, now)
            ListAction.MOVED
        }
        dy != 0 && pick + dy in 0 until shortcuts -> {
            pick += dy
            motion.pick(pick, now, jump = false)
            ListAction.MOVED
        }
        else -> ListAction.NONE
    }

    // ---- O que se pinta ----

    /** Vê-se alguma coisa. */
    fun seen(now: Double): Boolean = motion.seen(now)

    fun scene(now: Double): ListScene = ListScene().also { s ->
        val m = motion
        if (!m.seen(now)) return@also
        s.alpha = m.alpha(now)
        s.picture = SceneBox(m.pictureX(now), m.pictureY(now), m.pictureWidth(now), m.pictureHeight(now), m.pictureRound(now))
        s.around = m.around(now)
        s.under = m.underAlpha(now)
        s.guideX = m.guideX(now)
        s.guideAlpha = m.guideAlpha(now) * s.alpha
        if (!m.listed(now)) return@also
        if (m.inShortcuts(now)) return@also shortcutScene(s, now)
        val words = m.inWords(now)
        val at = m.position(now)
        for (i in ceil(at - BesideLines.REACH).toInt()..floor(at + BesideLines.REACH).toInt()) {
            if (if (words) i !in 0 until rows else ListWheel.item(i, count) < 0) continue
            val d = i - at
            val alpha = m.rowAlpha(d, now)
            val dx = m.rowX(d, now)
            val nameAlpha = alpha * m.nameAlpha(d)
            val more = alpha * m.moreAlpha(d)
            if (words) {
                s.put(SpriteKind.ROW_NAME, i, BesideLines.TILE_LEFT + dx * 1.25f, m.nameY(d), nameAlpha, m.near(d))
                s.put(SpriteKind.ROW_MORE, i, BesideLines.TILE_LEFT + 1 + dx * 1.4f, m.moreY(d), more)
            } else {
                s.put(SpriteKind.TILE, i, BesideLines.TILE_LEFT + BesideLines.TILE_WIDTH / 2 + dx, m.rowY(d), alpha * m.tileAlpha(d), m.chosenScale(d, now))
                s.put(SpriteKind.NAME, i, BesideLines.NAME_LEFT + dx * 1.25f, m.nameY(d), nameAlpha, m.near(d))
                s.put(SpriteKind.MORE, i, BesideLines.NAME_LEFT + 1 + dx * 1.4f, m.moreY(d), more)
            }
        }
        if (!words || level == ListLevel.GROUPS) return@also
        val alpha = m.titleAlpha(now)
        s.put(SpriteKind.TITLE, 0, BesideLines.TILE_LEFT, 70f, alpha * 0.62f)
        s.put(SpriteKind.HINT, 0, BesideLines.TILE_LEFT, m.screen - 80, alpha * 0.46f)
    }

    private fun shortcutScene(s: ListScene, now: Double) {
        val m = motion
        val alpha = m.shortcutAlpha(now)
        val dx = m.shortcutX(now)
        for (i in 0 until shortcuts) {
            val y = m.shortcutY(i, shortcuts, own)
            val on = m.picked(i, now)
            s.put(SpriteKind.SHORTCUT, i, BesideLines.TILE_LEFT + Beside.SHORTCUT_SIDE / 2 + dx, y, alpha, on)
            s.put(SpriteKind.SHORTCUT_NAME, i, Beside.SHORTCUT_NAME + dx * 1.2f, y, alpha * Moving.mix(0.68f, 1f, on), on)
        }
        if (own in 1 until shortcuts) s.put(SpriteKind.OWN, 0, BesideLines.TILE_LEFT + 2 + dx, m.ownY(shortcuts, own), alpha * 0.6f)
    }
}
