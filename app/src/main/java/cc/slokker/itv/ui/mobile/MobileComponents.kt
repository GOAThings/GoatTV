package cc.slokker.itv.ui.mobile

import androidx.activity.compose.BackHandler
import cc.slokker.itv.ui.i18n.capitals
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.layout.layout
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import cc.slokker.itv.ui.glass.ItvIcons
import cc.slokker.itv.ui.i18n.LocalStrings
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.ItvColors
import cc.slokker.itv.ui.theme.ItvFont
import cc.slokker.itv.ui.theme.LocalAccent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Constraints
import cc.slokker.itv.ui.tablet.CoversWindow
import cc.slokker.itv.ui.tablet.LocalTablet
import cc.slokker.itv.ui.tablet.SettingsPin


/** O canal está a abrir. */
@Composable
internal fun Spinner(modifier: Modifier = Modifier, color: Color = Color.White) {
    val turn by rememberInfiniteTransition(label = "spinner").animateFloat(
        0f, 360f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "turn",
    )
    Canvas(modifier.size(28.dp)) {
        val stroke = 2.dp.toPx()
        drawArc(color, turn, 270f, false, topLeft = Offset(stroke / 2, stroke / 2), size = Size(size.width - stroke, size.height - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

@Composable
internal fun ControlButton(icon: ImageVector, modifier: Modifier = Modifier.size(44.dp), tint: Color = ItvColors.Ink, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size(26.dp)) }
}

@Composable
internal fun Note(text: String) = Text(text, color = ItvColors.TextFaint, fontSize = 15.sp, modifier = Modifier.padding(16.dp))

/** Um campo de texto; [onDone]: o Enter do teclado. */
@Composable
internal fun Field(
    hint: String, value: String, modifier: Modifier = Modifier, secret: Boolean = false, keyboard: KeyboardType = KeyboardType.Text, onDone: (() -> Unit)? = null,
    onChange: (String) -> Unit,
) {
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().clip(PhoneShapes.Field).background(PhoneColors.Card),
        singleLine = true,
        textStyle = TextStyle(color = ItvColors.Text, fontSize = 16.sp, fontFamily = ItvFont),
        cursorBrush = SolidColor(ItvColors.Ink),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard, autoCorrectEnabled = false, imeAction = if (onDone == null) ImeAction.Default else ImeAction.Done),
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions { onDone() },
        decorationBox = { text ->
            // (A margem é do campo: tocar nela também o abre.)
            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                if (value.isEmpty()) Text(hint, color = ItvColors.TextFaint, fontSize = 16.sp)
                text()
            }
        },
    )
}

/** O teclado abre logo com a janela, assim que ela estiver mesmo à frente (antes disso o sistema não o mostra). */
@Composable
internal fun Modifier.focusOnOpen(): Modifier {
    val focus = remember { FocusRequester() }
    val ready = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(ready) { if (ready) runCatching { focus.requestFocus() } }
    return focusRequester(focus)
}

/** Quatro dígitos com o teclado do telefone. [check] devolve true quando o PIN serve; [rejected] diz porque não serviu. */
@Composable
internal fun PinDialog(title: String, onClose: (() -> Unit)?, rejected: () -> String = { "" }, check: (String) -> Boolean) {
    // Num tablet (e num computador), a janela das Definições.
    if (onClose != null && LocalTablet.current) return SettingsPin(title, onClose, rejected, check)
    val s = LocalStrings.current
    var pin by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<String?>(null) }
    // Fica com os toques: sem isto passavam para o que está por trás (o vídeo, uma lista). E sobe com o teclado.
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).pointerInput(Unit) { detectTapGestures { } }.imePadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(Modifier.tabletColumn(420.dp).padding(24.dp).clip(PhoneShapes.Card).background(PhoneColors.Sheet).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = ItvColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (onClose != null) ControlButton(ItvIcons.Close, onClick = onClose)
            }
            // (A dica da TV fala das teclas do comando.)
            Field("PIN", pin, Modifier.focusOnOpen(), secret = true, keyboard = KeyboardType.NumberPassword) { v ->
                pin = v.filter(Char::isDigit).take(4)
                wrong = null
                if (pin.length == 4 && !check(pin)) {
                    wrong = rejected().ifEmpty { s.wrongPin }
                    pin = ""
                }
            }
            wrong?.let { Text(it, color = ItvColors.Error, fontSize = 14.sp) }
        }
    }
}


@Composable
internal fun Section(title: String?, rows: @Composable () -> Unit) {
    Column {
        if (title != null) {
            Text(title.capitals(), color = ItvColors.TextFaint, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.6.sp, modifier = Modifier.padding(start = 20.dp, bottom = 8.dp))
        }
        // Num cartão, como nas Definições da TV.
        Column(Modifier.padding(horizontal = 12.dp).fillMaxWidth().clip(PhoneShapes.Section).background(PhoneColors.Section).withoutLastLine()) { rows() }
    }
}

