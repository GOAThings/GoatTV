package cc.slokker.itv.ui.lists

import androidx.compose.ui.text.TextStyle
import android.view.KeyEvent
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import cc.slokker.itv.data.Channel
import cc.slokker.itv.ui.island.IslandHost
import cc.slokker.itv.ui.player.Panel
import cc.slokker.itv.ui.theme.Accent

/** Com que se desenha uma das listas novas; [unit]: um ponto do desenho em píxeis. */
internal class ListLook(
    val unit: Float, val type: ListType, val pieces: ListPieces, val tiles: LogoTiles, val rows: RowCache, val icons: WordIcons, val check: ImageBitmap, val open: ImageBitmap,
    val accent: Accent,
    /** Por cima das listas de canais ou das opções de uma, e ao fundo delas. */
    val title: TextLayoutResult?, val hint: TextLayoutResult?, val add: ImageBitmap,
)

/** Um mosaico: a largura, a altura e os cantos (medidas do desenho), e o maior tamanho que chega a ter. */
internal class TileShape(val width: Float, val height: Float, val corner: Float, val largest: Float)

/** O que a cápsula, a coluna ou a ilha mostram. */
internal enum class Level { CHANNELS, GROUPS, PLAYLISTS, OPTIONS }

/**
 * O que cada uma das listas novas tem de seu: como se mexe, as palavras que mede e como se desenha. O resto (os canais, as teclas, os grupos, o
 * guia) é igual em todas: ver [ListState] e [NewList].
 */
@Stable
internal abstract class ListFace {
    abstract val motion: ListMotion
    val clock = FrameClock()
    val state by lazy(LazyThreadSafetyMode.NONE) { ListState(this) }

    /** Traz-se da composição, antes de cada desenho. */
    var look: ListLook? = null

    abstract val tile: TileShape

    /** Quantos canais para cada lado do escolhido têm as palavras medidas antes de se verem. */
    abstract val ahead: Int

    /** Os botões (listas de canais, gravações, definições) são mais linhas a seguir aos grupos, em vez de redondos ao pé deles. */
    open val buttonsInRows: Boolean get() = false

    abstract fun words(type: ListType, info: ChannelInfo): ListText
    abstract fun row(type: ListType, row: WordRow): ListText

    /** A letra do programa: também a da pergunta que fica no lugar dele ([AskWords]). */
    open fun said(type: ListType): TextStyle = type.style(18f, 500, 23f, -0.15f)

    /** Sem uma forma do canal onde caibam as listas de favoritos ([ListMotion.ask]), o menu sai da linha dele: o sítio dela, e ela tal como lá está. */
    open fun BoxScope.rowPlace(): Modifier? = null

    @Composable
    open fun RowFace(channel: Channel, words: ListText) {
    }

    /** Quanto se vê do guia de um canal. */
    abstract fun guideAlpha(now: Double): Float

    /** As medidas que dependem do ecrã (em medidas do desenho), das letras e do guia. */
    open fun fit(wide: Float, high: Float, type: ListType, guide: Float) {
        motion.screen = high
    }

    /** Pinta as peças que esta lista usa; fora da thread do ecrã. */
    abstract fun prepare(pieces: ListPieces)

    /** As palavras do canal escolhido são estas. */
    open fun says(words: ListText?) {}

    /** No OK, a forma da lista vai para a ilha dos avisos. */
    open val flies: Boolean get() = false

    /** Está no sítio dela: enquanto está aberta, os avisos esperam. */
    open val overIsland: Boolean get() = false

    /** À hora certa, essa forma; null antes disso. [tile]: o mosaico do canal; [wide]: a largura do ecrã, em píxeis. */
    open fun flight(now: Double, look: ListLook, tile: ImageBitmap?, channel: Channel, wide: Float, rtl: Boolean): IslandHost.Arrival? = null

    /**
     * Uma vez, com a lista ainda por abrir: um pouco de tudo o que ela pinta, num canto e quase transparente. A primeira vez que a GPU desenha uma coisa
     * tem de preparar o programa para isso, e na primeira abertura custava frames.
     */
    protected fun DrawScope.warm(look: ListLook) {
        if (warmed || !look.pieces.ready) return
        warmed = true
        look.pieces.run { sample(look.icons.star) }
    }

    private var warmed = false

    /** Tudo o que a lista desenha. */
    @Composable
    abstract fun BoxScope.Layers()

