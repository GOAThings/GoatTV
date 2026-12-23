package cc.slokker.itv.desktop.account

import cc.slokker.itv.desktop.player.GoatNative
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.File
import java.util.Base64

/** A pasta da app neste PC (-Dgoat.data para os testes). */
object AppFolder {
    val dir: File = File(System.getProperty("goat.data") ?: "${System.getenv("LOCALAPPDATA")}/GoatTV").also { it.mkdirs() }
}

/**
 * A sessão deste PC na conta GOAT: só o token do dispositivo (nunca a password). O token fica cifrado pelo Windows para
 * este utilizador do PC (ver native, CryptProtectData): copiado para outro lado, não serve.
 */
class AccountSession(private val file: File = File(AppFolder.dir, "session.json")) {
    data class Session(val token: String, val userId: String, val email: String?, val deviceId: String)

    fun load(): Session? = runCatching {
        val o = Json.parseToJsonElement(file.readText()).jsonObject
        val token = GoatNative.unprotect(Base64.getDecoder().decode(o.text("token") ?: return null)) ?: return null
        Session(token.decodeToString(), o.text("user") ?: return null, o.text("email"), o.text("device") ?: return null)
    }.getOrNull()

    fun save(s: Session) {
        val token = GoatNative.protect(s.token.encodeToByteArray()) ?: error("Windows could not encrypt the session")
        file.writeText(buildJsonObject {
            put("token", Base64.getEncoder().encodeToString(token))
            put("user", s.userId)
            s.email?.let { put("email", it) }
            put("device", s.deviceId)
        }.toString())
    }

    fun clear() {
        file.delete()
    }
}

internal fun JsonObject.text(key: String): String? = this[key]?.takeIf { it !is JsonObject }?.jsonPrimitive?.contentOrNull