/** Cada linha acaba num traço; o da última fica de fora do cartão, da folha ou da janela. */
internal fun Modifier.withoutLastLine() = clipToBounds().layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    layout(placeable.width, placeable.height - 0.5.dp.roundToPx()) { placeable.place(0, 0) }
}

/** Uma folha em baixo, por cima de tudo, com o título e as linhas; tocar fora dela fecha-a. */
@Composable
internal fun PhoneSheet(title: String, onClose: () -> Unit, modifier: Modifier = Modifier, rows: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onClose)
    CoversWindow()
    Box(modifier.fillMaxSize().background(PhoneColors.Scrim).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)) {
        Column(
            Modifier.align(Alignment.BottomCenter).tabletColumn().fillMaxWidth()
                .clip(LocalCorners.current.sheet).background(PhoneColors.Sheet)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 12.dp),
        ) {
            Text(
                title, color = ItvColors.Text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            Column(Modifier.withoutLastLine()) { rows() }
        }
    }
}

/** O título grande no topo de uma página que se abre pelo menu. */
@Composable
internal fun PageTitle(title: String, modifier: Modifier = Modifier) = Text(
    title, color = ItvColors.Text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
    modifier = modifier.padding(start = 18.dp, end = 18.dp, top = 6.dp),
)

/** O topo de uma página: voltar atrás e o título. */
@Composable
internal fun PageHeader(title: String, back: String, onBack: () -> Unit) {
    val accent = LocalAccent.current.start
    Box(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(Modifier.align(Alignment.CenterStart).clip(PhoneShapes.List).clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ItvIcons.Back, null, tint = accent, modifier = Modifier.size(24.dp))
            Text(back, color = accent, fontSize = 16.sp)
        }
        Text(title, color = ItvColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
internal fun MenuRow(title: String, value: String?, icon: ImageVector? = null, chevron: Boolean = false, checked: Boolean = false, subtitle: String? = null, onClick: () -> Unit) {
    val accent = LocalAccent.current.start
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(ItvColors.Ink.copy(alpha = 0.07f)), contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = ItvColors.TextDim, modifier = Modifier.size(19.dp))
                }
                Spacer(Modifier.width(14.dp))
            }
            TitleAndValue(Modifier.weight(1f)) {
                Column {
                    Text(title, color = ItvColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    // Uma linha mais pequena por baixo (ex.: quantos canais a lista de reserva tem).
                    if (subtitle != null) Text(subtitle, color = ItvColors.TextFaint, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (value != null) Text(value, color = ItvColors.TextFaint, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (checked) Icon(ItvIcons.Check, null, tint = accent, modifier = Modifier.size(22.dp))
            if (chevron) Icon(ItvIcons.Chevron, null, tint = ItvColors.TextFaint.copy(alpha = 0.42f), modifier = Modifier.size(22.dp))
        }
        Box(Modifier.padding(start = if (icon != null) 64.dp else 16.dp).fillMaxWidth().height(0.5.dp).background(PhoneColors.RowLine))
    }
}

/** O título à esquerda e o valor à direita. O título manda: o valor tem 140 dp, ou tudo o que ele deixar livre. */
@Composable
private fun TitleAndValue(modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { parts, constraints ->
    val gap = 8.dp.roundToPx()
    val room = constraints.maxWidth
    val value = parts.getOrNull(1)?.let { it.measure(Constraints(maxWidth = maxOf(room - gap - parts[0].maxIntrinsicWidth(Constraints.Infinity), 140.dp.roundToPx()).coerceAtMost(room))) }
    val title = parts[0].measure(Constraints(maxWidth = (room - if (value == null) 0 else value.width + gap).coerceAtLeast(0)))
    val height = maxOf(title.height, value?.height ?: 0)
    layout(room, height) {
        title.placeRelative(0, (height - title.height) / 2)
        value?.placeRelative(room - value.width, (height - value.height) / 2)
    }
}

@Composable
internal fun ToggleRow(title: String, on: Boolean, subtitle: String? = null, onChange: (Boolean) -> Unit) {
    val accent = LocalAccent.current
    Column(Modifier.fillMaxWidth().clickable { onChange(!on) }) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = ItvColors.Text, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle != null) Text(subtitle, color = ItvColors.TextFaint, fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(44.dp, 26.dp).clip(CircleShape).then(if (on) Modifier.background(accent.brush) else Modifier.background(ItvColors.Ink.copy(alpha = 0.18f))).padding(3.dp),
                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
            ) { Box(Modifier.size(20.dp).clip(CircleShape).background(if (on) ItvColors.OnAccent else Color.White)) }
        }
        Box(Modifier.padding(start = 16.dp).fillMaxWidth().height(0.5.dp).background(PhoneColors.RowLine))
    }
}
