package cc.slokker.itv.ui.tablet

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import cc.slokker.itv.data.Channel
import cc.slokker.itv.data.moveOver
import cc.slokker.itv.ui.AppViewModel
import cc.slokker.itv.ui.mobile.MobilePlayback
import cc.slokker.itv.ui.player.engine.aspectOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.math.roundToInt

/**
 * A última imagem que se viu em cada canal, para o cartão "Continuar" (não é em direto: não gasta a ligação da lista). Fica
 * só neste tablet, na pasta que o sistema pode limpar. Os canais e os grupos com PIN nunca se guardam, nem as rádios, nem o
 * que se vê em catch-up.
 */
internal object LastPictures {
    private const val TAG = "itv"
    private const val FOLDER = "last-pictures"

    /** Só as dos últimos canais. */
    internal const val LIMIT = 12
    private const val MAX_WIDTH = 1280
    private const val QUALITY = 80

    private val changes = MutableStateFlow(0)

    /** Muda quando se guarda uma ou se apagam todas: o cartão volta a lê-la. */
    val version: StateFlow<Int> = changes.asStateFlow()

    private fun folder(context: Context) = File(context.applicationContext.cacheDir, FOLDER)

    /** O nome do ficheiro não diz a lista nem o canal. */
    internal fun fileName(playlistId: String, channelKey: String): String =
        MessageDigest.getInstance("SHA-256").digest("$playlistId|$channelKey".toByteArray()).take(12).joinToString("") { "%02x".format(it) } + ".jpg"

    /** Guarda a imagem do canal a dar, se houver uma para guardar. */
    suspend fun keep(context: Context, vm: AppViewModel, playback: MobilePlayback) {
        val playlist = vm.content.value?.playlist?.id ?: return
        val channel = vm.playing.value ?: return
        fun allowed() = vm.catchup.value == null && !playback.radio && playback.ready && playback.failure == null && playback.freeze == null &&
            !vm.isGroupLockedSetting(channel.categoryId) && !vm.isChannelLockedSetting(channel)
        if (!allowed()) return
        // Do tamanho do vídeo, com os píxeis já quadrados.
        val video = playback.player.videoSize
        val shape = video.aspectOrNull() ?: (16f / 9)
        val width = minOf(MAX_WIDTH.toFloat(), (video.height.takeIf { it > 0 } ?: 720) * shape)
        val picture = playback.view?.capture(width.roundToInt(), (width / shape).roundToInt().coerceAtLeast(2), timeoutMs = CAPTURE_MS) ?: return
        // Entretanto mudou-se de canal (ou de lista): a imagem já podia ser a do outro.
        if (vm.playing.value?.key != channel.key || vm.content.value?.playlist?.id != playlist || !allowed()) return picture.recycle()
        val saved = withContext(Dispatchers.IO) { save(folder(context), fileName(playlist, channel.key), picture) }
        if (saved) changes.update { it + 1 }
    }

    private fun save(folder: File, name: String, picture: Bitmap): Boolean = try {
        folder.mkdirs()
        // Primeiro para outro ficheiro: uma imagem a meio não se chega a ver.
        val part = File(folder, "$name.part")
        part.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
        part.moveOver(File(folder, name)).also { prune(folder) }
    } catch (e: Exception) {
        Log.w(TAG, "last picture: ${e.javaClass.simpleName} ${e.message}")
        false
    } finally {
        picture.recycle()
    }

    /** Ficam as [LIMIT] mais recentes. */
    internal fun prune(folder: File) {
        folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(LIMIT).forEach { it.delete() }
    }

    /** A última imagem de [channel], ou null. */
    suspend fun load(context: Context, playlistId: String, channel: Channel): ImageBitmap? = withContext(Dispatchers.IO) {
        // O prepareToDraw manda-a já para a GPU: no primeiro desenho, na thread de lá, prendia um frame.
        BitmapFactory.decodeFile(File(folder(context), fileName(playlistId, channel.key)).path)?.also { it.prepareToDraw() }?.asImageBitmap()
    }

    /** Terminou a sessão: vão com ela. */
    suspend fun clear(context: Context) {
        withContext(Dispatchers.IO) { folder(context).deleteRecursively() }
        changes.update { it + 1 }
    }

    private const val CAPTURE_MS = 600L
}
