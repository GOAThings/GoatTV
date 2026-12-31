package cc.slokker.itv.data

import cc.slokker.itv.data.stalker.StalkerChannels
import cc.slokker.itv.data.stalker.StalkerPage
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.plus
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.posix.memcpy

/** A lista de um portal para o Swift: a resposta passa a ponte aos bocados, nunca inteira. */
object AppleStalker {
    /** Junta a [into] os canais da resposta [data] (se for grande, um ficheiro: só se leem as páginas de cada bocado). */
    @OptIn(ExperimentalForeignApi::class)
    @Throws(BadJson::class)
    fun read(into: StalkerChannels, data: NSData, endpoint: String): StalkerPage {
        val size = data.length.toLong()
        var at = 0L
        val chars = Utf8Chars { buf ->
            val n = minOf(buf.size.toLong(), size - at).toInt()
            if (n > 0) buf.usePinned { memcpy(it.addressOf(0), data.bytes!!.reinterpret<ByteVar>() + at, n.toULong()) }
            at += n
            if (n > 0) n else -1
        }
        return into.read(chars::read, endpoint)
    }
}
