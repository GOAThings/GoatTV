package cc.slokker.itv.playback

import kotlin.math.roundToInt

/** Os botões do HUD do leitor: os da barra e, a seguir, os que ficam no "Mais". */
enum class HudButton {
    /** Pausar ou continuar. */
    PAUSE,
    START_OVER,
    GO_LIVE,

    /** A lista dos canais com os grupos (num computador ou telemóvel, a fila por baixo da barra). */
    CHANNELS,
    GUIDE,

    /** Gravar, ou parar a gravação deste canal. */
    RECORD,
    AUDIO,
    SUBTITLES,
    MORE,

    FAVORITE,
    SEARCH,
    RECORDINGS,
    SECOND_CHANNEL,
    SWAP,

    /** Dividido ou imagem na imagem. */
    LAYOUT,
    ADD_CHANNEL,
    CHANGE_CHANNEL,
    CLOSE_CHANNEL,
    PICTURE_FIT,

    /** O canal de reserva; no Modo TV Pro, as fontes. */
    BACKUP,
    GUIDE_CHANNEL,
    SLEEP,
    SAVE_PICTURE,
    SETTINGS,
}

/** O que se pode fazer agora no canal a dar (o que não se pode não aparece). */
data class HudState(
    /** Há o que pausar: a pausa do direto, ou o catch-up. */
    val canPause: Boolean,
    /** Fora do direto: no catch-up, em pausa ou atrás do direto. */
    val offLive: Boolean,
    /** O programa a dar pode ver-se do início. */
    val canStartOver: Boolean,
    /** Dá para gravar, ou este canal já está a gravar (o botão pára). */
    val canRecord: Boolean,
    /** Os canais no ecrã além do principal, e se cabe mais um. */
    val extras: Int = 0,
    val canAddChannel: Boolean = true,
    val backup: Boolean = false,
    val canSavePicture: Boolean = false,
    /** As Definições também vão no "Mais" (a Apple TV, cujo comando não tem outra maneira de lá ir). */
    val settings: Boolean = false,
    /** O canal está a abrir ou a voltar a ligar: a pausa e a gravação, que são um instante depois dele, já guardam o lugar ([HudRules.ready]). */
    val opening: Boolean = false,
)

/** Como a barra cabe: com os espaços mais curtos ([tight]) e quais dos botões mostram o nome. */
class HudFit(val tight: Boolean, val named: List<Boolean>)

/** De quem é uma tecla do comando quando pode haver um menu aberto. */
enum class KeyOwner { OTHERS, NOBODY, MENU }

/**
 * Um menu da TV só responde às teclas que se carregaram já com ele aberto: o OK que se manteve numa linha para o abrir continua carregado, e as
 * repetições e o largar dele não escolhem nada lá dentro.
 */
class MenuKeys {
    private var pressed: Long? = null

    fun owner(open: Boolean, key: Long, down: Boolean, repeats: Int): KeyOwner {
        if (!open) {
            pressed = null
            return KeyOwner.OTHERS
        }
        if (down && repeats == 0) pressed = key
        return if (pressed == key) KeyOwner.MENU else if (down) KeyOwner.NOBODY else KeyOwner.OTHERS
    }
}

/**
 * O HUD do leitor, igual em todas as apps: que botões tem a barra e por que ordem, quais perdem o nome quando não cabem todos,
 * e o que fica no "Mais". Quem desenha só mede os nomes e faz o que cada botão diz.
 */
object HudRules {
    /** Os botões da barra (nunca mais de oito). */
    fun bar(s: HudState): List<HudButton> = buildList {
        if (s.canPause || s.opening) add(HudButton.PAUSE)
        if (s.offLive) add(HudButton.GO_LIVE) else if (s.canStartOver) add(HudButton.START_OVER)
        add(HudButton.CHANNELS)
        add(HudButton.GUIDE)
        if (s.canRecord || s.opening) add(HudButton.RECORD)
        add(HudButton.AUDIO)
        add(HudButton.SUBTITLES)
        add(HudButton.MORE)
    }

    /** Já se pode carregar no botão. Enquanto o canal abre, a pausa e a gravação ficam apagadas no sítio delas, e os outros não saltam. */
    fun ready(button: HudButton, s: HudState): Boolean = when (button) {
        HudButton.PAUSE -> s.canPause
        HudButton.RECORD -> s.canRecord
        else -> true
    }

    /** O resto, no "Mais". */
    fun more(s: HudState): List<HudButton> = buildList {
        add(HudButton.FAVORITE)
        add(HudButton.SEARCH)
        add(HudButton.RECORDINGS)
        if (s.extras == 0) {
            add(HudButton.SECOND_CHANNEL)
        } else {
            add(HudButton.SWAP)
            add(HudButton.LAYOUT)
            if (s.canAddChannel) add(HudButton.ADD_CHANNEL)
            add(HudButton.CHANGE_CHANNEL)
            add(HudButton.CLOSE_CHANNEL)
        }
        add(HudButton.PICTURE_FIT)
        if (s.backup) add(HudButton.BACKUP)
        add(HudButton.GUIDE_CHANNEL)
        add(HudButton.SLEEP)
        if (s.canSavePicture) add(HudButton.SAVE_PICTURE)
        if (s.settings) add(HudButton.SETTINGS)
    }

