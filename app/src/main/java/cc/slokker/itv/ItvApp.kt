package cc.slokker.itv

import cc.slokker.itv.ui.i18n.Strings
import cc.slokker.itv.ui.i18n.I18n
import android.app.Application
import android.content.pm.PackageManager
import cc.slokker.itv.data.BugReport
import cc.slokker.itv.data.Journal
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory

class ItvApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        BugReport.installCrashHandler(this)
        Journal.init(this)
        // O som em bruto que este aparelho não aguentou (uma versão nova volta a tentar).
        cc.slokker.itv.ui.player.goatcore.PassthroughGuard.init(
            filesDir,
            runCatching { androidx.core.content.pm.PackageInfoCompat.getLongVersionCode(packageManager.getPackageInfo(packageName, 0)) }.getOrDefault(0L),
        )
        // Uma saída direta de cada vez, e nunca com o HDMI a mudar (o Auto frame rate).
        cc.slokker.itv.ui.player.goatcore.DirectOutput.init(this)
        I18n.s = Strings.of(this)
        container = AppContainer(this)
        // Os canais para o GoatRemote na rede de casa: só nas TVs, num telemóvel não se abre porta nenhuma.
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) PhoneChannels(container, this).start()
    }

    // Os logos vêm dos servidores IPTV: usar o mesmo cliente (e User-Agent) das listas.
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.iptvHttp })) }
            .build()
}
