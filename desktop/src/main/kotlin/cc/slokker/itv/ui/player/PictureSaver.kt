package cc.slokker.itv.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.media3.common.Player
import cc.slokker.itv.desktop.UserFolders
import cc.slokker.itv.playback.PictureName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** "Guardar imagem": a imagem do canal neste momento, sem os menus nem as legendas, em Imagens\GoatTV. */
internal object PictureSaver {
    private const val QUALITY = 92
    private const val MAX_SIDE = 3840

    @Suppress("UNUSED_PARAMETER")
    suspend fun save(context: Context, view: VideoView?, player: Player?, channel: String): Boolean {
        val video = player?.videoSize ?: return false
        if (view == null || video.width <= 0 || video.height <= 0) return false
        // Do tamanho do vídeo, com os píxeis já quadrados (um 720×576 de 16:9 fica 1024×576).
        val width = video.width * (video.pixelWidthHeightRatio.takeIf { it > 0f } ?: 1f)
        val scale = minOf(1f, MAX_SIDE / maxOf(width, video.height.toFloat()))
        val picture = view.capture((width * scale).roundToInt(), (video.height * scale).roundToInt(), timeoutMs = 2_000) ?: return false
        return withContext(Dispatchers.IO) {
            try {
                val folder = File(UserFolders.pictures, "GoatTV").apply { mkdirs() }
                File(folder, PictureName.of(channel, System.currentTimeMillis()) + ".jpg").outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, QUALITY, it) }
            } catch (e: Exception) {
                Log.w("GoatTV", "save picture: ${e.javaClass.simpleName} ${e.message}")
                false
            }
        }
    }
}
