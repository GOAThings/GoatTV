package cc.slokker.itv

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Para o GoatLauncher da mesma TV responder ao GoatRemote fora de casa (pela conta): o que está a dar, os canais e
 * trocar de canal. A porta 6471 não serve (só aceita telemóveis da rede de casa, nunca a própria TV); isto só o abre
 * quem tiver a permissão LAUNCHER_BRIDGE, que é de assinatura: só as apps assinadas com a mesma chave.
 *
 * `call(método, arg)` devolve um Bundle com "json" (texto) ou "error" (no_list, no_channel, not_in_front, busy).
 */
class LauncherBridge : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        val result = runBlocking {
            withTimeoutOrNull(TIMEOUT_MS) {
                when (method) {
                    STATUS -> status()
                    CHANNELS -> channels()
                    PLAY -> play(arg)
                    else -> error("unknown")
                }
            }
        }
        return result ?: error("busy")
    }

    private suspend fun status(): Bundle = withContext(Dispatchers.Main.immediate) {
        val vm = PhoneChannels.current() ?: return@withContext error("no_list")
        val (channel, programme) = vm.launcherStatus() ?: return@withContext error("no_list")
        json(JSONObject().put("channel", channel).apply { programme?.let { put("programme", it) } }.toString())
    }

    private suspend fun channels(): Bundle {
        val list = withContext(Dispatchers.Main.immediate) { PhoneChannels.current()?.phoneChannelList() } ?: return error("no_list")
        return json(String(withContext(Dispatchers.Default) { list.json(MAX_CHANNEL_BYTES) }, Charsets.UTF_8))
    }

    private suspend fun play(key: String?): Bundle = withContext(Dispatchers.Main.immediate) {
        val vm = PhoneChannels.current()
        val channel = key?.let { vm?.phoneChannel(it) }
        when {
            vm == null || !vm.phoneReady() -> error("no_list")
            channel == null -> error("no_channel")
            // Como no /play: só com a GoatTV à frente (o GoatLauncher abre-a primeiro e tenta outra vez).
            !PhoneChannels.resumed -> error("not_in_front")
            else -> {
                vm.playFromPhone(channel)
                json("{\"ok\":true}")
            }
        }
    }

    private fun json(text: String) = Bundle().apply { putString("json", text) }

    private fun error(reason: String) = Bundle().apply { putString("error", reason) }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0

    companion object {
        const val STATUS = "status"
        const val CHANNELS = "channels"
        const val PLAY = "play"
        private const val TIMEOUT_MS = 8_000L
        /** A resposta do GoatLauncher ao servidor vai até 256 KB. */
        private const val MAX_CHANNEL_BYTES = 240 * 1024
    }
}
