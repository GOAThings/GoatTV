package cc.slokker.itv.ui.island

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.IntSize
import cc.slokker.itv.data.Channel
import cc.slokker.itv.playback.Island
import cc.slokker.itv.playback.IslandKind
import cc.slokker.itv.ui.AppNotice
import cc.slokker.itv.ui.NoticeMark
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.lists.IslandFlight
import cc.slokker.itv.ui.lists.MotionTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** As cores da ilha: as mesmas em todos os temas, sem a cor de destaque. */
internal object IslandColors {
    val Amber = Color(0xFFFFB340)
    val Blue = Color(0xFF7FB6FF)
    val Gold = Color(0xFFFFC83D)
    val Red = Color(0xFFFF5A50)
    val Green = Color(0xFF34D17A)
    val Violet = Color(0xFFB9A6FF)
    val Grey = Color(0xFFA9ABB4)
}

/** O que está à direita: um anel ou um sinal. */
@Immutable
internal sealed interface IslandEnd {
    /** A ligar: um pedaço de anel às voltas; [closed], já abriu e o anel fecha-se. */
    data class Turning(val color: Color, val closed: Boolean = false) : IslandEnd

    /** À espera até [at] (elapsedRealtime), de [total] ms: o anel enche-se, com os segundos no meio. */
    data class Countdown(val at: Long, val total: Long, val color: Color) : IslandEnd

    data class Mark(val icon: ImageVector, val color: Color) : IslandEnd
}

/** Um botão de um cartão. */
@Immutable
internal class IslandButton(val label: String, val onClick: () -> Unit)

/** Com isto a ilha cresce e fica um cartão. */
@Immutable
internal class IslandCard(
    /** O que explica, por baixo do título. */
    val text: String? = null,
    /** Uma lista curta (as novidades de uma versão). */
    val points: List<String> = emptyList(),
    val buttons: List<IslandButton> = emptyList(),
    /** Voltar. */
    val onBack: () -> Unit = {},
    /** Só se responde a isto: as outras teclas esperam. */
    val modal: Boolean = false,
    /** Manter OK carregado: quanto do botão já se encheu (0 a 1; lê-se só ao desenhar). */
    val hold: (() -> Float)? = null,
)

/** O que uma coisa diz na ilha: à esquerda o canal, um símbolo ou os algarismos; ao meio uma ou duas linhas; à direita o anel ou o sinal. */
@Immutable
internal data class IslandPart(
    /** O mesmo aviso tem sempre a mesma chave: outra vez, muda no sítio. */
    val key: String,
    val title: String,
    val sub: String? = null,
    val channel: Channel? = null,
    val icon: ImageVector? = null,
    val iconColor: Color = IslandColors.Blue,
    val digits: String? = null,
    val end: IslandEnd? = null,
    val card: IslandCard? = null,
    /** A pequena de que isto fala: não se vê ao lado enquanto se diz. */
    val hides: String? = null,
    /** Antes do título, mais apagado: o número do canal. */
    val lead: String? = null,
)

/** Uma pequena: um ponto ou um símbolo, e um texto curto que pode mudar ([text] lê-se de segundo a segundo). [of]: do que é (outra gravação). */
@Immutable
internal class IslandSmall(val key: String, val icon: ImageVector?, val color: Color, private val of: Any?, val text: () -> String) {
    override fun equals(other: Any?) = other is IslandSmall && other.key == key && other.icon == icon && other.color == color && other.of == of
    override fun hashCode() = key.hashCode()

    companion object {
        const val RECORDING = "recording"
        const val SLEEP = "sleep"
        const val BEHIND = "behind"
    }
}

/** Um aviso curto da app, como a ilha o diz: em duas linhas quando tem título, com o canal à esquerda e o símbolo à direita. */
internal fun AppNotice.part(): IslandPart {
    val (icon, color) = when (mark) {
        NoticeMark.INFO -> ItvIcons.Info to IslandColors.Blue
        NoticeMark.DONE -> ItvIcons.Check to IslandColors.Green
        NoticeMark.WARNING -> ItvIcons.Warning to IslandColors.Amber
        NoticeMark.STAR -> ItvIcons.Star to IslandColors.Gold
        NoticeMark.UNSTAR -> ItvIcons.StarOutline to IslandColors.Gold
        NoticeMark.RECORD -> ItvIcons.RecordRing to IslandColors.Red
        NoticeMark.BELL -> ItvIcons.Bell to IslandColors.Blue
        NoticeMark.OFF -> ItvIcons.Close to IslandColors.Grey
        NoticeMark.SLEEP -> ItvIcons.Sleep to IslandColors.Violet
        NoticeMark.ASPECT -> ItvIcons.Aspect to IslandColors.Blue
        NoticeMark.SOUND -> ItvIcons.Levels to IslandColors.Blue
        NoticeMark.PICTURE -> ItvIcons.Tune to IslandColors.Blue
        NoticeMark.THEME -> ItvIcons.Palette to IslandColors.Blue
        NoticeMark.QUALITY -> ItvIcons.Quality to IslandColors.Blue
        NoticeMark.SOURCE -> ItvIcons.SwapPlaylist to IslandColors.Blue
    }
    val hides = when (mark) {
        NoticeMark.RECORD -> IslandSmall.RECORDING
        NoticeMark.SLEEP -> IslandSmall.SLEEP
        else -> null
    }
    val channel = channel
    return IslandPart(
        key, title ?: text, sub.takeIf { title != null }, channel, icon.takeIf { channel == null }, color,
        end = if (channel != null) IslandEnd.Mark(icon, color) else null, hides = hides,
    )
}

