package cc.slokker.itv.ui.lists

import android.view.KeyEvent
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.player.Panel

/** Onde se está na lista e as teclas. Tudo na thread do ecrã; o que se mexe por causa disso é com o [Beside]. */
@Stable
internal class ListState(private val face: ListFace) {
    private val motion get() = face.motion
    private val clock get() = face.clock

    /** A posição da roda ([ListWheel]). */
    var at by mutableIntStateOf(0)
        private set

    /** O canal de quem se vê o guia, também enquanto ele fecha. */
    var guide by mutableStateOf<Channel?>(null)
        private set

    // O que a composição traz.
    var actions: ListActions? = null
    var favorite: (Channel) -> Unit = {}
    var stepBack: () -> Unit = {}
    var rtl = false

    private var mode = Panel.None
    var level by mutableStateOf(Level.CHANNELS)
        private set
    var channels: List<Channel> = emptyList()
        private set
    var words: WordCache? = null
        private set
    var rows: List<WordRow> = emptyList()
        private set

    /** Os atalhos, à esquerda dos grupos: os da app e, a partir de [own], os escolhidos nas definições. Chega-se já em cima de [home]. */
    var shortcuts: List<Shortcut> = emptyList()
        private set
    var own = 0
        private set
    private var home = 0

    /** A linha escolhida nos grupos; e, à esquerda deles, o atalho. */
    var row by mutableIntStateOf(0)
        private set
    var inShortcuts by mutableStateOf(false)
        private set
    var pick by mutableIntStateOf(0)
        private set

    /** Escolheu-se um canal, e a lista ainda não começou a sair. */
    private var choosing = false
    private var guideOpen = false

    /** (Já se disse ao teste que o guia está todo à vista.) */
    private var guideStood = false
    private val ok = HeldKey()
    private val menu = HeldKey()

    /** Aberta, ou ainda a fechar-se. */
    var shown by mutableStateOf(false)
        private set

    /** Nada se mexe: se estava a fechar, já fechou. */
    fun rests() {
        guideGone()
        if (guideOpen && !guideStood && motion.guideAlpha(clock.now) > 0.95f) {
            guideStood = true
            ListSwitches.note { "guide stands" }
        }
        if (mode == Panel.None && !choosing) {
            shown = false
            // Fechou-se tudo do guia de um canal (viu-se o que está a dar): ele também sai, senão ficava com as teclas.
            guide = null
        }
    }

    /** O canal da posição [i] da roda; null onde não há nenhum. */
    fun channel(i: Int): Channel? = channels.getOrNull(ListWheel.item(i, channels.size))
    private val chosen: Channel? get() = channel(at)

    /** O que chegou nesta composição. */
    fun sync(
        mode: Panel, level: Level, group: String, channels: List<Channel>, playing: Channel, words: WordCache, rows: List<WordRow>, shortcuts: Shortcuts, guide: Channel?,
    ) {
        val opens = this.mode == Panel.None && mode != Panel.None
        val closes = this.mode != Panel.None && mode == Panel.None
        val turned = this.level != level
        val wasInWords = this.level != Level.CHANNELS
        val otherChannels = this.channels !== channels
        val otherWords = this.words !== words
        val otherRows = this.rows !== rows
        // Já composta mas ainda por abrir: fica no canal que está a dar.
        val waits = mode == Panel.None && !shown
        if (opens || waits || otherChannels) {
            // O canal onde se estava (se for desta lista), senão o que está a dar, senão o primeiro.
            val keep = if (opens || waits) null else chosen?.uid
            val index = channels.indexOfFirst { it.uid == keep }.takeIf { keep != null && it >= 0 } ?: channels.indexOfFirst { it.uid == playing.uid }
            this.channels = channels
            at = index.coerceAtLeast(0)
        }
        this.mode = mode
        this.level = level
        this.words = words
        this.rows = rows
        this.shortcuts = shortcuts.all
        own = shortcuts.own
        home = shortcuts.home
        pick = pick.coerceIn(0, (shortcuts.all.size - 1).coerceAtLeast(0))
        if (closes) {
            if (!choosing) motion.close(clock.start())
            return
        }
        // Ainda nos canais: as palavras à volta do grupo deles já se vão preparando.
        if (level == Level.CHANNELS) row = rows.indexOfFirst { it.id == group }.coerceAtLeast(0)
        if (mode == Panel.None) return
        val inWords = level != Level.CHANNELS
        if (opens) {
            shown = true
            choosing = false
            clock.forget()
            motion.open(at, clock.start())
        }
        if (turned || opens && inWords) {
            when {
                inShortcuts && !opens -> if (inWords) motion.shortcuts(false, clock.start()) else motion.words(false, at, clock.start())
                inWords && wasInWords && !opens -> motion.renew(clock.start())
                else -> motion.words(inWords, at, clock.start())
            }
            if (inWords) row = rows.indexOfFirst { if (level == Level.GROUPS) it.id == group else it.check }.coerceAtLeast(0)
        } else if (otherChannels && !opens) {
            motion.jump(at)
            clock.start()
        }
        if (turned || opens) inShortcuts = false
        if (inWords && (turned || opens || otherRows)) {
            row = row.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
            motion.group(row, clock.start(), jump = true)
        }
        if ((guide != null) != guideOpen) {
            guideOpen = guide != null
            guideStood = false
            if (!guideOpen) motion.guide(false, clock.start()) else if (this.guide != null) growGuide()
        }
        if (guide != null) this.guide = guide
        // Um mosaico ou um sinal que mudou sem nada se mexer.
        if (otherWords) clock.start()
    }

    /** O guia do canal já está composto: pode começar a abrir. */
    fun growGuide() {
        if (guideOpen) motion.guide(true, clock.start())
    }

