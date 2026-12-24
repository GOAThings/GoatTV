package androidx.appcompat.app

import android.content.Context
import androidx.core.os.LocaleListCompat

/** A língua escolhida para a app (vazia: a do Windows), guardada no computador para o arranque seguinte. */
object AppCompatDelegate {
    private const val STORE = "language"
    private const val KEY = "tags"
    private var context: Context? = null

    @Volatile private var chosen = LocaleListCompat.getEmptyLocaleList()

    /** Ao abrir a app, antes dos textos. */
    fun load(context: Context) {
        this.context = context
        chosen = LocaleListCompat.forLanguageTags(context.getSharedPreferences(STORE, Context.MODE_PRIVATE).getString(KEY, null).orEmpty())
    }

    @JvmStatic
    fun getApplicationLocales(): LocaleListCompat = chosen

    @JvmStatic
    fun setApplicationLocales(locales: LocaleListCompat) {
        chosen = locales
        context?.getSharedPreferences(STORE, Context.MODE_PRIVATE)?.edit()?.putString(KEY, locales.toLanguageTags())?.apply()
    }
}
