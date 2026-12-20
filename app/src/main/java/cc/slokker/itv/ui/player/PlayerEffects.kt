package cc.slokker.itv.ui.player

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.createBitmap
import androidx.media3.common.Player
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.glass.GlassBackdrop
import cc.slokker.itv.ui.glass.PanelMotion
import cc.slokker.itv.ui.glass.blurInto
import cc.slokker.itv.ui.glass.LUMA_COLS
import cc.slokker.itv.ui.glass.LUMA_ROWS
import cc.slokker.itv.ui.glass.measureBackdrop
import androidx.compose.ui.graphics.Color
import kotlin.math.roundToInt
import cc.slokker.itv.ui.player.engine.videoFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// Os trabalhos de fundo do ecrã do player que não dependem das teclas nem dos painéis: o fundo do vidro, o
// temporizador e os lembretes. Cada um no seu efeito, com o estado que lhe cabe.

/**
 * Fundo do vidro: cópia do vídeo de [videoView], renovada enquanto [visible] (há painéis à vista).
 * [lastInput] é a hora da última tecla: enquanto se navega, o fundo fica parado.
 */
@Composable
internal fun GlassBackdropEffect(visible: Boolean, videoView: VideoView?, backdrop: GlassBackdrop, glassOpacity: Int, lastInput: LongArray, player: Player) {
    val latestOpacity by rememberUpdatedState(glassOpacity)
    LaunchedEffect(visible, videoView) {
        val view = videoView ?: return@LaunchedEffect
        val scratch = createBitmap(BACKDROP_WIDTH, BACKDROP_HEIGHT)
        // A lente mostra a cópia nítida, só na borda do painel; a pequena, desfocada, fica para medir o brilho.
        val sharp = Array(2) { createBitmap(LENS_WIDTH, LENS_HEIGHT) }
        val sharpImages = sharp.map { it.asImageBitmap() }
        val shrink = android.graphics.Canvas(scratch)
        val shrinkTo = android.graphics.Rect(0, 0, BACKDROP_WIDTH, BACKDROP_HEIGHT)
        val smoothPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        // Dois buffers alternados: escreve-se sempre no que não está a ser mostrado. Sem alocações por frame.
        val buffers = Array(2) { createBitmap(BACKDROP_WIDTH, BACKDROP_HEIGHT) }
        val workA = IntArray(BACKDROP_WIDTH * BACKDROP_HEIGHT)
        val workB = IntArray(BACKDROP_WIDTH * BACKDROP_HEIGHT)
        // O brilho por zonas, suavizado entre cópias (um flash não faz o véu piscar); dois arrays alternados.
        val smooth = FloatArray(LUMA_COLS * LUMA_ROWS)
        val measured = FloatArray(LUMA_COLS * LUMA_ROWS)
        val grids = Array(2) { FloatArray(LUMA_COLS * LUMA_ROWS) }
        var first = true
        var next = 0
        while (visible) {
            val started = SystemClock.uptimeMillis()
            // Com o vidro quase opaco o fundo nem se vê, por isso não vale a pena renová-lo.
            val opaque = latestOpacity >= 95 && backdrop.image != null
            // Enquanto alguma coisa mexe nos painéis, o fundo fica parado: cada cópia prende a thread de desenho da app
            // (10–80 ms na SHIELD), e a meio do deslizar da lista via-se (≈70% dos frames a tempo; sem cópias, 97%).
            // Mal tudo pára, volta a acompanhar o vídeo; logo a seguir a uma tecla espera um pouco, que o deslizar
            // pode ainda nem ter começado (e há animações curtas, como o desvanecer das linhas, que não contam).
            val navigating = !PanelMotion.quietFor(BACKDROP_SETTLE_MS) || SystemClock.uptimeMillis() - lastInput[0] < BACKDROP_PAUSE_MS
            // Debaixo da abertura também não: não se vê, e tirava tempo aos frames dela.
            if (opaque || navigating || backdrop.hold || cc.slokker.itv.ui.loading.IntroCover.covering) {
                delay(50)
                continue
            }
            // O vidro renova-se a uma fração do vídeo (até ~30 por segundo: ao lado do vídeo nítido, uma borda mais lenta notava-se), alinhado com os
            // frames dele. Sem desvanecer entre cópias: no Android 11 cada cópia prende a thread de desenho, e uma
            // animação contínua do vidro perdia um frame a cada cópia; menos cópias, menos frames perdidos no resto.
            val videoFps = player.videoFormat()?.frameRate?.takeIf { it > 0f } ?: DEFAULT_BACKDROP_FPS
            val videoFrameMs = 1000f / videoFps
            val frameMs = (videoFrameMs * kotlin.math.ceil(BACKDROP_MIN_FRAME_MS / videoFrameMs)).toLong().coerceIn(BACKDROP_MIN_FRAME_MS, 120L)
            view.capture(LENS_WIDTH, LENS_HEIGHT, into = sharp[next])?.let { frame ->
                val target = next
                val average = withContext(Dispatchers.Default) {
                    shrink.drawBitmap(frame, null, shrinkTo, smoothPaint)
                    blurInto(scratch, buffers[target], workA, workB, radius = BACKDROP_BLUR)
                    measureBackdrop(workA, BACKDROP_WIDTH, BACKDROP_HEIGHT, measured)
                }
                val grid = grids[target % 2]
                for (i in smooth.indices) {
                    smooth[i] = if (first) measured[i] else smooth[i] * 0.6f + measured[i] * 0.4f
                    grid[i] = smooth[i]
                }
                first = false
                backdrop.image = sharpImages[target]
                backdrop.luma = grid
                // A cor do contorno arredondada (16 níveis): só muda quando a cena muda.
                backdrop.average = Color(
                    (average.red * 16).roundToInt() / 16f, (average.green * 16).roundToInt() / 16f, (average.blue * 16).roundToInt() / 16f,
                )
                next = 1 - target
            }
            delay((frameMs - (SystemClock.uptimeMillis() - started)).coerceAtLeast(4))
        }
    }
}

