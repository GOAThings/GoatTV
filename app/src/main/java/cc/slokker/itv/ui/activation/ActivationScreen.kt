package cc.slokker.itv.ui.activation

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.activity.compose.BackHandler
import cc.slokker.itv.ui.glass.GlassButton
import cc.slokker.itv.ui.theme.ItvShapes
import androidx.compose.ui.platform.LocalContext
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.i18n.LocalStrings
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.ui.text.font.FontWeight
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import cc.slokker.itv.data.api.BackendApi
import cc.slokker.itv.data.api.BACKEND_APP
import cc.slokker.itv.data.api.BackendDevice
import cc.slokker.itv.data.api.BackendUser
import cc.slokker.itv.data.api.DevicePollRequest
import cc.slokker.itv.data.api.DeviceStartRequest
import cc.slokker.itv.ui.common.Logo
import cc.slokker.itv.ui.glass.AuroraBackground
import cc.slokker.itv.ui.glass.glass
import cc.slokker.itv.ui.tablet.tabletColumn
import cc.slokker.itv.ui.theme.ItvColors
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.io.IOException
import cc.slokker.itv.ui.theme.tabular
import androidx.tv.material3.LocalTextStyle
import cc.slokker.itv.ui.theme.LocalAccent

@Stable
private class ActivationState {
    var code by mutableStateOf<String?>(null)
    var qr by mutableStateOf<ImageBitmap?>(null)
    /** O endereço vem do servidor (ex.: thegoat.systems/ativar); vazio até chegar. */
    var verificationUrl by mutableStateOf("")
    /** O endereço a abrir no telemóvel (com o código, se o servidor o der). */
    var approveUrl by mutableStateOf("")
    var expiresAt by mutableLongStateOf(0L)
    var error by mutableStateOf<String?>(null)
}

/**
 * Ativação por código: a TV mostra um código e um QR; a pessoa confirma-o no telemóvel em /ativar.
 * O polling vive enquanto este ecrã estiver visível. [onBack] (o botão e Voltar) sai sem ativar:
 * [backLabel] é "Usar sem conta" na primeira vez, ou "Voltar" quando já há listas nesta TV.
 */
