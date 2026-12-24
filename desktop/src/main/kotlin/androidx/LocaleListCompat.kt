package androidx.core.os

import android.content.res.Configuration
import java.util.Locale

/** Línguas por ordem de preferência. */
class LocaleListCompat private constructor(internal val locales: List<Locale>) {
    val isEmpty: Boolean get() = locales.isEmpty()

    operator fun get(index: Int): Locale? = locales.getOrNull(index)

    fun size(): Int = locales.size

    fun toLanguageTags(): String = locales.joinToString(",") { it.toLanguageTag() }

    override fun equals(other: Any?): Boolean = other is LocaleListCompat && other.locales == locales

    override fun hashCode(): Int = locales.hashCode()

    companion object {
        private val EMPTY = LocaleListCompat(emptyList())

        @JvmStatic
        fun getEmptyLocaleList(): LocaleListCompat = EMPTY

        @JvmStatic
        fun forLanguageTags(tags: String): LocaleListCompat = LocaleListCompat(tags.split(',').filter { it.isNotBlank() }.map { Locale.forLanguageTag(it.trim()) })

        internal fun of(locales: List<Locale>) = LocaleListCompat(locales)
    }
}

object ConfigurationCompat {
    @JvmStatic
    fun getLocales(configuration: Configuration): LocaleListCompat = LocaleListCompat.of(configuration.locales)

    @JvmStatic
    fun setLocales(configuration: Configuration, locales: LocaleListCompat) {
        configuration.locales = locales.locales
    }
}
