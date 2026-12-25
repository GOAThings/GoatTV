package cc.slokker.itv.ui.player

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.media3.common.Player
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.AppViewModel
import kotlinx.coroutines.delay

// Os trabalhos de fundo do ecrã do player que não dependem das teclas nem dos painéis: o temporizador
// e os lembretes (o fundo do vidro, da TV, está em GlassBackdropEffect.kt). Cada um no seu efeito, com o estado que lhe cabe.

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
internal const val SLEEP_WARNING_MS = 60_000L
private const val REMINDER_CARD_MS = 45_000L
private const val REMINDER_SWITCH_SECONDS = 10