@Composable
fun ActivationScreen(
    api: BackendApi,
    backLabel: String,
    onBack: () -> Unit,
    onApproved: (token: String, user: BackendUser?, device: BackendDevice?) -> Unit,
    /** Telemóvel: em coluna, sem QR (é este o aparelho que lê), e tocar no endereço abre-o já. */
    phone: Boolean = false,
) {
    val state = remember { ActivationState() }
    val context = LocalContext.current
    BackHandler(onBack = onBack)

    LaunchedEffect(Unit) {
        runActivation(api, state, deviceName(context), onApproved)
    }

    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1_000)
        }
    }

    val s = LocalStrings.current
    if (phone) {
        val clipboard = LocalClipboardManager.current
        var copied by remember(state.code) { mutableStateOf(false) }
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().tabletColumn(480.dp).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            Logo(size = 28)
            Spacer(Modifier.height(28.dp))
            Text(s.connectAccountTitle, color = ItvColors.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(s.connectAccountBody, color = ItvColors.TextDim, fontSize = 15.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(ItvColors.Ink.copy(alpha = 0.08f))
                    .clickable(enabled = state.code != null) {
                        state.code?.let { clipboard.setText(AnnotatedString(it)) }
                        copied = true
                    }
                    .padding(vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    state.code ?: "· · ·", maxLines = 1,
                    style = TextStyle(brush = LocalAccent.current.brush, fontSize = 42.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                )
                Spacer(Modifier.height(8.dp))
                Text(if (copied) "✓ ${s.copied}" else s.copyCode, color = ItvColors.TextFaint, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
            val error = state.error
            when {
                error != null -> Text(error, color = ItvColors.Error, fontSize = 13.sp, textAlign = TextAlign.Center)
                state.code != null -> {
                    val remaining = ((state.expiresAt - now) / 1000).coerceAtLeast(0)
                    Text(s.activateExpires(remaining / 60, remaining % 60), color = ItvColors.TextFaint, fontSize = 13.sp, textAlign = TextAlign.Center, style = LocalTextStyle.current.tabular)
                }
                else -> Text(s.activateRequesting, color = ItvColors.TextFaint, fontSize = 13.sp, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(24.dp))
            if (state.verificationUrl.isNotEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(LocalAccent.current.brush)
                        .clickable {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(state.approveUrl))) }
                        }
                        .padding(vertical = 15.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(s.signInToApprove, color = ItvColors.OnAccent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(4.dp))
                // A página de aprovar também cria a conta (com signup=1 abre já nesse separador).
                Text(
                    s.createAccount, color = ItvColors.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(signupUrl(state.approveUrl)))) } }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
                Text(state.verificationUrl, color = ItvColors.TextFaint, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                backLabel, color = ItvColors.TextDim, fontSize = 15.sp,
                modifier = Modifier.clickable(onClick = onBack).padding(top = 12.dp, bottom = 4.dp, start = 12.dp, end = 12.dp),
            )
        }
        return
    }
    // As medidas são as que cabem em 540 dp de altura com os textos em duas linhas: a mais, o botão saía do ecrã e o quadrado
    // do QR encolhia. O mesmo ecrã da Apple TV (ActivationView.swift), com metade dos números.
    AuroraBackground {
        Row(
            Modifier
                .align(Alignment.Center)
                .glass(ItvShapes.Side.Panel)
                .padding(32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(50.dp),
        ) {
            Column(Modifier.width(440.dp)) {
                Logo(size = 28)
                Spacer(Modifier.height(10.dp))
                Text(s.activateTitle, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(16.dp))
                Text(s.activateGoTo, color = ItvColors.TextDim, style = MaterialTheme.typography.titleMedium)
                Text(state.verificationUrl, color = ItvColors.Sky, style = MaterialTheme.typography.headlineSmall, maxLines = 1)
                Spacer(Modifier.height(12.dp))
                Text(s.activateEnterCode, color = ItvColors.TextDim, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = state.code ?: "· · ·",
                    style = MaterialTheme.typography.displayLarge.copy(fontSize = 64.sp, lineHeight = 74.sp, letterSpacing = 5.sp, textDirection = TextDirection.Ltr),
                    maxLines = 1,
                )
                Spacer(Modifier.height(6.dp))
                val remaining = ((state.expiresAt - now) / 1000).coerceAtLeast(0)
                val error = state.error
                when {
                    error != null -> Text(error, color = ItvColors.Error, style = MaterialTheme.typography.bodyLarge)
                    state.code != null -> Text(
                        s.activateExpires(remaining / 60, remaining % 60),
                        color = ItvColors.TextFaint,
                        style = MaterialTheme.typography.bodyLarge.tabular,
                    )
                    else -> Text(s.activateRequesting, color = ItvColors.TextFaint, style = MaterialTheme.typography.bodyLarge)
                }
                Spacer(Modifier.height(16.dp))
                GlassButton(backLabel, onBack)
            }
            Column(Modifier.width(240.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .size(240.dp)
                        .clip(ItvShapes.Side.Panel)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    state.qr?.let { Image(it, contentDescription = s.activateQrDescription, Modifier.size(208.dp)) }
                }
                Spacer(Modifier.height(12.dp))
                Text(s.activateQr, color = ItvColors.TextDim, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text(s.activateNoAccount, color = ItvColors.TextFaint, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A página de aprovar a abrir já no separador "Criar conta" (o site ignora o parâmetro se não o conhecer). */
internal fun signupUrl(approveUrl: String): String =
    approveUrl + (if ("?" in approveUrl) "&" else "?") + "signup=1"

private suspend fun runActivation(
    api: BackendApi,
    state: ActivationState,
    deviceName: String,
    onApproved: (String, BackendUser?, BackendDevice?) -> Unit,
) {
    while (true) {
        val start = try {
            api.deviceStart(DeviceStartRequest(BACKEND_APP, deviceName))
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            state.error = I18n.s.activateServerError(e.code())
            delay(if (e.code() == 429) 30_000 else 10_000)
            continue
        } catch (e: IOException) {
            state.error = I18n.s.activateOffline
            delay(5_000)
            continue
        }
        val secret = start.deviceSecret
        val code = start.code
        val url = start.verificationUrl
        if (secret == null || code == null || url == null) {
            state.error = I18n.s.activateBadResponse
            delay(10_000)
            continue
        }

        state.error = null
        state.code = code
        state.verificationUrl = url.removePrefix("https://").removePrefix("http://")
        state.approveUrl = (start.verificationUrlComplete ?: url).let { if ("://" in it) it else "https://$it" }
        state.qr = qrBitmap(start.verificationUrlComplete ?: url)
        state.expiresAt = System.currentTimeMillis() + (start.expiresIn ?: 600) * 1000L
        var interval = (start.interval ?: 5).coerceAtLeast(2) * 1000L

        // Pergunta a cada `interval` segundos até aprovar ou expirar; ao expirar, pede código novo.
        poll@ while (System.currentTimeMillis() < state.expiresAt) {
            delay(interval)
            val res = try {
                api.devicePoll(DevicePollRequest(secret))
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                continue
            }
            when (res.code()) {
                200 -> {
                    val body = res.body()
                    if (body?.status == "approved" && body.token != null) {
                        onApproved(body.token, body.user, body.device)
                        return
                    }
                }
                202 -> Unit
                404, 410 -> break@poll
                429 -> interval += 5_000
            }
        }
    }
}

private fun qrBitmap(text: String, size: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(size * size) { i ->
        if (matrix[i % size, i / size]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
    }
    return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** O nome desta TV na conta: o que se deu à box no Android (ex.: "Sala"), senão o modelo. */
private fun deviceName(context: android.content.Context): String {
    val named = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N_MR1) {
        android.provider.Settings.Global.getString(context.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
    } else {
        null
    }
    return named?.takeIf { it.isNotBlank() } ?: Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android TV"
}
