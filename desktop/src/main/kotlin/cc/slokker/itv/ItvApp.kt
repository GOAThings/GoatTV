package cc.slokker.itv

import android.app.Application
import android.content.res.Configuration
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import cc.slokker.itv.data.BugReport
import cc.slokker.itv.data.Journal
import cc.slokker.itv.desktop.Crashes
import cc.slokker.itv.desktop.SmoothDecoder
import cc.slokker.itv.ui.i18n.I18n
import cc.slokker.itv.ui.i18n.Strings
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import okio.Path.Companion.toOkioPath
import java.io.File

/** A app no Windows, com tudo o que guarda em [folder]. */
class ItvApp(folder: File, configuration: Configuration) : Application(folder, configuration) {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        AppCompatDelegate.load(this)
        Crashes.find(this)
        BugReport.installCrashHandler(this)
        BugReport.ownLog = Log::recent
        Journal.init(this)
        I18n.s = Strings.of(this)
        container = AppContainer(this).also { it.opensEarly = true }
        // Os logos vêm dos servidores IPTV: o mesmo cliente (e User-Agent) das listas.
        SingletonImageLoader.setSafe { context ->
            ImageLoader.Builder(context)
                .components {
                    add(SmoothDecoder.Factory())
                    add(OkHttpNetworkFetcherFactory(callFactory = { container.iptvHttp }))
                }
                // Por defeito era um quarto do que o Java pode ocupar: com muitos logos e imagens a app não parava de crescer.
                .memoryCache { MemoryCache.Builder().maxSizeBytes(64L * 1024 * 1024).build() }
                .diskCache { DiskCache.Builder().directory(File(cacheDir, "logos").toOkioPath()).maxSizeBytes(200L * 1024 * 1024).build() }
                .build()
        }
    }
}
