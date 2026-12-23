package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesFileSerializer
import androidx.datastore.preferences.core.emptyPreferences
import cc.slokker.itv.desktop.player.GoatNative
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import kotlin.properties.ReadOnlyProperty

private val stores = ConcurrentHashMap<String, DataStore<Preferences>>()

/**
 * Os valores [name] (a sessão da conta), num ficheiro cifrado pelo Windows para este utilizador (DPAPI): noutra conta do
 * computador, ou copiado para outro, não se lê.
 */
fun preferencesDataStore(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> = ReadOnlyProperty { context, _ ->
    val file = File(context.filesDir, "$name.secret")
    stores.getOrPut(file.path) { DataStoreFactory.create(ProtectedPreferences, produceFile = { file }) }
}

private object ProtectedPreferences : Serializer<Preferences> {
    override val defaultValue: Preferences get() = emptyPreferences()

    override suspend fun readFrom(input: InputStream): Preferences {
        // Cifrado por outro utilizador ou noutro computador: é como se não houvesse nada (liga-se a conta outra vez).
        val plain = GoatNative.unprotect(input.readBytes()) ?: return emptyPreferences()
        return PreferencesFileSerializer.readFrom(plain.inputStream())
    }

    override suspend fun writeTo(t: Preferences, output: OutputStream) {
        val plain = ByteArrayOutputStream().also { PreferencesFileSerializer.writeTo(t, it) }.toByteArray()
        output.write(checkNotNull(GoatNative.protect(plain)) { "CryptProtectData" })
    }
}
