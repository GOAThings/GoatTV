package cc.slokker.itv.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** O que uma coisa na ilha é, da mais importante para a menos: é por esta ordem que passam à frente umas das outras. */
enum class IslandKind {
    /** Precisa de resposta, ou tem hora marcada: mudar de canal a gravar, "ainda estás a ver?", a app quase a fechar. */
    QUESTION,

    /** O canal caiu e está a voltar. */
    RECONNECTING,

    /** Um programa com lembrete começa agora. */
    REMINDER,

    /** O número que se está a escrever. */
    NUMBER,

    /** O canal não abre: fica à vista até abrir, mas deixa passar o resto, como enquanto ele volta. */
    FAILED,

    /** Um cartão com botões que pode esperar (este canal está sempre a parar). */
    CARD,

    /** Um aviso curto: favoritos, gravações, um valor que mudou, uma frase. */
    NOTICE,

    /** Um cartão que só informa (há uma versão nova). */
    UPDATE,

    /** A abrir um canal, ou outra fonte dele. */
    TUNING,
}

/** O que a ilha mostra agora. */
data class IslandLook(
    /** A chave do que está em grande; null sem nada. */
    val big: String? = null,
    /** As pequenas veem-se: ao lado da grande, ou sozinhas. */
    val small: Boolean = false,
    /** Quando é que isto muda sozinho, para voltar a perguntar; null se não muda. */
    val next: Long? = null,
)

/**
 * A ilha: o sítio único dos avisos da app, em cima ao meio. Aqui decide-se o que ela mostra, com tudo o que está a acontecer: no máximo
 * uma coisa em grande, a mais importante, e as pequenas (a gravar, o temporizador) ao lado. O que cada coisa diz, o desenho e o movimento
 * são de cada app; aqui só entram a chave dela, o que é, e as horas (em ms, num relógio que nunca anda para trás).
 *
 * Os avisos curtos passam pela ordem em que chegam, cada um com o seu tempo; o mesmo aviso outra vez muda no sítio e o tempo dele
 * recomeça. O que dura (a sintonizar, um cartão, o número) fica até acabar.
 */
class Island {
    private class Thing(val key: String, var kind: IslandKind, var since: Long) {
        /** Quando ficou à frente; null se não está. */
        var frontAt: Long? = null

        /** Já esteve à frente. */
        var seen = false

        /** Um aviso curto: quanto fica depois de abrir. */
        var stay = 0L

        /** O que durava acabou: sai a esta hora. */
        var endsAt: Long? = null
    }

    private val lasting = ArrayList<Thing>()
    private val notices = ArrayList<Thing>()
    private var front: Thing? = null
    private var stirredAt: Long? = null
    private var hushed = false
    private var held = false
    private var arrivesUntil = Long.MIN_VALUE

    /** O que estava à frente já era de se estar a ligar: a ilha está aberta, e o que vem a seguir não espera (senão ela fechava-se e abria-se outra vez). */
    private var follows = false

    /** O que está à frente é uma pergunta. */
    val asks: Boolean get() = front?.kind == IslandKind.QUESTION

    /** As perguntas que ficaram por baixo do que está à frente, e voltam depois dele. */
    val beneath: List<String> get() = lasting.filter { it.kind == IslandKind.QUESTION && it !== front && it.endsAt == null }.map { it.key }

    /**
     * Um canal escolhido numa lista vem a voar para aqui: "a abrir" mostra-se logo, sem esperar para ver se demora, e fica até [until], mesmo
     * que ele abra num instante.
     */
    fun arrive(until: Long) {
        arrivesUntil = maxOf(arrivesUntil, until)
    }

    /** Começa (ou muda, no sítio) uma coisa que dura até [finish]: a ligar, uma pergunta, um cartão, o número. */
    fun put(key: String, kind: IslandKind, now: Long) {
        val known = lasting.firstOrNull { it.key == key }
        if (known == null) {
            lasting += Thing(key, kind, now)
            return
        }
        known.kind = kind
        known.endsAt = null
        // À vista muda no sítio; escondida é como se começasse agora (outro canal: a espera é a dele).
        if (known !== front) known.since = now
    }

    /** Acabou o que durava. À vista, fica mais [stay] (o visto de que o canal voltou); o que se está a ligar nunca pisca. */
    fun finish(key: String, now: Long, stay: Long = 0) {
        val thing = lasting.firstOrNull { it.key == key } ?: return
        val shownAt = thing.frontAt
        if (thing !== front || shownAt == null) {
            lasting -= thing
            return
        }
        val least = if (thing.kind.connecting) shownAt + STATE_MIN_MS else now
        thing.endsAt = maxOf(now + stay, least, if (thing.kind == IslandKind.TUNING) arrivesUntil else now)
    }

    /** Um aviso curto, com um texto de [chars] letras (quanto maior, mais tempo fica). O mesmo aviso outra vez tem a mesma [key]. */
    fun say(key: String, chars: Int, now: Long) {
        stirredAt = now
        val known = notices.firstOrNull { it.key == key }
        val notice = known ?: Thing(key, IslandKind.NOTICE, now).also { notices += it }
        notice.stay = stay(chars)
        notice.since = now
        if (notice === front) notice.frontAt = now
    }

