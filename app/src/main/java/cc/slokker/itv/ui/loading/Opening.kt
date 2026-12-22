package cc.slokker.itv.ui.loading

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.opening.OpeningTimeline
import kotlinx.coroutines.delay

/**
 * A abertura escolhida (Definições → Aspeto → Abertura), guardada à parte: decide-se no primeiro frame da app, antes de
 * as definições virem do disco.
 */
object OpeningChoice {
    private const val KEY = "style"
    private fun store(context: Context) = context.getSharedPreferences("opening", Context.MODE_PRIVATE)

    fun read(context: Context): String = store(context).getString(KEY, null)?.takeIf { it in Prefs.Openings.IDS } ?: Prefs.Openings.OLD_TV

    fun remember(context: Context, style: String) {
        if (read(context) != style) store(context).edit().putString(KEY, style).apply()
    }

    /** As animações do sistema desligadas (acessibilidade): sem chuva a piscar, só o logo. */
    fun reduceMotion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

/**
 * A abertura "TV antiga" por cima do ecrã que se monta por baixo (ver [OpeningTimeline]). [skipped]: uma tecla saltou-a.
 * [onDone]: já não tapa nada.
 */
@Composable
fun OldTvOpening(timeline: OpeningTimeline, sound: Boolean, skipped: Boolean, onDone: () -> Unit) {
    val context = LocalContext.current
    val done by rememberUpdatedState(onDone)
    val clock = remember { OpeningClock() }
    val player = remember { if (sound) OpeningSound(context, timeline, clock::start) else null }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(skipped) {
        if (!skipped) return@LaunchedEffect
        clock.start()
        timeline.skip(clock.seconds())
        player?.stop()
    }
    // A app saiu da frente: acaba já (e cala-se).
    LifecycleStartEffect(Unit) {
        onStopOrDispose {
            clock.start()
            timeline.skip(clock.seconds())
            player?.stop()
            OpeningGate.set(1f)
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { }
            val t = clock.seconds()
            if (failed) break
            if (t < 0) continue
            OpeningGate.set(timeline.channelGain(t).toFloat())
            if (timeline.finished(t)) break
        }
        OpeningGate.set(1f)
        IntroCover.covering = false
        done()
    }
    DisposableEffect(Unit) { onDispose { OpeningGate.set(1f) } }
    val picture = remember { OpeningPicture(timeline, clock::seconds, onFailed = { failed = true }) }
    // Começa com as duas superfícies prontas (compilar a segunda a meio parava a primeira), no máximo ao fim de 0,6 s.
    var pending by remember { mutableIntStateOf(2) }
    LaunchedEffect(pending == 0) {
        if (pending > 0) delay(600)
        if (player != null) player.start() else clock.start()
    }
    var clearing by remember { mutableStateOf(false) }
    AndroidView(factory = { ctx -> OpeningTexture(ctx, picture, onReady = { pending-- }, onShown = { clearing = true }) }, modifier = Modifier.fillMaxSize())
    if (!clearing) AndroidView(
        factory = { ctx -> OpeningSurface(ctx, picture, onReady = { pending-- }) },
        modifier = Modifier.fillMaxSize(),
    )
}

/** O tempo da abertura: começa quando a superfície está pronta e o som começou a sair. */
private class OpeningClock {
    @Volatile private var from = 0L

    fun start() {
        if (from == 0L) from = SystemClock.elapsedRealtimeNanos()
    }

    fun seconds(): Double = if (from == 0L) -1.0 else (SystemClock.elapsedRealtimeNanos() - from) / 1e9 / slow

    /** Testes: `adb shell setprop debug.goattv.openingslow 8` mostra-a 8 vezes mais devagar (para a gravar no emulador). */
    private val slow = if (!cc.slokker.itv.BuildConfig.DEBUG) 1.0 else runCatching {
        Runtime.getRuntime().exec(arrayOf("getprop", "debug.goattv.openingslow")).inputStream.bufferedReader().readText().trim().toDouble()
    }.getOrDefault(1.0)
}

/** Com as animações desligadas: o logo parado um momento (quem a mostra desvanece-a). */
@Composable
fun StillOpening(onDone: () -> Unit) {
    val images = rememberLogoImages()
    val done by rememberUpdatedState(onDone)
    LaunchedEffect(Unit) {
        delay(1_500)
        done()
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color.Black)
        drawLogo(images, INTRO_END, intro = true)
    }
}