/**
 * Temporizador para desligar: [onWarning] com os segundos que faltam no último minuto (null fora dele) e, no fim,
 * pára o [player] e fecha a app.
 */
@Composable
internal fun SleepTimerEffect(vm: AppViewModel, sleepAt: Long?, player: Player, context: Context, onWarning: (Int?) -> Unit) {
    LaunchedEffect(sleepAt) {
        val at = sleepAt
        if (at == null) {
            onWarning(null)
            return@LaunchedEffect
        }
        while (true) {
            val left = at - System.currentTimeMillis()
            if (left <= 0) {
                player.stop()
                vm.setSleepTimer(null, announce = false)
                (context as? Activity)?.finish()
                break
            }
            onWarning(if (left <= SLEEP_WARNING_MS) ((left + 999) / 1000).toInt() else null)
            delay(if (left <= SLEEP_WARNING_MS + 1_000) 1_000 else minOf(left - SLEEP_WARNING_MS, 30_000))
        }
    }
}

/**
 * O lembrete a mostrar: vê de 15 em 15 s se algum programa vai começar; sem resposta, o aviso some-se sozinho
 * (e o lembrete conta como visto).
 */
@Composable
internal fun rememberDueReminder(vm: AppViewModel): MutableState<Reminder?> {
    val state = remember { mutableStateOf<Reminder?>(null) }
    var reminder by state
    LaunchedEffect(Unit) {
        while (true) {
            if (reminder == null) vm.dueReminder(System.currentTimeMillis())?.let { reminder = it }
            delay(15_000)
        }
    }
    LaunchedEffect(reminder) {
        val r = reminder ?: return@LaunchedEffect
        delay(REMINDER_CARD_MS)
        if (reminder == r) {
            vm.consumeReminder(r, watch = false)
            reminder = null
        }
    }
    return state
}

/**
 * Com "os lembretes mudam de canal" ([auto]): conta os segundos até mudar sozinho e chama [onSwitch]; devolve quantos
 * faltam (null sem a definição ou sem lembrete). TV e telemóvel.
 */
@Composable
internal fun reminderCountdown(reminder: Reminder?, auto: Boolean, onSwitch: (Reminder) -> Unit): Int? {
    var left by remember(reminder) { mutableStateOf<Int?>(null) }
    val switch by rememberUpdatedState(onSwitch)
    LaunchedEffect(reminder, auto) {
        val r = reminder
        if (r == null || !auto) {
            left = null
            return@LaunchedEffect
        }
        for (s in REMINDER_SWITCH_SECONDS downTo 1) {
            left = s
            delay(1_000)
        }
        left = null
        switch(r)
    }
    return left
}

/** O temporizador avisa no último minuto. */
private const val SLEEP_WARNING_MS = 60_000L
private const val REMINDER_CARD_MS = 45_000L
private const val REMINDER_SWITCH_SECONDS = 10
private const val BACKDROP_WIDTH = 192
private const val BACKDROP_HEIGHT = 108

/** A cópia que a lente dobra na borda do vidro: quase tão nítida como o vídeo, que se vê ao lado dela. */
private const val LENS_WIDTH = 960
private const val LENS_HEIGHT = 540

/** O raio da desfocagem na cópia do vídeo (3 passagens). Com mais, a dobra nas bordas do vidro não se via. */
private const val BACKDROP_BLUR = 2
private const val DEFAULT_BACKDROP_FPS = 30f

/** Quanto tempo depois da última tecla o fundo do vidro espera, no mínimo, para voltar a acompanhar o vídeo. */
private const val BACKDROP_PAUSE_MS = 350L

/** E quanto tempo depois de os painéis pararem de mexer (ver PanelMotion). */
private const val BACKDROP_SETTLE_MS = 100L

/** O intervalo mínimo entre cópias do vídeo para o vidro (~30 por segundo). */
private const val BACKDROP_MIN_FRAME_MS = 33L
