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
import cc.slokker.itv.ui.glass.averageColor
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
        // A cópia que a lente dobra na borda dos painéis. Duas alternadas: escreve-se sempre na que não está a ser mostrada.
        val copies = Array(2) { createBitmap(LENS_WIDTH, LENS_HEIGHT) }
        val images = copies.map { it.asImageBitmap() }
        // E uma miniatura dela, só para a cor média. Sem alocações por frame.
        val small = createBitmap(AVERAGE_WIDTH, AVERAGE_HEIGHT)
        val shrink = android.graphics.Canvas(small)
        val shrinkTo = android.graphics.Rect(0, 0, AVERAGE_WIDTH, AVERAGE_HEIGHT)
        val filter = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
        val pixels = IntArray(AVERAGE_WIDTH * AVERAGE_HEIGHT)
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
            // O vidro renova-se a uma fração do vídeo (até ~30 por segundo: ao lado do vídeo nítido,
            // uma borda mais lenta notava-se), alinhado com os frames dele. Sem desvanecer entre cópias: no Android 11 cada cópia prende a thread de desenho, e uma
            // animação contínua do vidro perdia um frame a cada cópia; menos cópias, menos frames perdidos no resto.
            val videoFps = player.videoFormat()?.frameRate?.takeIf { it > 0f } ?: DEFAULT_BACKDROP_FPS
            val videoFrameMs = 1000f / videoFps
            val frameMs = (videoFrameMs * kotlin.math.ceil(BACKDROP_MIN_FRAME_MS / videoFrameMs)).toLong().coerceIn(BACKDROP_MIN_FRAME_MS, 120L)
            view.capture(LENS_WIDTH, LENS_HEIGHT, into = copies[next])?.let { frame ->
                val target = next
                val average = withContext(Dispatchers.Default) {
                    shrink.drawBitmap(frame, null, shrinkTo, filter)
                    small.getPixels(pixels, 0, AVERAGE_WIDTH, 0, 0, AVERAGE_WIDTH, AVERAGE_HEIGHT)
                    averageColor(pixels)
                }
                backdrop.image = images[target]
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
            delay(if (left <= SLEEP_WARNING_MS + 1_000) toNextSecond(left) else minOf(left - SLEEP_WARNING_MS, 30_000))
        }
    }
}

/** Faltam [left] ms: daqui a quanto o número de segundos muda. (Um texto que esperasse sempre 1 s ia ficando para trás do anel ao lado.) */
internal fun toNextSecond(left: Long): Long = if (left <= 0) 1_000 else (left - 1) % 1_000 + 1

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
/** A cópia que a lente dobra na borda do vidro: quase tão nítida como o vídeo, que se vê ao lado dela. */
private const val LENS_WIDTH = 960
private const val LENS_HEIGHT = 540
private const val AVERAGE_WIDTH = 64
private const val AVERAGE_HEIGHT = 36

private const val DEFAULT_BACKDROP_FPS = 30f

/** Quanto tempo depois da última tecla o fundo do vidro espera, no mínimo, para voltar a acompanhar o vídeo. */
private const val BACKDROP_PAUSE_MS = 350L

/** E quanto tempo depois de os painéis pararem de mexer (ver PanelMotion). */
private const val BACKDROP_SETTLE_MS = 100L

/** O intervalo mínimo entre cópias do vídeo para o vidro (~30 por segundo). */
private const val BACKDROP_MIN_FRAME_MS = 33L
