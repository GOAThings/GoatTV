package cc.slokker.itv.recording

import android.net.Uri
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import cc.slokker.itv.data.StreamCandidate
import cc.slokker.itv.data.TsScanner
import cc.slokker.itv.data.recording.AiredProgramme
import cc.slokker.itv.data.recording.AiredRecording
import cc.slokker.itv.data.recording.MediaSpan
import cc.slokker.itv.data.recording.RecordingSpace
import cc.slokker.itv.ui.player.engine.OpenRetry
import cc.slokker.itv.ui.player.engine.StreamGate
import cc.slokker.itv.ui.player.engine.providerHttp
import cc.slokker.itv.ui.player.goatcore.HlsDataSource
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import kotlinx.coroutines.runBlocking

/** De onde vem o vídeo: as tentativas, e a hora a que elas começam (o servidor trabalha ao minuto; um portal Stalker dá sempre o programa inteiro). */
internal class AiredSource(val candidates: List<StreamCandidate>, val startMs: Long, val userAgent: String, val referrer: String?)

/**
 * Copia um programa que já deu do arquivo do servidor para [out], a continuar do que lá está ([AiredProgramme.savedMs]). Lê tão depressa quanto o
 * servidor der. Cai a ligação: pede o resto a partir de onde ia. Corre numa thread sua ([start]); [stop] pára onde vai, e mais tarde outra continua.
 *
 * [beside]: ao lado do que se está a ver (outra ligação da conta); senão usa o portão do player, e um canal que se abra fecha-lhe a ligação.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class AiredCopy(
    val programme: AiredProgramme,
    val beside: Boolean,
    private val out: File,
    private val source: suspend (positionMs: Long) -> AiredSource?,
    private val freeBytes: () -> Long,
    private val onProgress: (savedMs: Long, bytes: Long) -> Unit,
    private val onEnd: (end: End, savedMs: Long, bytes: Long) -> Unit,
) {
    enum class End {
        /** Tudo no disco. */
        DONE,
        /** Parou-se ([stop]): é para continuar. */
        PAUSED,
        /** O servidor não deixa ligar, ou deixou de dar a meio: vale a pena tentar mais tarde. */
        LATER,
        /** O servidor já não tem (o resto de)ste programa, ou não o dá num formato que se possa gravar. */
        GONE,
        NO_SPACE,
    }
    @Volatile private var stopped = false
    @Volatile private var open: DataSource? = null
    private val gate = if (beside) StreamGate() else StreamGate.MAIN
    private var saved = programme.savedMs
    private var bytes = programme.bytes
    private val thread = Thread({ run() }, "aired-${programme.id}").apply { isDaemon = true }

    fun start() = thread.start()

    fun stop() {
        stopped = true
        thread.interrupt()
        // Uma leitura presa (servidor parado) só acabava no timeout.
        open?.let { src -> Thread { runCatching { src.close() } }.apply { isDaemon = true }.start() }
    }

    private enum class Turn { ENDED, NOT_TS, NO_SPACE }

    /** A resposta da última ligação recusada. */
    private var refused: Int? = null

    private fun run() {
        var end = End.LATER
        try {
            out.parentFile?.mkdirs()
            RandomAccessFile(out, "rw").use { file ->
                // O que se escreveu depois da última vez que se tomou nota (a app acabou a meio) volta a pedir-se.
                bytes = minOf(bytes, file.length())
                if (bytes == 0L) saved = 0
                file.setLength(bytes)
                file.seek(bytes)
                var stuck = 0
                while (!stopped) {
                    // (Um arquivo sem horas que caiu a meio: não se sabe onde ia, começa-se do princípio.)
                    if (saved == 0L && bytes > 0) {
                        bytes = 0
                        file.setLength(0)
                        file.seek(0)
                    }
                    val before = saved
                    refused = null
                    val turn = try {
                        turn(file)
                    } catch (e: IOException) {
                        if (!stopped) Log.i(TAG, "Aired: ${programme.title} aos ${saved / 1000} s: $e")
                        refused = OpenRetry.httpCode(e)
                        if (RecordingSpace.mustStop(freeBytes())) Turn.NO_SPACE else Turn.ENDED
                    }
                    onProgress(saved, bytes)
                    if (stopped) break
                    if (AiredRecording.complete(saved, programme.wantedMs)) {
                        end = End.DONE
                        break
                    }
                    if (turn == Turn.NO_SPACE) {
                        end = End.NO_SPACE
                        break
                    }
                    stuck = if (saved - before >= PROGRESS_MS) 0 else stuck + 1
                    val wait = if (turn == Turn.NOT_TS) null else AiredRecording.retryMs(stuck)
                    if (wait == null) {
                        end = if (turn == Turn.NOT_TS || refused in GONE_CODES) End.GONE else End.LATER
                        break
                    }
                    Thread.sleep(wait)
                }
            }
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            Log.w(TAG, "Aired: ${programme.title}", e)
            end = if (RecordingSpace.mustStop(freeBytes())) End.NO_SPACE else End.LATER
        }
        onEnd(if (stopped) End.PAUSED else end, saved, bytes)
    }

    /** Uma ligação: pede a partir de onde vai e escreve até ao fim do que o servidor der (ou do programa). */
    private fun turn(file: RandomAccessFile): Turn {
        val from = saved
        val src = runBlocking { source(from) } ?: return Turn.ENDED
        var last: IOException? = null
        for (candidate in src.candidates) {
            if (stopped) return Turn.ENDED
            // Com o portão do player: se ele voltou a abrir um canal, a ligação é dele.
            if (!beside && gate.openCount > 0) return Turn.ENDED
            val http = providerHttp(src.userAgent, src.referrer)
            val source = gate.factory(if (candidate.isHls) HlsDataSource.Factory(http) else http, exclusive = true).createDataSource()
            open = source
            try {
                source.open(DataSpec(Uri.parse(candidate.url)))
                // O que o servidor dá antes do ponto pedido (ele trabalha ao minuto) já está no ficheiro.
                val turn = copy(source, file, skipMs = programme.fromMs + from - src.startMs)
                if (turn != Turn.NOT_TS || candidate === src.candidates.last()) return turn
            } catch (e: IOException) {
                last = e
                if (saved > from) throw e
            } finally {
                open = null
                runCatching { source.close() }
            }
        }
        throw last ?: IOException("sem tentativas")
    }

    /** [skipMs]: quanto o servidor dá antes do ponto onde se vai; negativo se só tem de mais à frente (um portal começa no programa, e não na margem). */
    private fun copy(source: DataSource, file: RandomAccessFile, skipMs: Long): Turn {
        val skip = skipMs.coerceAtLeast(0)
        val base = saved + (-skipMs).coerceAtLeast(0)
        val span = MediaSpan()
        // Sem nada para saltar escreve-se logo; senão, da primeira imagem que já passou do ponto.
        var writeFrom = if (skip < SKIP_MIN_MS) 0L else -1L
        var endAt = -1L
        val scanner = TsScanner(onTime = { offset, time ->
            span.onTime(time)
            if (writeFrom < 0 && span.ms >= skip) writeFrom = offset
            if (endAt < 0 && base + (span.ms - skip).coerceAtLeast(0) >= programme.wantedMs) endAt = offset
        }) { _, _ -> }
        scanner.reset(0)
        val buffer = ByteArray(BUFFER_BYTES)
        var pos = 0L
        var noted = System.nanoTime()
        while (!stopped) {
            val n = source.read(buffer, 0, buffer.size)
            if (n == C.RESULT_END_OF_INPUT) {
                // Um arquivo sem horas: o fim que o servidor deu é o do programa. (Só conta o que esta ligação deu: uma resposta vazia não acaba nada.)
                if (span.ms == 0L && pos > NO_CLOCK_BYTES && !stopped) saved = programme.wantedMs
                break
            }
            if (n <= 0) continue
            scanner.feed(buffer, 0, n)
            if (scanner.isTs == false) return Turn.NOT_TS
            // Um arquivo sem horas: não se sabe onde vai, escreve-se tudo.
            if (writeFrom < 0 && span.ms == 0L && pos > NO_CLOCK_BYTES) writeFrom = pos
            if (writeFrom >= 0) {
                // O primeiro pacote pode ter começado no bocado anterior: começa-se no seguinte.
                while (writeFrom < pos) writeFrom += TS_PACKET
                val a = (writeFrom - pos).coerceIn(0, n.toLong()).toInt()
                val b = if (endAt >= 0) (endAt - pos).coerceIn(a.toLong(), n.toLong()).toInt() else n
                if (b > a) {
                    file.write(buffer, a, b - a)
                    bytes += b - a
                    writeFrom = pos + b
                }
                // (No mesmo bocado podem vir imagens para lá do fim.)
                if (endAt >= 0) saved = programme.wantedMs else if (span.ms > 0) saved = base + (span.ms - skip).coerceAtLeast(0)
            }
            pos += n
            if (endAt >= 0) break
            if (System.nanoTime() - noted >= NOTE_NANOS) {
                noted = System.nanoTime()
                onProgress(saved, bytes)
                if (RecordingSpace.mustStop(freeBytes())) return Turn.NO_SPACE
            }
        }
        return Turn.ENDED
    }

    private companion object {
        const val TAG = "Recordings"
        const val BUFFER_BYTES = 128 * 1024
        const val TS_PACKET = 188
        const val SKIP_MIN_MS = 1_500L
        const val NO_CLOCK_BYTES = 4L * 1024 * 1024
        const val NOTE_NANOS = 3_000_000_000L

        /** Uma ligação que deu menos do que isto não avançou nada. */
        const val PROGRESS_MS = 2_000L

        /** O servidor já não tem o programa. */
        val GONE_CODES = setOf(404, 410)
    }
}
