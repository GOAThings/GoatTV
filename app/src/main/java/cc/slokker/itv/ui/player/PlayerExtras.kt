package cc.slokker.itv.ui.player

import cc.slokker.itv.ui.i18n.capitals
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.speech.RecognizerIntent
import android.content.Intent
import cc.slokker.itv.ui.theme.ItvShapes
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.Catchup
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.Prefs
import cc.slokker.itv.data.Reminder
import cc.slokker.itv.ui.settings.SettingValues
import cc.slokker.itv.ui.settings.SettingsCatalog
import cc.slokker.itv.ui.settings.saveSetting
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.common.ChannelLogo
import cc.slokker.itv.ui.common.KeyHint
import cc.slokker.itv.ui.common.ProgressBar
import cc.slokker.itv.ui.common.formatTime
import cc.slokker.itv.ui.common.rememberNow
import cc.slokker.itv.ui.glass.GlassRow
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.LocalAccent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import cc.slokker.itv.ui.theme.tabular
import cc.slokker.itv.ui.common.focusWithRetry
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import cc.slokker.itv.ui.common.formatDuration
import cc.slokker.itv.data.minutesLeft

/** Pesquisa de canais e programas, encostada à esquerda (como os painéis). */
@Composable
internal fun SearchPanel(vm: AppViewModel, width: Dp, onPick: (AppViewModel.SearchHit) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<AppViewModel.SearchHit>>(emptyList()) }
    val fieldFocus = remember { FocusRequester() }
    val firstResult = remember { FocusRequester() }
    val micFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val now = rememberNow()

    // Pesquisa por voz: o reconhecimento do sistema (o do Google Assistant nas TVs). Sem ele, não há botão.
    val context = LocalContext.current
    val voice = remember { Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).takeIf { it.resolveActivity(context.packageManager) != null } }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!heard.isNullOrEmpty()) {
            query = heard
            keyboard?.hide()
        }
    }
    fun startVoice() {
        val intent = voice ?: return
        keyboard?.hide()
        runCatching {
            listen.launch(
                Intent(intent)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, s.voiceSearch),
            )
        }
    }

    LaunchedEffect(Unit) {
        focusWithRetry(fieldFocus)
        keyboard?.show()
    }
    // Pesquisa enquanto se escreve, com uma pequena pausa (não procura a cada letra).
    LaunchedEffect(query) {
        delay(250)
        hits = withContext(Dispatchers.Default) { vm.search(query) }
    }

    Column(
        modifier
            .padding(start = 24.dp, top = 24.dp, bottom = 24.dp)
            .width(width)
            .fillMaxHeight()
            .glass(ItvShapes.Panel)
            // A tecla de pesquisa (ou a do assistente) com a pesquisa aberta: ouvir.
            .onPreviewKeyEvent { e ->
                val code = e.key.nativeKeyCode
                val voiceKey = code == android.view.KeyEvent.KEYCODE_SEARCH || code == android.view.KeyEvent.KEYCODE_VOICE_ASSIST
                if (!voiceKey || voice == null) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) startVoice()
                true
            }
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text(s.search, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(start = 8.dp, bottom = 12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleSmall.copy(color = ItvColors.Text),
            cursorBrush = SolidColor(LocalAccent.current.start),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSearch = {
                keyboard?.hide()
                if (hits.isNotEmpty()) runCatching { firstResult.requestFocus() }
            }),
            decorationBox = { field ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(ItvIcons.Search, contentDescription = null, modifier = Modifier.size(18.dp), tint = ItvColors.TextDim)
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        if (query.isEmpty()) Text(s.searchHint, color = ItvColors.TextFaint, style = MaterialTheme.typography.titleSmall)
                        field()
                    }
                }
            },
            modifier = Modifier
                .weight(1f)
                .focusRequester(fieldFocus)
                // ↓ no campo vai para os resultados: com o teclado fechado pelo Voltar (sem "Pesquisar"), o campo
                // ficava com o foco e o comando não chegava aos resultados.
                .onPreviewKeyEvent { e ->
                    // → com o campo vazio vai para o microfone (com texto, mexe no cursor).
                    if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight && query.isEmpty() && voice != null) {
                        keyboard?.hide()
                        return@onPreviewKeyEvent runCatching { micFocus.requestFocus() }.isSuccess
                    }
                    if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionDown || hits.isEmpty()) return@onPreviewKeyEvent false
                    keyboard?.hide()
                    runCatching { firstResult.requestFocus() }.getOrDefault(false)
                }
                .clip(ItvShapes.Control)
                .background(Color.White.copy(alpha = 0.12f))
                .padding(horizontal = 14.dp, vertical = 14.dp),
        )
        if (voice != null) {
            Spacer(Modifier.width(8.dp))
            // O botão do microfone: OK começa a ouvir; o que se disse fica no campo e a pesquisa corre como a escrever.
            var micFocused by remember { mutableStateOf(false) }
            Box(
                Modifier
                    .focusRequester(micFocus)
                    .onFocusChanged { micFocused = it.isFocused }
                    .clip(ItvShapes.Control)
                    .background(if (micFocused) Color.White else Color.White.copy(alpha = 0.12f))
                    .clickable { startVoice() }
                    .padding(14.dp),
            ) {
                Icon(ItvIcons.Mic, contentDescription = s.voiceSearch, modifier = Modifier.size(20.dp), tint = if (micFocused) Color.Black else ItvColors.TextDim)
            }
        }
        }
        Spacer(Modifier.height(10.dp))
        when {
            query.trim().length < 2 -> Text(s.searchMinChars, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
            hits.isEmpty() -> Text(s.searchNoResults, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(8.dp))
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
            items(hits, key = { h -> h.channel.uid.toString() + ":" + (h.programme?.startMs ?: 0) }) { hit ->
                val p = hit.programme
                val first = hit == hits.first()
                GlassRow(
                    onClick = { onPick(hit) },
                    modifier = if (first) Modifier.focusRequester(firstResult) else Modifier,
                    leading = if (prefs.showLogos) {
                        { ChannelLogo(hit.channel, 34.dp); Spacer(Modifier.width(12.dp)) }
                    } else {
                        null
                    },
                    trailing = if (p != null && vm.hasReminder(hit.channel, p)) {
                        { Icon(ItvIcons.Bell, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                    title = p?.title ?: hit.channel.name,
                    subtitle = when {
                        p == null -> vm.content.value?.categoryName(hit.channel.categoryId)
                        p.startMs <= now -> s.nowOn(hit.channel.name)
                        else -> "${formatTime(p.startMs)} · ${hit.channel.name}"
                    },
                )
            }
        }
    }
}

/** Número a ser escrito no comando, com o canal que lhe corresponde. */
@Composable
internal fun NumberEntryBadge(number: String, channel: Channel?, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(horizontal = 48.dp, vertical = 27.dp)
            .widthIn(min = 160.dp)
            .glass(ItvShapes.Card, notice = true)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.End,
    ) {
        Text(number, style = MaterialTheme.typography.displaySmall.copy(fontWeight = FontWeight.SemiBold))
        Text(
            channel?.name ?: "—",
            color = ItvColors.TextDim,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp),
        )
    }
}