    /** O guia do canal acabou de fechar: já não é preciso compô-lo. */
    private fun guideGone() {
        if (!guideOpen && guide != null) guide = null
    }

    private var kept = false

    /** Com as definições abertas a imagem fica ao lado para elas (ver [Beside.keep]). */
    fun keep(on: Boolean) {
        if (on == kept) return
        kept = on
        motion.keep(on, clock.start())
    }

    fun dispose() {
        choosing = false
        clock.forget()
    }

    // ---- Manter OK num canal ----

    /** Quando se carregou no OK de um canal, e quando se largou (ou o menu dele se abriu): entre as duas corre uma linha à volta do mosaico ([HoldRing]). */
    private var pressedAt = NEVER
    private var freedAt = NEVER

    private fun press(e: KeyEvent) {
        if (motion.still) return
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            pressedAt = clock.start()
            freedAt = NEVER
        } else if (e.action == KeyEvent.ACTION_UP) {
            free()
        }
    }

    private fun free() {
        if (pressedAt != NEVER && freedAt == NEVER) freedAt = clock.start()
    }

    private fun askFavorite() {
        free()
        chosen?.let(favorite)
    }

    /** Quanto dessa linha já se fez, e quanto se vê dela: um toque não chega a mostrá-la. */
    fun held(now: Double): Float =
        if (pressedAt == NEVER) 0f else ((minOf(now, freedAt) - pressedAt - HoldRing.AFTER) / (HeldKey.HOLD_MS / 1_000.0 - HoldRing.AFTER)).toFloat().coerceIn(0f, 1f)
    fun heldAlpha(now: Double): Float = 1 - Moving.ramp(freedAt, freedAt + HoldRing.LEAVES, now)

    /** (Um OK de que não se soube que foi largado também acaba.) */
    fun holding(now: Double): Boolean = pressedAt != NEVER && now - pressedAt < 2 && now < freedAt + HoldRing.LEAVES + 0.05

    // ---- As teclas ----

    fun onKey(e: KeyEvent): Boolean {
        if (mode == Panel.None || guideOpen) return false
        val code = e.keyCode
        val dx = when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> -1
            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
            else -> 0
        } * if (rtl) -1 else 1
        val dy = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> -1
            KeyEvent.KEYCODE_DPAD_DOWN -> 1
            else -> 0
        }
        if (dx != 0 || dy != 0) {
            if (e.action == KeyEvent.ACTION_DOWN) when {
                level == Level.CHANNELS -> onChannels(dx, dy, e.repeatCount)
                inShortcuts -> onShortcuts(dx, dy, e.repeatCount)
                else -> onRows(dx, dy, e.repeatCount)
            }
            return true
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                level == Level.CHANNELS -> {
                    press(e)
                    ok.on(e, onHold = ::askFavorite) { choose() }
                }
                inShortcuts -> ok.on(e, onHold = null) { shortcuts.getOrNull(pick)?.run?.invoke() }
                else -> rows.getOrNull(row).let { item -> ok.on(e, onHold = item?.onHold) { item?.onPick?.invoke() } }
            }
            // Botão Menu = favorito (alternativa a manter OK).
            KeyEvent.KEYCODE_MENU -> menu.on(e, onHold = null) { if (level == Level.CHANNELS) askFavorite() }
            else -> false
        }
    }

    private fun onChannels(dx: Int, dy: Int, repeat: Int) {
        when {
            dx < 0 -> if (repeat == 0) actions?.openGroups?.invoke()
            // → abre o guia do canal (sem canal nenhum, fecha a lista).
            dx > 0 -> if (repeat == 0) chosen?.let { actions?.openGuide?.invoke(it) } ?: actions?.close?.invoke()
            channels.size > 1 -> {
                at = ListWheel.step(at, dy, channels.size)
                motion.step(at, clock.start(), run = repeat > 0)
            }
        }
    }

    private fun onRows(dx: Int, dy: Int, repeat: Int) {
        when {
            // Nas listas de canais ← volta atrás, e nos grupos vai para os atalhos, já em cima das Definições.
            dx < 0 -> if (repeat == 0) when (level) {
                Level.OPTIONS -> stepBack()
                Level.PLAYLISTS -> actions?.playlistMenu?.invoke(false)
                else -> if (shortcuts.isNotEmpty()) {
                    inShortcuts = true
                    pick = home
                    motion.pick(pick, clock.start(), jump = true)
                    motion.shortcuts(true, clock.start())
                }
            }
            dx > 0 -> if (level == Level.GROUPS && repeat == 0) rows.getOrNull(row)?.onPick?.invoke()
            row + dy in rows.indices -> {
                row += dy
                motion.group(row, clock.start(), jump = false)
            }
        }
    }

    private fun onShortcuts(dx: Int, dy: Int, repeat: Int) {
        when {
            dx > 0 -> if (repeat == 0) {
                inShortcuts = false
                motion.shortcuts(false, clock.start())
            }
            dy != 0 && pick + dy in shortcuts.indices -> {
                pick += dy
                motion.pick(pick, clock.start(), jump = false)
            }
        }
    }

    private fun choose() {
        val ch = chosen ?: return
        // Mudar de canal compõe o leitor quase todo nos dois frames seguintes: a lista só começa a sair a seguir (já com o que devia ter andado).
        choosing = true
        clock.startAfter(2) { now ->
            choosing = false
            motion.choose(now - 2.0 / 60)
            ListSwitches.note { "leaves ${System.nanoTime()}" }
        }
        actions?.play?.invoke(ch)
    }

    private companion object {
        const val NEVER = 1e12
    }
}
