package io.github.anilbeesetti.nextlib.media3ext.ffdecoder

import kotlin.concurrent.thread

/**
 * Corre [close] até ao fim, mesmo que a thread de quem chama seja interrompida antes ou a meio; a interrupção repõe-se
 * no fim. O fecho do SimpleDecoder espera pela thread dele com join(), e o GoatCore pára as suas com interrupt(): se
 * chegava durante essa espera, o join voltava logo e o FFmpeg era fechado com uma imagem a meio (a app fechava ao mudar
 * de canal). Tirar a interrupção antes não chegava; numa thread só para isto ninguém interrompe.
 */
internal fun uninterrupted(close: () -> Unit) {
    val closer = thread(name = "ffmpeg-close") { runCatching(close) }
    var interrupted = false
    while (true) {
        try {
            closer.join()
            break
        } catch (_: InterruptedException) {
            interrupted = true
        }
    }
    if (interrupted) Thread.currentThread().interrupt()
}