    /** Mexeu-se em alguma coisa (outro canal, a barra, a lista): as pequenas voltam a ver-se. */
    fun stir(now: Long) {
        stirredAt = now
    }

    /** Enquanto a abertura corre não se mostra nada; os avisos que chegarem esperam por ela. */
    fun hush(on: Boolean, now: Long) {
        if (hushed && !on) notices.forEach { it.since = now }
        hushed = on
    }

    /** Está um menu aberto por cima, onde se carrega com o dedo ou o rato: os avisos esperam que ele feche, mas uma pergunta vê-se logo. */
    fun hold(on: Boolean, now: Long) {
        if (held && !on) notices.forEach { it.since = now }
        held = on
    }

    fun look(now: Long): IslandLook {
        val before = front
        follows = before?.kind?.connecting == true
        // O que acabou sai à hora dele, ou assim que outra coisa lhe passar à frente: já não volta.
        lasting.removeAll { thing -> thing.endsAt?.let { it <= now || thing !== front } == true }
        notices.removeAll { if (it === front) it.doneAt() <= now else now - it.since > STALE_MS && !hushed && !held }
        front?.let { if (it !in lasting && it !in notices) front = null }

        val chosen = if (hushed) null else if (held) lasting.lastOrNull { it.kind == IslandKind.QUESTION } else choose(now)
        if (chosen !== front) {
            // Um aviso curto que saiu da frente já foi visto; o que dura volta quando puder.
            front?.let { if (it.kind == IslandKind.NOTICE) notices -= it else if (it.endsAt != null) lasting -= it else it.frontAt = null }
            chosen?.frontAt = now
            chosen?.seen = true
            front = chosen
        }
        // O tempo das pequenas conta-se de quando a grande saiu.
        if (chosen != null || before != null) stirredAt = now
        val small = !hushed && !held && stirredAt?.let { now - it < SMALL_MS } == true
        return IslandLook(chosen?.key, small, next(now))
    }

    private fun choose(now: Long): Thing? {
        val current = front
        val shown = now - (current?.frontAt ?: now)
        // De duas perguntas, a que chegou por último: a outra volta depois dela.
        val state = lasting.lastOrNull { it.kind == IslandKind.QUESTION } ?: lasting.filter { it.ready(now) }.minByOrNull { it.kind.ordinal }
        val waiting = notices.firstOrNull { it !== current }
        if (current != null && current.kind == IslandKind.NOTICE) {
            return when {
                // O canal que acabou de cair, e outro aviso, deixam lê-lo um instante; o resto passa logo à frente.
                state != null && state.kind < IslandKind.NOTICE && !state.kind.lets -> state
                state != null && state.kind.lets && !state.seen && shown >= BRIEF_MS -> state
                waiting != null && shown >= BRIEF_MS -> waiting
                else -> current
            }
        }
        if (waiting == null || state == null) return state ?: waiting
        return when (state.kind) {
            // Um aviso que responde a uma tecla vê-se logo; enquanto o canal volta (pode demorar) ou não abre, daí a um instante.
            IslandKind.UPDATE, IslandKind.TUNING -> waiting
            IslandKind.RECONNECTING, IslandKind.FAILED -> if (state === current && shown >= BRIEF_MS) waiting else state
            else -> state
        }
    }

    /** A próxima hora em que a resposta pode mudar sem acontecer mais nada. */
    private fun next(now: Long): Long? {
        val times = ArrayList<Long>()
        lasting.forEach { thing ->
            thing.endsAt?.let(times::add)
            if (!thing.ready(now)) times += thing.since + DELAY_MS
        }
        val current = front
        val at = current?.frontAt
        if (current != null && at != null) {
            if (current.kind == IslandKind.NOTICE) times += current.doneAt()
            times += at + BRIEF_MS
        } else {
            stirredAt?.let { times += it + SMALL_MS }
        }
        return times.filter { it > now }.minOrNull()
    }

    /** O que se está a ligar só se mostra se demorar: passar canais depressa não pisca. */
    private fun Thing.ready(now: Long) =
        !kind.connecting || this === front || follows || now - since >= DELAY_MS || kind == IslandKind.TUNING && now < arrivesUntil

    private fun Thing.doneAt() = (frontAt ?: since) + OPEN_MS + stay

    private val IslandKind.connecting get() = this == IslandKind.TUNING || this == IslandKind.RECONNECTING

    /** Pode ficar muito tempo: um aviso curto passa-lhe à frente, e ela volta depois dele. */
    private val IslandKind.lets get() = this == IslandKind.RECONNECTING || this == IslandKind.FAILED