/**
 * O que a TV tem para dizer, e o que a ilha mostra agora. Quem decide é a regra partilhada ([Island]); aqui guarda-se o que cada coisa diz
 * e volta-se a perguntar à hora que ela disser. Tudo na thread do ecrã.
 */
@Stable
internal class IslandHost(private val scope: CoroutineScope, private val clock: () -> Long = SystemClock::elapsedRealtime) {
    /** Uma coisa em grande, a entrar, à vista ou a sair. */
    @Stable
    class Slot(val id: Int, part: IslandPart) {
        var part by mutableStateOf(part)
        var leaving by mutableStateOf(false)

        /** O tamanho do que diz, e o que dele já se vê (só se lê ao desenhar). */
        var size by mutableStateOf(IntSize.Zero)
        val alpha = Animatable(0f)
        val grown = Animatable(0f)
        val pop = Animatable(0f)

        /** Onde ficou o que diz, e o logótipo lá dentro. */
        var box: LayoutCoordinates? = null
        var logo: LayoutCoordinates? = null

        /** O meio do logótipo, a contar do canto do que diz; null se não há. */
        fun logoCentre(): Offset? {
            val all = box?.takeIf { it.isAttached } ?: return null
            return logo?.takeIf { it.isAttached }?.let { all.localBoundingBoxOf(it).center }
        }
    }

    private val rule = Island()
    private val parts = LinkedHashMap<String, IslandPart>()
    private var timer: Job? = null
    private var ids = 0

    /** A grande e, enquanto saem, as anteriores. */
    val slots = mutableStateListOf<Slot>()

    /** A grande que está à vista. */
    val big: IslandPart? get() = slots.lastOrNull()?.takeIf { !it.leaving }?.part

    /** O que está a decorrer sem pedir atenção: a gravar, o temporizador, atrás do direto. */
    var small by mutableStateOf<List<IslandSmall>>(emptyList())

    private var smallShown by mutableStateOf(false)

    /** As pequenas que se veem agora. */
    val pills: List<IslandSmall> get() = if (smallShown) small.filter { it.key != big?.hides } else emptyList()

    /** O botão escolhido no cartão. */
    var choice by mutableIntStateOf(0)

    /** Onde estão os botões do cartão: o meio e o cimo de cada um (para ↑ ↓, quando não cabem numa linha). */
    private val spotsX = mutableListOf<Int>()
    private val spotsY = mutableListOf<Int>()

    fun place(button: Int, x: Int, y: Int) {
        while (spotsX.size <= button) {
            spotsX += 0
            spotsY += 0
        }
        spotsX[button] = x
        spotsY[button] = y
    }

    /** O botão para onde uma seta leva; -1 se não há nenhum para esse lado. */
    fun next(dx: Int, dy: Int): Int = Island.button(spotsX, spotsY, choice, dx, dy)

    /** Os botões não couberam numa linha: ↑ ↓ também são do cartão. */
    val stacked: Boolean get() = spotsY.any { it != spotsY[0] }

    /** Não há mais nada aberto (listas, a barra, o PIN): um cartão com botões fica com as teclas. */
    var free by mutableStateOf(false)

    /** Mede os textos de uma coisa que vai chegar, fora da thread do ecrã, para a ilha não gastar esse tempo quando a compuser. */
    var warm: ((IslandPart) -> Unit)? = null

    /** As teclas são do cartão que está à vista. */
    val hasKeys: Boolean get() = big?.card?.let { it.modal || free && it.hold == null && it.buttons.isNotEmpty() } == true

    /**
     * O que uma lista de canais manda para aqui: a forma preta com o logótipo, no sítio onde ela a deixou. [tileX]: onde está o meio dele, a
     * contar do lado de onde a forma começa; [tileWidth]: a largura que tem.
     */
    class Arrival(val flight: IslandFlight, val radius: Float, val tile: ImageBitmap?, val channel: Channel, val tileX: Float, val tileWidth: Float)

    /** Uma lista está a dobrar-se para vir para aqui: a ilha não se abre sozinha entretanto. */
    var arriving by mutableStateOf(false)
        private set

    /** O que vem a voar, até pousar. */
    var arrival by mutableStateOf<Arrival?>(null)

