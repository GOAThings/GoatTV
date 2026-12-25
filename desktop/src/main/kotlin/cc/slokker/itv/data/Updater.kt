package cc.slokker.itv.data

import android.content.Context
import cc.slokker.itv.BuildConfig
import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import kotlin.system.exitProcess

/** Uma versão publicada da app. */
class AppRelease(val version: String, val notes: String, val apkUrl: String, val size: Long, internal val sha256: String? = null)

/** As atualizações no Windows: as mesmas releases do GitHub, com o instalador (GoatTV-Setup-X.exe, ver desktop/installer) no lugar do APK. */
class Updater(private val context: Context, private val http: OkHttpClient, private val gson: Gson) {
    private val failures = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val installFailures: SharedFlow<String> = failures

    /** Só a app instalada se atualiza (a de testes corre de uma pasta). */
    val enabled: Boolean = !BuildConfig.DEBUG
    val currentVersion: String = BuildConfig.VERSION_NAME

    /** De onde se sabe das versões novas; no ensaio do instalador (ver .github/workflows/windows-installer.yml), de um servidor ao lado. */
    private val source = System.getProperty("goat.releases")?.takeIf { System.getProperty("goat.practice") != null } ?: "https://api.github.com/repos/$RELEASES_REPO/releases/latest"

    suspend fun latest(): AppRelease? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(source).header("Accept", "application/vnd.github+json").build()
        http.newCall(request).execute().use { res ->
            if (res.code == 404) return@withContext null
            if (!res.isSuccessful) throw IOException("GitHub HTTP ${res.code}")
            val release = gson.fromJson(res.body.charStream(), GithubRelease::class.java) ?: return@withContext null
            val installer = release.assets.orEmpty().firstOrNull { it.name?.endsWith(".exe") == true } ?: return@withContext null
            AppRelease(release.tag?.removePrefix("v")?.trim().orEmpty(), release.body.orEmpty().trim(), installer.url ?: return@withContext null, installer.size ?: 0, installer.digest?.takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        }
    }

    suspend fun download(release: AppRelease, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "updates").apply { mkdirs() }
        folder.listFiles()?.forEach { it.delete() }
        val file = File(folder, "GoatTV-Setup-${release.version}.exe")
        val sum = MessageDigest.getInstance("SHA-256")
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
                        sum.update(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        val got = sum.digest().joinToString("") { "%02x".format(it) }
        if (release.sha256 != null && !got.equals(release.sha256, ignoreCase = true)) {
            file.delete()
            throw IOException("The download is not the published file")
        }
        file
    }

    fun canInstall(): Boolean = true

    fun openInstallPermission() {}

    /** Abre o instalador, que só mostra por onde vai, e a app fecha-se: no fim é ele que abre a nova. */
    suspend fun install(installer: File) {
        withContext(Dispatchers.IO) { ProcessBuilder(installer.absolutePath, "/SILENT", "/SUPPRESSMSGBOXES").start() }
        delay(800)
        exitProcess(0)
    }

    private class GithubRelease(@SerializedName("tag_name") val tag: String?, val body: String?, val assets: List<GithubAsset>?)

    private class GithubAsset(val name: String?, val size: Long?, val digest: String?, @SerializedName("browser_download_url") val url: String?)

    companion object {
        const val RELEASES_REPO = "GOAThings/GoatTV"

        fun isNewer(remote: String, current: String): Boolean = Versions.isNewer(remote, current)
    }
}
