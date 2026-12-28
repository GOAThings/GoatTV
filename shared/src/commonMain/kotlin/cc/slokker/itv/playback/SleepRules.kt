package cc.slokker.itv.playback

import kotlin.math.abs

/** O fim do que se está a ver, até onde o temporizador pode esperar: [id] diz que programa é, e [atMs] a que horas acaba. */
data class SleepEnd(val id: String, val title: String, val atMs: Long)

/** O temporizador "no fim do programa". Igual no Android e na Apple. */
object SleepRules {
    /** Com menos do que isto até ao fim, já não se oferece. */
    const val MIN_LEFT_MS = 60_000L

    /** De quanto em quanto se vê se o fim mudou. */
    const val CHECK_MS = 5_000L

    /** Em direto, ou [behindMs] atrás dele: o programa acaba esse tempo mais tarde (e em pausa vai-se afastando). */
    fun live(channel: String, title: String, startMs: Long, endMs: Long, behindMs: Long): SleepEnd =
        SleepEnd("$channel|$startMs", title, endMs + behindMs)

    /** Um programa que já deu, ou uma gravação: o que falta ver a partir de [positionMs], à velocidade a que está a dar. */
    fun archive(channel: String, title: String, startMs: Long, endMs: Long, positionMs: Long, speed: Double, nowMs: Long): SleepEnd {
        val left = (endMs - startMs - positionMs).coerceAtLeast(0)
        return SleepEnd("$channel|$startMs", title, nowMs + (left / (if (speed > 0) speed else 1.0)).toLong())
    }

    fun offers(end: SleepEnd?, nowMs: Long): Boolean = end != null && end.atMs - nowMs >= MIN_LEFT_MS

    /**
     * A hora do temporizador, que estava em [atMs] à espera do programa [id]: vai atrás do fim dele (uma pausa, um salto, o guia que mudou). Já a
     * dar outra coisa ([end]) fica onde estava. Longe do fim só muda se for por muito, para não andar sempre a mexer no que está no ecrã.
     */
    fun follow(atMs: Long, id: String, end: SleepEnd?, nowMs: Long): Long {
        if (end == null || end.id != id) return atMs
        val slack = if (atMs - nowMs > 2 * MIN_LEFT_MS) 20_000 else 2_000
        return if (abs(end.atMs - atMs) < slack) atMs else end.atMs
    }
}