    /** O logótipo que chegou por último: é o mesmo que a ilha mostra depois de ele pousar. */
    var landed: Arrival? = null
        private set

    /** Quem desenha a ilha diz para onde o voo vai. */
    var land: ((Arrival) -> Unit)? = null

    /** Uma lista vai mandar para aqui o canal que se escolheu; false se a ilha está ocupada (ou não se vê), e ela que se feche sozinha. */
    fun expect(): Boolean {
        if (big != null || arrival != null || land == null) return false
        arriving = true
        rule.arrive(clock() + (ARRIVE_MS * MotionTime.scale).toLong())
        // Se ela não chegar a mandá-lo, a ilha não fica à espera para sempre.
        waiting?.cancel()
        waiting = scope.launch {
            delay((EXPECT_MS * MotionTime.scale).toLong())
            arriving = false
        }
        return true
    }

    /** Mudou-se de canal: o que se disser dele vê-se logo, sem esperar para ver se ele demora. */
    fun atOnce() = rule.arrive(clock() + AT_ONCE_MS)

    /** Afinal a lista já não manda nada. */
    fun release() {
        waiting?.cancel()
        arriving = false
    }

    private var waiting: Job? = null

    /** A forma levanta voo. false: afinal não há nada para dizer (o canal pede o PIN). */
    fun receive(from: Arrival): Boolean {
        release()
        if (big == null) return false
        landed = from
        arrival = from
        land?.invoke(from)
        return true
    }

    /** Um aviso curto. */
    fun say(part: IslandPart) {
        keep(part)
        rule.say(part.key, part.title.length + (part.sub?.length ?: 0), clock())
        look()
    }

    /** Começa (ou muda, no sítio) uma coisa que dura até [finish]. */
    fun put(part: IslandPart, kind: IslandKind) {
        keep(part)
        rule.put(part.key, kind, clock())
        if (kind == IslandKind.RECONNECTING) dropped = part.key else if (dropped == part.key) dropped = null
        look()
    }

    /** O que dura diz agora outra coisa (os segundos que faltam). */
    fun update(part: IslandPart) {
        if (parts.containsKey(part.key)) keep(part)
        look()
    }

    /** Acabou; à vista, fica mais [stay] a dizer [last]. */
    fun finish(key: String, stay: Long = 0, last: IslandPart? = null) {
        if (key !in parts) return
        if (dropped == key) dropped = null
        last?.let(::keep)
        rule.finish(key, clock(), stay)
        look()
    }

    /** Mexeu-se em alguma coisa: as pequenas voltam a ver-se. */
    fun stir() {
        rule.stir(clock())
        look()
    }

    /** Durante a abertura da app não se mostra nada. */
    fun hush(on: Boolean) {
        quiet = on
        rest()
    }

    /** A lista de canais está aberta no sítio da ilha: os avisos esperam que ela feche. */
    fun lend(on: Boolean) {
        if (lent == on) return
        lent = on
        rest()
    }

    private var quiet = false
    private var lent = false
    private var dropped by mutableStateOf<String?>(null)

    /** O canal caiu e está a voltar (para quem tem a ilha emprestada o dizer). */
    val reconnecting: Boolean get() = dropped != null

    private fun rest() {
        rule.hush(quiet || lent, clock())
        look()
    }

    /** [slot] já saiu do ecrã. */
    fun gone(slot: Slot) {
        slots.remove(slot)
    }

    private fun keep(part: IslandPart) {
        if (parts.remove(part.key) != part) warm?.invoke(part)
        parts[part.key] = part
        // As frases são chaves delas próprias: não se guardam para sempre.
        if (parts.size > MAX_PARTS) parts.remove(parts.keys.first { it != big?.key })
    }

    private fun look() {
        val now = clock()
        val look = rule.look(now)
        val part = look.big?.let(parts::get)
        val current = slots.lastOrNull()?.takeIf { !it.leaving }
        when {
            part == null -> current?.leaving = true
            current?.part?.key == part.key -> current.part = part
            else -> {
                current?.leaving = true
                choice = 0
                spotsX.clear()
                spotsY.clear()
                slots += Slot(ids++, part)
            }
        }
        smallShown = look.small
        timer?.cancel()
        timer = look.next?.let { at ->
            scope.launch {
                delay((at - now).coerceAtLeast(1))
                look()
            }
        }
    }

    private companion object {
        const val MAX_PARTS = 40

        /** Do OK na lista até "a abrir" poder sair: o voo, e um instante para se ler. */
        const val ARRIVE_MS = 2_000L

        const val AT_ONCE_MS = 400L

        /** Uma lista demora menos do que isto a dobrar-se. */
        const val EXPECT_MS = 1_000L
    }
}

/** A ilha da TV (null no telemóvel e no tablet, que têm os avisos deles). */
internal val LocalIsland = staticCompositionLocalOf<IslandHost?> { null }