/** Cápsula "CATCH-UP" no canto, sempre visível enquanto não se está em direto (na pausa do direto: quanto vai atrás). */
@Composable
internal fun CatchupPill(paused: Boolean, modifier: Modifier = Modifier, label: String = LocalStrings.current.catchupLabel) {
    Row(
        modifier
            .padding(horizontal = 48.dp, vertical = 27.dp)
            .glass(ItvShapes.Control)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (paused) ItvIcons.Pause else ItvIcons.History, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
    }
}

/** Barra do catch-up: programa, posição e as teclas (← → recuar/avançar, OK pausa, Voltar direto). */
@Composable
internal fun CatchupBar(catchup: Catchup, positionMs: Long, pendingSeekMs: Long?, paused: Boolean, speed: Float = 1f, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val shown = pendingSeekMs ?: positionMs
    Column(
        modifier
            .padding(start = 48.dp, end = 48.dp, bottom = 27.dp)
            .fillMaxWidth()
            .glass(ItvShapes.Panel)
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(ItvShapes.Small)
                    .background(LocalAccent.current.brush)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                // Uma gravação do disco usa a mesma barra, com o nome dela.
                val badge = if (catchup.recording != null) s.recordingsRecorded.uppercase(s.locale) else s.catchupLabel
                Text(badge, color = Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(catchup.title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    "${catchup.channel.name} · ${formatTime(catchup.startMs)} – ${formatTime(catchup.endMs)}",
                    color = ItvColors.TextDim,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (speed != 1f) Text(PlaybackSpeed.label(speed, s), style = MaterialTheme.typography.titleMedium.tabular, modifier = Modifier.padding(start = 12.dp))
            if (paused) Icon(ItvIcons.Pause, contentDescription = null, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(formatDuration(shown), style = MaterialTheme.typography.labelLarge.tabular, color = if (pendingSeekMs != null) LocalAccent.current.start else ItvColors.Text)
            ProgressBar((shown.toFloat() / catchup.durationMs.coerceAtLeast(1)).coerceIn(0f, 1f), Modifier.weight(1f).padding(horizontal = 14.dp))
            Text(formatDuration(catchup.durationMs), style = MaterialTheme.typography.labelLarge.tabular, color = ItvColors.TextDim)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            KeyHint("← →", s.seekMinute)
            KeyHint("OK", if (paused) s.resume else s.pause)
            KeyHint("↑ ↓", s.playbackSpeed)
            KeyHint(s.backKeyName, s.backToLive)
        }
    }
}

/**
 * Barra da pausa do direto, com o aspeto da do catch-up: quanto vai atrás do direto, o que está guardado e as
 * teclas (← → recuar/avançar, OK pausa, Voltar direto). [pendingBehindMs]: o salto por confirmar.
 */
@Composable
internal fun TimeshiftBar(channel: String, behindMs: Long, windowMs: Long, pendingBehindMs: Long?, paused: Boolean, atLive: Boolean, speed: Float = 1f, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val behind = pendingBehindMs ?: behindMs
    val live = atLive && pendingBehindMs == null
    val now = System.currentTimeMillis()
    Column(
        modifier
            .padding(start = 48.dp, end = 48.dp, bottom = 27.dp)
            .fillMaxWidth()
            .glass(ItvShapes.Panel)
            .padding(horizontal = 28.dp, vertical = 20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .clip(ItvShapes.Small)
                    .background(LocalAccent.current.brush)
                    .padding(horizontal = 10.dp, vertical = 3.dp),
            ) {
                Text(
                    if (live) s.playerLive.capitals() else "−" + formatDuration(behind),
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold).tabular,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(channel, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(s.timeshiftSaved(((windowMs + 59_999) / 60_000).toInt().coerceAtLeast(1)), color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
            }
            if (speed != 1f) Text(PlaybackSpeed.label(speed, s), style = MaterialTheme.typography.titleMedium.tabular, modifier = Modifier.padding(start = 12.dp))
            if (paused) Icon(ItvIcons.Pause, contentDescription = null, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // A hora a que passou o que se vê, e a de agora (o direto).
            Text(formatTime(now - behind), style = MaterialTheme.typography.labelLarge.tabular, color = if (pendingBehindMs != null) LocalAccent.current.start else ItvColors.Text)
            ProgressBar(
                if (windowMs <= 0) 1f else (1f - behind.toFloat() / windowMs).coerceIn(0f, 1f),
                Modifier.weight(1f).padding(horizontal = 14.dp),
            )
            Text(formatTime(now), style = MaterialTheme.typography.labelLarge.tabular, color = ItvColors.TextDim)
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            KeyHint("← →", s.timeshiftSeek)
            KeyHint("OK", if (paused) s.resume else s.pause)
            if (!live) KeyHint("↑ ↓", s.playbackSpeed)
            if (!live) KeyHint(s.backKeyName, s.backToLive)
        }
    }
}

/**
 * A velocidade no catch-up, nas gravações e atrás do direto (no direto é sempre 1×: não há mais para ler).
 * TV: ↑ ↓ na barra; telemóvel: o botão da velocidade.
 */
internal object PlaybackSpeed {
    val STEPS = listOf(1f, 1.25f, 1.5f, 2f)

    fun faster(speed: Float) = STEPS.firstOrNull { it > speed } ?: STEPS.last()

    fun slower(speed: Float) = STEPS.lastOrNull { it < speed } ?: STEPS.first()

    /** Dá a volta: 1× → 1,25× → 1,5× → 2× → 1×. */
    fun next(speed: Float) = STEPS.firstOrNull { it > speed } ?: STEPS.first()

    /** "1,25×" (com a vírgula ou o ponto da língua). */
    fun label(speed: Float, s: Strings): String = DecimalFormat("0.##", DecimalFormatSymbols(s.locale)).format(speed) + "×"
}

/** "−1:05": quanto a pausa do direto vai atrás (para a cápsula no canto). */
internal fun behindLabel(ms: Long) = "−" + formatDuration(ms)

/** Escolha do temporizador para desligar. */
@Composable
internal fun SleepPicker(current: Long?, onPick: (Int?) -> Unit, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusWithRetry(focus) }
    val now = rememberNow()
    Column(
        modifier
            .width(360.dp)
            .glass(ItvShapes.Panel)
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text(s.sleepTimer, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 12.dp, bottom = 4.dp))
        current?.let {
            Text(s.sleepRemaining(minutesLeft(it, now)), color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
        }
        val options = listOf<Int?>(null, 15, 30, 45, 60, 90, 120)
        options.forEachIndexed { i, minutes ->
            GlassRow(
                onClick = { onPick(minutes) },
                modifier = if (i == 0) Modifier.focusRequester(focus) else Modifier,
                title = minutes?.let { s.minutes(it) } ?: s.off,
            )
        }
    }
}

/** Escolha da faixa de áudio ou das legendas (no HUD). */
@Composable
internal fun TrackPicker(
    title: String,
    options: List<TrackOption>,
    onPicked: () -> Unit,
    modifier: Modifier = Modifier,
    /** Linhas por baixo das faixas (nas legendas, o atalho do aspeto: [SubtitleLookRows]). */
    footer: (@Composable () -> Unit)? = null,
) {
    val s = LocalStrings.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusWithRetry(focus) }
    val focusIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
    Column(
        modifier
            .width(420.dp)
            .glass(ItvShapes.Panel)
            .padding(horizontal = 12.dp, vertical = 16.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
        if (options.isEmpty()) {
            Text(s.noTracks, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(12.dp))
            // Sem faixas, o foco fica num botão para fechar.
            GlassRow(onClick = onPicked, modifier = Modifier.focusRequester(focus), title = s.close)
        }
        options.forEachIndexed { i, o ->
            GlassRow(
                onClick = {
                    o.select()
                    onPicked()
                },
                modifier = if (i == focusIndex) Modifier.focusRequester(focus) else Modifier,
                title = o.label,
                subtitle = o.details?.takeIf { it.isNotEmpty() },
                selected = o.selected,
                trailing = if (o.selected) {
                    { Text("✓", style = MaterialTheme.typography.titleMedium) }
                } else {
                    null
                },
            )
        }
        footer?.invoke()
    }
}

/**
 * O atalho do aspeto das legendas, por baixo das faixas: o tamanho, o estilo e o sítio, cada linha passa à opção
 * seguinte sem fechar (as mesmas definições de Definições → Legendas).
 */
@Composable
internal fun SubtitleLookRows(vm: AppViewModel, prefs: Prefs) {
    val s = LocalStrings.current
    val values = SettingValues(prefs, null)
    Spacer(Modifier.height(8.dp))
    for (setting in listOf(SettingsCatalog.SUBTITLE_SIZE, SettingsCatalog.SUBTITLE_STYLE, SettingsCatalog.SUBTITLE_POSITION)) {
        val options = setting.options(s)
        val current = options.indexOfFirst { it.first == setting.read(values) }.coerceAtLeast(0)
        GlassRow(
            onClick = { vm.saveSetting(setting, options[(current + 1) % options.size].first) },
            title = setting.title(s),
            subtitle = options[current].second,
        )
    }
}

/** Aviso 1 minuto antes de o temporizador parar a app. */
@Composable
internal fun SleepWarning(secondsLeft: Int, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    Column(
        modifier
            .widthIn(max = 620.dp)
            .glass(ItvShapes.Panel, notice = true)
            .padding(horizontal = 32.dp, vertical = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(ItvIcons.Sleep, contentDescription = null, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(14.dp))
            Text(s.sleepSoon(secondsLeft), style = MaterialTheme.typography.titleLarge.tabular)
        }
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            KeyHint("OK", s.keepWatching)
        }
    }
}

/** Um programa com lembrete vai começar. */
@Composable
internal fun ReminderCard(reminder: Reminder, switchingIn: Int?, modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val pulse by rememberInfiniteTransition(label = "bell").animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
        label = "pulse",
    )
    Column(
        modifier
            .padding(48.dp)
            .widthIn(max = 520.dp)
            .glass(ItvShapes.Panel, notice = true)
            .padding(horizontal = 28.dp, vertical = 22.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).alpha(pulse).clip(CircleShape).background(LocalAccent.current.brush),
                contentAlignment = Alignment.Center,
            ) {
                Icon(ItvIcons.Bell, contentDescription = null, modifier = Modifier.size(22.dp), tint = Color.White)
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(s.startingNow, color = ItvColors.TextDim, style = MaterialTheme.typography.labelLarge)
                Text(reminder.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${formatTime(reminder.startMs)} · ${reminder.channelName}", color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium)
            }
        }
        // A mudar sozinho: quantos segundos faltam (Voltar fica neste canal).
        if (switchingIn != null) {
            Spacer(Modifier.height(12.dp))
            Text(s.recordingSwitchingIn(switchingIn), style = MaterialTheme.typography.bodyMedium.tabular)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            KeyHint("OK", s.watch)
            KeyHint(s.backKeyName, s.dismiss)
        }
    }
}