    companion object {
        /** A ligar só aparece ao fim disto, e depois fica pelo menos isto. */
        const val DELAY_MS = 350L
        const val STATE_MIN_MS = 600L

        /** Quanto a ilha leva a abrir: o tempo de um aviso conta-se depois. */
        const val OPEN_MS = 500L

        /** Com outra coisa à espera, um aviso (ou o canal a voltar) fica à vista pelo menos isto. */
        const val BRIEF_MS = 1_200L

        /** Um aviso que esperou mais do que isto já não diz nada a ninguém. */
        const val STALE_MS = 8_000L

        /** As pequenas saem ao fim disto sem se mexer em nada: nada fica por cima da imagem horas a fio. */
        const val SMALL_MS = 10_000L

        /** Quanto o nome do canal ainda espera pelo que se vai dizer da ligação dele (outra fonte): a ilha passa de um ao outro sem fechar. */
        const val HAND_MS = 200L

        /** Quanto fica o visto de que o canal voltou, e o anel cheio de que abriu. */
        const val BACK_MS = 1_400L
        const val OPENED_MS = 300L

        private const val SHORT_MS = 2_600L
        private const val LONG_MS = 5_000L
        private const val SHORT_CHARS = 30
        private const val CHAR_MS = 45L

        /** Quanto fica um aviso com [chars] letras, depois de abrir. */
        fun stay(chars: Int): Long = (SHORT_MS + (chars - SHORT_CHARS).coerceAtLeast(0) * CHAR_MS).coerceAtMost(LONG_MS)

        /** "Gravação guardada" de "Gravação guardada: Telejornal" ([name] é o Telejornal); null se a frase não é assim. */
        fun title(sentence: String, name: String): String? {
            if (name.isEmpty() || !sentence.endsWith(name)) return null
            val start = sentence.dropLast(name.length).trimEnd()
            return if (start.endsWith(':') || start.endsWith('：')) start.dropLast(1).trimEnd().ifEmpty { null } else null
        }

        /**
         * O botão de um cartão a que uma seta leva, a partir de [from]: ← → ([dx]) pela ordem deles, ↑ ↓ ([dy]) ao mais perto da linha de
         * cima ou de baixo. -1: para esse lado não há nenhum. [xs]: o meio de cada um; [ys]: o cimo.
         */
        fun button(xs: List<Int>, ys: List<Int>, from: Int, dx: Int, dy: Int): Int {
            if (from !in xs.indices || xs.size != ys.size) return -1
            if (dx != 0) return (from + dx).takeIf { it in xs.indices } ?: -1
            val row = (if (dy > 0) ys.filter { it > ys[from] }.minOrNull() else ys.filter { it < ys[from] }.maxOrNull()) ?: return -1
            return xs.indices.filter { ys[it] == row }.minBy { abs(xs[it] - xs[from]) }
        }

        /**
         * O pescoço entre duas gotas que se separam (a pequena a sair da grande): um círculo em [x1] com raio [r1] e outro em [x2] com
         * raio [r2], à mesma altura [y1] e [y2]. [stick] de 0 (nada) a 1. Devolve os pontos do desenho: a partida, a curva até à outra gota
         * (dois pontos de controlo e a chegada), a linha para o outro lado dela, e a curva de volta (outra vez três); null se já não se tocam.
         */
        fun neck(x1: Float, y1: Float, r1: Float, x2: Float, y2: Float, r2: Float, stick: Float): FloatArray? {
            val d = hypot(x2 - x1, y2 - y1)
            if (stick <= 0.01f || r1 <= 0f || r2 <= 0f || d <= abs(r1 - r2) || d > (r1 + r2) * NECK_REACH) return null
            val pi = PI.toFloat()
            val v = NECK * stick.coerceAtMost(1f)
            val over = d < r1 + r2
            val u1 = if (over) acos(((r1 * r1 + d * d - r2 * r2) / (2 * r1 * d)).coerceIn(-1f, 1f)) else 0f
            val u2 = if (over) acos(((r2 * r2 + d * d - r1 * r1) / (2 * r2 * d)).coerceIn(-1f, 1f)) else 0f
            val to = atan2(y2 - y1, x2 - x1)
            val spread = acos(((r1 - r2) / d).coerceIn(-1f, 1f))
            val a1 = u1 + (spread - u1) * v
            val a2 = pi - u2 - (pi - u2 - spread) * v
            fun point(x: Float, y: Float, angle: Float, r: Float) = floatArrayOf(x + cos(angle) * r, y + sin(angle) * r)
            val p1a = point(x1, y1, to + a1, r1)
            val p1b = point(x1, y1, to - a1, r1)
            val p2a = point(x2, y2, to + a2, r2)
            val p2b = point(x2, y2, to - a2, r2)
            val handle = min(v * HANDLE, hypot(p1a[0] - p2a[0], p1a[1] - p2a[1]) / (r1 + r2)) * min(1f, d * 2 / (r1 + r2))
            val h1 = r1 * handle
            val h2 = r2 * handle
            return p1a + point(p1a[0], p1a[1], to + a1 - pi / 2, h1) + point(p2a[0], p2a[1], to + a2 + pi / 2, h2) + p2a +
                p2b + point(p2b[0], p2b[1], to - a2 - pi / 2, h2) + point(p1b[0], p1b[1], to - a1 + pi / 2, h1) + p1b
        }

        private const val NECK = 0.5f
        private const val HANDLE = 2.4f
        private const val NECK_REACH = 1.6f
    }
}
