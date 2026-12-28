package cc.slokker.itv.data.recording

import cc.slokker.itv.data.CatchupRules

/**
 * Um programa que já deu, por gravar do arquivo do servidor (o catch-up): fica na lista ([Schedule.aired]) até estar todo no disco. Pára e continua
 * de onde ia quando a ligação faz falta (o fornecedor só deixa uma) ou a app acaba a meio. Os endereços pedem-se ao abrir, e não se guardam.
 */
data class AiredProgramme(
    /** O mesmo da gravação que vai ser (e do ficheiro dela). */
    val id: String,
    val playlistId: String,
    val channelKey: String,
    val channelName: String,
    val logo: String?,
    val title: String,
    /** O programa no guia. */
    val startMs: Long,
    val endMs: Long,
    /** O que se pede ao servidor: o programa com as margens (ver [AiredRecording.window]). */
    val fromMs: Long,
    val toMs: Long,
    val groupId: String? = null,
    /** O que já está no ficheiro: tempo de vídeo e bytes. */
    val savedMs: Long = 0,
    val bytes: Long = 0,
) {
    val wantedMs: Long get() = (toMs - fromMs).coerceAtLeast(1)
    val percent: Int get() = (savedMs * 100 / wantedMs).toInt().coerceIn(0, 99)
    fun same(playlistId: String, channelKey: String, startMs: Long) = this.playlistId == playlistId && this.channelKey == channelKey && this.startMs == startMs
}

object AiredRecording {
    /** Como se pode ligar agora ao servidor para gravar. */
    const val ROOM_NONE = 0
    /** Ninguém a ver: com a ligação do player. */
    const val ROOM_ALONE = 1
    /** Ao lado do que se vê: a conta deixa mais ligações. */
    const val ROOM_BESIDE = 2

    /** Falta isto (ou 2 %) e o servidor não dá mais: está completa. Os servidores cortam uns segundos nas pontas. */
    private const val SPARE_MS = 45_000L

    /** O programa com as margens, sem passar do que o servidor já tem guardado. */
    fun window(startMs: Long, endMs: Long, beforeMin: Int, afterMin: Int, nowMs: Long): RecordingPlan.Window {
        val w = RecordingPlan.window(startMs, endMs, beforeMin, afterMin)
        return RecordingPlan.Window(w.fromMs, minOf(w.toMs, nowMs - CatchupRules.MIN_AGE_MS).coerceAtLeast(endMs))
    }

    fun complete(savedMs: Long, wantedMs: Long): Boolean = savedMs >= wantedMs - maxOf(SPARE_MS, wantedMs / 50).coerceAtMost(wantedMs / 2)

    /** Quanto esperar antes de ligar outra vez, depois de [stuck] vezes seguidas sem avançar nada; null = desiste. */
    fun retryMs(stuck: Int): Long? = when (stuck) {
        0 -> 1_000
        1 -> 3_000
        2 -> 10_000
        3 -> 30_000
        else -> null
    }

    /**
     * Pode gravar agora? [watching]: o player está a usar a conta deste programa; [others]: as outras ligações abertas nela (canais extra e
     * gravações do direto); [limit]: quantas deixa (null = não se sabe, e conta-se com uma).
     */
    fun room(watching: Boolean, others: Int, limit: Int?): Int = when {
        !watching && others == 0 -> ROOM_ALONE
        (if (watching) 1 else 0) + others < (limit ?: 1) -> ROOM_BESIDE
        else -> ROOM_NONE
    }
}

/**
 * Quanto vídeo passou, pela hora que cada imagem traz. Um buraco no arquivo (até [MAX_HOLE_MS], e se as imagens seguintes continuarem daí) conta como
 * passado: senão pedia-se outra vez o fim. Um relógio que recomeça noutro sítio não conta.
 */
class MediaSpan {
    private var last = -1L
    private var hole = 0L
    var ms = 0L
        private set

    fun onTime(timeMs: Long) {
        val step = timeMs - last
        when {
            last < 0 -> Unit
            step in 0..MAX_STEP_MS -> {
                ms += step + hole
                hole = 0
            }
            else -> hole = step.takeIf { it in 0..MAX_HOLE_MS } ?: 0
        }
        last = timeMs
    }

    private companion object {
        const val MAX_STEP_MS = 5_000L
        const val MAX_HOLE_MS = 30 * 60_000L
    }
}
