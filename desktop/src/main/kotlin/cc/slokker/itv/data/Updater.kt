package cc.slokker.itv.data

import android.content.Context
import cc.slokker.itv.BuildConfig
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

/** Uma versão publicada da app. */
class AppRelease(val version: String, val notes: String, val apkUrl: String, val size: Long)

/** As atualizações no Windows: as mesmas releases do GitHub, com o instalador (.msi) no lugar do APK. */
class Updater(private val context: Context, private val http: OkHttpClient, private val gson: Gson) {
    private val failures = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val installFailures: SharedFlow<String> = failures

    /** Só a app instalada se atualiza (a de testes corre de uma pasta). */
    val enabled: Boolean = !BuildConfig.DEBUG
    val currentVersion: String = BuildConfig.VERSION_NAME

    suspend fun latest(): AppRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://api.github.com/repos/$RELEASES_REPO/releases/latest").header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { res ->
            if (res.code == 404) return@withContext null
            if (!res.isSuccessful) throw IOException("GitHub HTTP ${res.code}")
            val release = gson.fromJson(res.body.charStream(), GithubRelease::class.java) ?: return@withContext null
            val installer = release.assets.orEmpty().firstOrNull { it.name?.endsWith(".msi") == true } ?: return@withContext null
            AppRelease(release.tag?.removePrefix("v")?.trim().orEmpty(), release.body.orEmpty().trim(), installer.url ?: return@withContext null, installer.size ?: 0)
        }
    }

    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val file = File(folder, "GoatTV-${release.version}.msi")
        http.newCall(Request.Builder().url(release.apkUrl).build()).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code}")
            val total = res.body.contentLength().takeIf { it > 0 } ?: release.size
            res.body.byteStream().use { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        file
    }

    fun canInstall(): Boolean = true

    fun openInstallPermission() {}

    /** Abre o instalador, que fecha a app e a troca pela nova. */
    suspend fun install(installer: File) {
        withContext(Dispatchers.IO) { ProcessBuilder("msiexec", "/i", installer.absolutePath).start() }
    }

    private class GithubRelease(@SerializedName("tag_name") val tag: String?, val body: String?, val assets: List<GithubAsset>?)

    private class GithubAsset(val name: String?, val size: Long?, @SerializedName("browser_download_url") val url: String?)

    companion object {
        const val RELEASES_REPO = "GOAThings/GoatTV"

        fun isNewer(remote: String, current: String): Boolean = Versions.isNewer(remote, current)
    }
}