    /** O sítio do guia de um canal, com [width] de largura. */
    abstract fun BoxScope.guidePlace(width: Dp, unit: Float, rtl: Boolean): Modifier
}

/** Uma lista nova: onde se está nela e as teclas. Tudo na thread do ecrã; o que se mexe por causa disso é com o [ListFace.motion]. */
@Stable
internal class ListState(private val face: ListFace) {
    private val motion: ListMotion get() = face.motion
    private val clock: FrameClock get() = face.clock

    /** A posição da roda ([ListWheel]). */
    var at by mutableIntStateOf(0)
        private set

    /** O canal de quem se vê o guia, também enquanto ele fecha. */
    var guide by mutableStateOf<Channel?>(null)
        private set

    // O que a composição traz.
    var island: IslandHost? = null
    var actions: ListActions? = null
    var favorite: (Channel) -> Unit = {}
    var stepBack: () -> Unit = {}

    /** O canal pode voar para a ilha dos avisos. */
    var leave: (Channel) -> Boolean = { false }
    var rtl = false

    /** As listas de favoritos, prontas a mostrar; null: não as há, ou esta lista não tem uma forma do canal onde as pôr. */
    var asks: AskWords? = null
        private set

    /** O canal de que se está a dizer em que listas está, e a linha escolhida ([ListAsk]). */
    var asking by mutableStateOf<Channel?>(null)
        private set
    private var askAt = 0
    private var ticks = BooleanArray(0)

    /** Está na lista da linha [i]. */
    fun ticked(i: Int): Boolean = ticks.getOrElse(i) { false }

    /** A largura do ecrã, em píxeis. */
    var screenWidth = 0f

    private var mode = Panel.None
    var level = Level.CHANNELS
        private set
    var channels: List<Channel> = emptyList()
        private set
    var playing = -1
        private set
    var words: WordCache? = null
        private set
    var rows: List<WordRow> = emptyList()
        private set
    var foot: List<List<FootButton>> = emptyList()
        private set

    /** As palavras do canal escolhido, e as do que se deixou no último passo. */
    var said: ListText? = null
        private set
    var before: ListText? = null
        private set

    /** A linha escolhida nos grupos, e o botão redondo (a fila é [NO_FOOT] se não é nenhum). */
    var row by mutableIntStateOf(0)
        private set
    var footRow = NO_FOOT
        private set
    var footAt = 0
        private set

