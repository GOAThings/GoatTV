package cc.slokker.itv.desktop.account

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.awt.image.BufferedImage
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Ligar este PC à conta GOAT por código, como nas TVs: a app pede um código, a pessoa confirma-o no site, e a app pergunta
 * de poucos em poucos segundos se já está. Quando o código acaba, pede outro.
 */
@Stable
class SignIn(private val server: String = "https://thegoat.systems/") {
    var code by mutableStateOf<String?>(null)
        private set
    var qr by mutableStateOf<ImageBitmap?>(null)
        private set

    /** O endereço a escrever noutro aparelho, e o que já leva o código. */
    var address by mutableStateOf("")
        private set
    var approveUrl by mutableStateOf("")
        private set
    var expiresAt by mutableLongStateOf(0L)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    private val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

    private fun post(path: String, body: JsonObject): Pair<Int, JsonObject?> {
        val answer = http.send(
            HttpRequest.newBuilder(URI(server + path)).timeout(Duration.ofSeconds(30)).header("Content-Type", "application/json")
                .header("X-Goat-Client", "goattv/$VERSION (windows)").POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(),
            HttpResponse.BodyHandlers.ofString(),
        )
        return answer.statusCode() to runCatching { Json.parseToJsonElement(answer.body()).jsonObject }.getOrNull()
    }

    /** Corre até a pessoa aprovar. */
    suspend fun run(): AccountSession.Session = withContext(Dispatchers.IO) {
        while (true) {
            val (status, start) = try {
                post("api/devices/start", buildJsonObject { put("app", "goattv"); put("device_name", "Windows PC") })
            } catch (_: IOException) {
                error = "No internet connection. Retrying…"
                delay(5_000)
                continue
            }
            val secret = start?.text("device_secret")
            val shown = start?.text("code")
            val url = start?.text("verification_url")
            if (status !in 200..299 || secret == null || shown == null || url == null) {
                error = "The server replied $status. Retrying…"
                delay(if (status == 429) 30_000 else 10_000)
                continue
            }
            error = null
            code = shown
            address = url.removePrefix("https://").removePrefix("http://")
            approveUrl = (start.text("verification_url_complete") ?: url).let { if ("://" in it) it else "https://$it" }
            qr = qrImage(approveUrl)
            expiresAt = System.currentTimeMillis() + (start.text("expires_in")?.toLongOrNull() ?: 600) * 1000
            println("SIGN-IN code $shown at $approveUrl, valid until ${java.time.LocalTime.now().plusSeconds((expiresAt - System.currentTimeMillis()) / 1000).withNano(0)}")
            System.out.flush()
            var interval = (start.text("interval")?.toLongOrNull() ?: 5).coerceAtLeast(2) * 1000
            while (System.currentTimeMillis() < expiresAt) {
                delay(interval)
                val (now, body) = try {
                    post("api/devices/poll", buildJsonObject { put("device_secret", secret) })
                } catch (_: IOException) {
                    continue
                }
                if (now == 200 && body?.text("status") == "approved") {
                    val token = body.text("token") ?: continue
                    val user = body["user"] as? JsonObject
                    val device = body["device"] as? JsonObject
                    return@withContext AccountSession.Session(token, user?.text("id").orEmpty(), user?.text("email"), device?.text("id").orEmpty())
                }
                if (now == 404 || now == 410) break
                if (now == 429) interval += 5_000
            }
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }

    private fun qrImage(text: String, size: Int = 512): ImageBitmap {
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 1))
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until size) for (x in 0 until size) image.setRGB(x, y, if (matrix[x, y]) 0x000000 else 0xFFFFFF)
        return image.toComposeImageBitmap()
    }

    private companion object {
        const val VERSION = "0.32.0"
    }
}