    /**
     * O botão escolhido ao abrir na TV: a pausa (OK, OK pausa). Sem ela os canais, e não o primeiro: podia ser o "Ver do início",
     * e quem carrega duas vezes para pausar voltava ao princípio do programa.
     */
    fun first(bar: List<HudButton>): HudButton = if (HudButton.PAUSE in bar) HudButton.PAUSE else HudButton.CHANNELS

    /**
     * O botão com o foco, ao abrir e sempre que se fecha o que saiu da barra (um menu, uma página dele, as escolhas ao lado da imagem), seja com OK
     * ou com Voltar: o último em que se esteve ([last]). Sem se ter mexido ainda ([moved]), ou se ele já não está na barra, o primeiro.
     */
    fun focused(bar: List<HudButton>, last: HudButton?, moved: Boolean): HudButton = last?.takeIf { moved && it in bar } ?: first(bar)

    /**
     * Como [bar] cabe em [width]. [names]: quanto o nome de cada botão lhe acrescenta à largura; [icon]: a do ícone; [roomy] e
     * [tight]: o espaço à volta de cada botão, o normal e o mais curto.
     *
     * Não cabendo tudo: primeiro os espaços curtos, depois o áudio, as legendas e o "Mais" ficam sem nome, e a seguir os outros a
     * começar pela direita (a pausa é a última). Na TV um botão sem nome mostra-o enquanto está escolhido ([grows]): conta-se
     * sempre com o maior. Com o rato ou o dedo não cresce nenhum.
     */
    fun fit(bar: List<HudButton>, names: List<Float>, icon: Float, width: Float, roomy: Float, tight: Float, grows: Boolean = true): HudFit {
        fun fits(named: List<Boolean>, space: Float): Boolean {
            val shown = bar.indices.sumOf { if (named[it]) names[it].toDouble() else 0.0 }
            val picked = if (grows) bar.indices.filter { !named[it] }.maxOfOrNull { names[it] } ?: 0f else 0f
            return bar.size * (icon + space) + shown + picked <= width
        }
        var named = List(bar.size) { true }
        if (fits(named, roomy)) return HudFit(false, named)
        if (fits(named, tight)) return HudFit(true, named)
        named = bar.map { it !in FIRST_WITHOUT_NAME }
        for (i in bar.indices.filter { named[it] }.sortedWith(compareBy({ bar[it] == HudButton.PAUSE }, { -it }))) {
            if (fits(named, tight)) break
            named = named.mapIndexed { at, name -> name && at != i }
        }
        return HudFit(true, named)
    }

    private val FIRST_WITHOUT_NAME = setOf(HudButton.AUDIO, HudButton.SUBTITLES, HudButton.MORE)

    /**
     * A fila "Vistos há pouco", por baixo da barra (na TV, ↓ nos botões): [recents], do mais recente para o mais antigo, sem o que
     * está a dar ([playing]). O canal de onde se veio agora ([before]) é sempre o primeiro, mesmo que não se tenha ficado nele o
     * bastante para contar como visto: OK, OK vai e volta.
     */
    fun watchedLately(recents: List<String>, playing: String?, before: String?): List<String> =
        (listOfNotNull(before) + recents).distinct().filter { it != playing }

    /**
     * Que cartão se escolhe ao abrir uma fila de canais. Nos vistos há pouco o primeiro, que é o canal de antes: o que está a dar
     * não está lá ([current] é −1). Nos canais de um grupo, o seguinte ao que está a dar; no último, ele mesmo.
     */
    fun firstCard(current: Int, count: Int): Int = (current + 1).coerceAtMost(count - 1).coerceAtLeast(0)

    /**
     * A linha discreta do stream: "1080p · 50 fps · 5.1", e o HDR quando há. Sem o codec nem o formato, que só interessam na
     * "Informação do stream". [sound]: os canais do som, já na língua da app.
     */
    fun streamLine(height: Int, fps: Float, sound: String?, hdr: String?): String =
        listOf(resolution(height), rate(fps), sound, hdr).filter { !it.isNullOrEmpty() }.joinToString(" · ")

    private fun resolution(height: Int): String? = when {
        height <= 0 -> null
        height >= 2000 -> "4K"
        height >= 1400 -> "1440p"
        height >= 1000 -> "1080p"
        height >= 700 -> "720p"
        else -> "${height}p"
    }

    /** "50 fps", "29.97 fps". */
    private fun rate(fps: Float): String? {
        if (fps <= 0f) return null
        val cents = (fps * 100).roundToInt()
        val part = cents % 100
        return if (part == 0 || fps > 100f) "${fps.roundToInt()} fps" else "${cents / 100}.${part.toString().padStart(2, '0')} fps"
    }
}