    /** Escolheu-se este canal, e a forma da lista vai voar com ele. */
    private var leaving: Channel? = null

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
        if (guideOpen && !guideStood && face.guideAlpha(clock.now) > 0.95f) {
            guideStood = true
            ListSwitches.note { "guide stands" }
        }
        if (mode == Panel.None && leaving == null && !choosing) shown = false
    }

    /** O canal da posição [i] da roda; null onde não há nenhum. */
    fun channel(i: Int): Channel? = channels.getOrNull(ListWheel.item(i, channels.size))
    private val chosen: Channel? get() = channel(at)

    /** O que chegou nesta composição. */
    fun sync(
        mode: Panel, level: Level, group: String, latest: List<Channel>, playing: Channel, words: WordCache, rows: List<WordRow>, foot: List<List<FootButton>>,
        guide: Channel?, asks: AskWords?,
    ) {
        val opens = this.mode == Panel.None && mode != Panel.None
        val closes = this.mode != Panel.None && mode == Panel.None
        this.asks = asks
        if (asking != null && (mode != Panel.Channels || level != Level.CHANNELS || asks == null)) answer()
        if (asking != null) tick()
        // (Tirado dos Favoritos, o canal só sai da lista deles depois de se fechar a forma dele.)
        val channels = if (asking != null) this.channels else latest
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
        this.playing = playing.uid
        this.words = words
        this.rows = rows
        this.foot = foot
        // (O que vai voar diz até ao fim o que dizia: o canal dele já é o que está a dar.)
        if (opens || !waits && leaving == null && (otherChannels || otherWords)) said = chosen?.let(words::get)
        motion.count = channels.size
        val wide = said?.width ?: 0f
        face.says(said)
        if (face.overIsland && (opens || closes)) island?.lend(opens)
        if (closes) {
            if (leaving == null && !choosing) motion.close(clock.start())
            return
        }
        // (Abertas à pressa, com as da vez anterior ainda a recolher-se.)
        if (opens) motion.ask?.gone()
        // Ainda nos canais: as palavras à volta do grupo deles já se vão preparando.
        if (level == Level.CHANNELS) row = rows.indexOfFirst { it.id == group }.coerceAtLeast(0)
        if (mode == Panel.None) return
        val inWords = level != Level.CHANNELS
        if (inWords) motion.footRows = if (level == Level.GROUPS) foot.size else 0
        if (opens) {
            shown = true
            if (leaving != null) island?.release()
            leaving = null
            choosing = false
            clock.forget()
            before = null
            motion.open(at, wide, clock.start())
        }
        if (turned || opens && inWords) {
            footRow = NO_FOOT
            if (inWords && wasInWords && !opens) motion.renew(clock.start()) else motion.groups(inWords, at, wide, clock.start())
            if (inWords) row = rows.indexOfFirst { if (level == Level.GROUPS) it.id == group else it.check }.coerceAtLeast(0)
        } else if (otherChannels && !opens) {
            before = null
            motion.jump(at, clock.start())
            motion.fit(wide, clock.start())
        } else if (otherWords) {
            motion.fit(wide, clock.start())
        }
        if (inWords && (turned || opens || otherRows)) {
            row = row.coerceIn(0, (rows.size - 1).coerceAtLeast(0))
            motion.group(row, rows.size, clock.start(), jump = true)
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

    fun dispose() {
        if (leaving != null) island?.release()
        asking = null
        leaving = null
        choosing = false
        clock.forget()
        if (face.overIsland) island?.lend(false)
    }

    // ---- As listas de favoritos do canal ----

    /** Manter OK num canal, ou Menu. */
    private fun askLists() {
        val ch = chosen ?: return
        free()
        val ask = motion.ask
        val rows = asks?.rows
        if (ask == null || rows == null) return favorite(ch)
        asking = ch
        askAt = 0
        tick()
        ask.open(rows.size, clock.start())
    }

    /** Fecha-as; false: não estavam abertas. */
    fun answer(): Boolean {
        if (asking == null) return false
        asking = null
        motion.ask?.close(clock.start())
        return true
    }

    private fun tick() {
        val ch = asking ?: return
        val rows = asks?.rows ?: return
        ticks = BooleanArray(rows.size) { rows[it].on(ch) }
        askAt = askAt.coerceIn(rows.indices)
        motion.ask?.grow(rows.size, clock.start())
    }

    /** Quando se carregou no OK de um canal, e quando se largou (ou as listas se abriram): entre as duas corre uma linha à volta do mosaico ([HoldRing]). */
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

    /** Quanto dessa linha já se fez, e quanto se vê dela: um toque não chega a mostrá-la. */
    fun held(now: Double): Float = if (pressedAt == NEVER) 0f else ((minOf(now, freedAt) - pressedAt - HoldRing.AFTER) / (HeldKey.HOLD_MS / 1_000.0 - HoldRing.AFTER)).toFloat().coerceIn(0f, 1f)
    fun heldAlpha(now: Double): Float = 1 - Moving.ramp(freedAt, freedAt + HoldRing.LEAVES, now)

    /** (Um OK de que não se soube que foi largado também acaba.) */
    fun holding(now: Double): Boolean = pressedAt != NEVER && now - pressedAt < 2 && now < freedAt + HoldRing.LEAVES + 0.05

    private fun inLists(e: KeyEvent, dy: Int): Boolean {
        val ch = asking ?: return false
        val rows = asks?.rows ?: return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> if (e.action == KeyEvent.ACTION_DOWN && askAt + dy in rows.indices) {
                askAt += dy
                motion.ask?.to(askAt, clock.start())
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> ok.on(e, onHold = null) {
                motion.ask?.press(askAt, clock.start())
                rows.getOrNull(askAt)?.act?.invoke(ch)
            }
            KeyEvent.KEYCODE_MENU -> menu.on(e, onHold = null) { answer() }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> Unit
            else -> return false
        }
        return true
    }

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
        if (asking != null) return inLists(e, dy)
        if (dx != 0 || dy != 0) {
            if (e.action == KeyEvent.ACTION_DOWN) if (level == Level.CHANNELS) inChannels(dx, dy, e.repeatCount) else inRows(dx, dy, e.repeatCount)
            return true
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> when {
                level == Level.CHANNELS -> {
                    press(e)
                    ok.on(e, onHold = { askLists() }) { choose() }
                }
                footRow != NO_FOOT -> ok.on(e, onHold = null) { foot.getOrNull(footRow)?.getOrNull(footAt)?.run?.invoke() }
                else -> rows.getOrNull(row).let { item -> ok.on(e, onHold = item?.onHold) { item?.onPick?.invoke() } }
            }
            // Botão Menu = favorito (alternativa a manter OK).
            KeyEvent.KEYCODE_MENU -> menu.on(e, onHold = null) { if (level == Level.CHANNELS) askLists() }
            else -> false
        }
    }

    private fun inChannels(dx: Int, dy: Int, repeat: Int) {
        when {
            dx < 0 -> if (repeat == 0) actions?.openGroups?.invoke()
            // → abre o guia do canal (sem canal nenhum, fecha a lista).
            dx > 0 -> if (repeat == 0) chosen?.let { actions?.openGuide?.invoke(it) } ?: actions?.close?.invoke()
            channels.size > 1 -> {
                before = said
                at = ListWheel.step(at, dy, channels.size)
                said = chosen?.let { words?.get(it) }
                motion.step(at, said?.width ?: 0f, clock.start(), run = repeat > 0)
            }
        }
    }

    private fun inRows(dx: Int, dy: Int, repeat: Int) {
        if (footRow != NO_FOOT) return inFoot(dx, dy)
        when {
            // Como na clássica: nas listas de canais ← volta atrás, e nos grupos vai para os botões.
            dx < 0 -> if (repeat == 0) when (level) {
                Level.OPTIONS -> stepBack()
                Level.PLAYLISTS -> actions?.playlistMenu?.invoke(false)
                else -> toButtons()
            }
            dx > 0 -> if (level == Level.GROUPS && repeat == 0) rows.getOrNull(row)?.onPick?.invoke()
            row + dy in rows.indices -> goTo(row + dy)
            // Por baixo do último grupo estão os botões (com a tecla carregada, pára-se nele).
            dy > 0 && level == Level.GROUPS && repeat == 0 -> toFoot()
        }
    }

    private fun goTo(index: Int) {
        row = index
        motion.group(row, rows.size, clock.start(), jump = false)
    }

    private fun toButtons() {
        if (foot.isNotEmpty()) return toFoot()
        // São linhas a seguir aos grupos: vai para a primeira delas (e, já nelas, volta ao primeiro grupo).
        val first = rows.indexOfFirst { it.button }
        if (first >= 0) goTo(if (row < first) first else 0)
    }

    private fun toFoot() {
        if (foot.isEmpty()) return
        footRow = 0
        footAt = 0
        clock.start()
    }

    private fun inFoot(dx: Int, dy: Int) {
        val line = foot.getOrNull(footRow) ?: return
        when {
            dx != 0 -> footAt = (footAt + dx).coerceIn(line.indices)
            dy < 0 && footRow == 0 -> footRow = NO_FOOT
            footRow + dy in foot.indices -> {
                footRow += dy
                footAt = footAt.coerceAtMost(foot[footRow].lastIndex)
            }
        }
        clock.start()
    }

    private fun choose() {
        val ch = chosen ?: return
        val flying = face.flies && leave(ch)
        if (flying) leaving = ch
        // Mudar de canal compõe o leitor quase todo nos dois frames seguintes: a lista só começa a sair a seguir (já com o que devia ter andado).
        if (flying || !face.flies) {
            choosing = true
            clock.startAfter(2) { now ->
                choosing = false
                motion.choose(now - 2.0 / 60)
                ListSwitches.note { "leaves ${System.nanoTime()}" }
            }
        }
        // (A ilha volta a ser dos avisos: o que ela vai dizer é este canal.)
        if (flying && face.overIsland) island?.lend(false)
        actions?.play?.invoke(ch)
    }

    /** À hora certa, a forma deixa de ser desta lista: passa a ser a ilha dos avisos, a voar para o sítio dela. */
    fun takeOff(now: Double) {
        val ch = leaving ?: return
        val look = face.look ?: return
        if (screenWidth == 0f) return
        val from = face.flight(now, look, look.tiles[ch], ch, screenWidth, rtl) ?: return
        // A ilha pode ainda não saber que canal é (a composição vem a caminho): a forma espera por ela no sítio.
        if (waitsUntil < now - 5) waitsUntil = now + WAIT
        if (island?.big == null && now < waitsUntil) return
        waitsUntil = 0.0
        leaving = null
        if (island?.receive(from) == true) motion.gone() else motion.close(now)
    }

    private var waitsUntil = 0.0

    companion object {
        const val NO_FOOT = -1
        private const val NEVER = 1e12

        /** Quanto a forma espera, no máximo, que a ilha tenha o que dizer. */
        private const val WAIT = 0.5
    }
}
