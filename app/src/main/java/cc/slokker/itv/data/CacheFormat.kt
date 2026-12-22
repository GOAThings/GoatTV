package cc.slokker.itv.data

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/**
 * O formato dos ficheiros grandes da cache (os canais de uma lista e os guias): números e textos seguidos, com os textos
 * que se repetem escritos uma vez só. O JSON destes ficheiros levava segundos a ler em cada arranque numa lista de dezenas
 * de milhares de canais, e enchia a memória de objetos que o GC tinha de limpar com o canal a começar.
 *
 * No início, sem compressão, ficam a marca, a versão e a hora ([fetchedAt]): assim muda-se a hora sem reescrever o resto.
 */
internal object CacheFormat {
    private val MARK = byteArrayOf('G'.code.toByte(), 'T'.code.toByte(), 'V'.code.toByte(), 1)
    private const val HEADER = 12

    fun write(file: File, fetchedAt: Long, body: (CacheOut) -> Unit) {
        file.outputStream().use { raw ->
            raw.write(MARK)
            for (i in 7 downTo 0) raw.write((fetchedAt ushr (8 * i)).toInt() and 0xFF)
            val deflater = Deflater(Deflater.BEST_SPEED)
            try {
                DeflaterOutputStream(raw, deflater, 64 * 1024).use { out -> CacheOut(out).also(body).flush() }
            } finally {
                deflater.end()
            }
        }
    }

    /** null se o ficheiro não é deste formato (ou desta versão), ou está estragado. */
    fun <T> read(file: File, body: (fetchedAt: Long, CacheIn) -> T?): T? = try {
        file.inputStream().use { raw ->
            val header = ByteArray(HEADER)
            var n = 0
            while (n < HEADER) n += raw.read(header, n, HEADER - n).also { if (it < 0) throw EOFException() }
            if (!MARK.indices.all { header[it] == MARK[it] }) return null
            var at = 0L
            for (i in 4 until HEADER) at = (at shl 8) or (header[i].toLong() and 0xFF)
            body(at, CacheIn(InflaterInputStream(raw, java.util.zip.Inflater(), 64 * 1024)))
        }
    } catch (e: IOException) {
        null
    } catch (e: RuntimeException) {
        // Um ficheiro estragado dá tamanhos e posições sem sentido.
        null
    }

    /** Muda só a hora; false se o ficheiro não é deste formato. */
    fun touch(file: File, fetchedAt: Long): Boolean = try {
        file.length() > HEADER && RandomAccessFile(file, "rw").use { f ->
            val mark = ByteArray(MARK.size)
            f.readFully(mark)
            if (!mark.contentEquals(MARK)) return false
            f.writeLong(fetchedAt)
            true
        }
    } catch (e: IOException) {
        false
    }
}

/** Escreve números (os pequenos em menos bytes) e textos. */
internal class CacheOut(private val out: OutputStream) {
    private val buf = ByteArray(32 * 1024)
    private var n = 0
    private val words = HashMap<String, Int>()

    fun byte(v: Int) {
        if (n == buf.size) flush()
        buf[n++] = v.toByte()
    }

    fun number(v: Long) {
        var x = v
        while (x and 0x7FL.inv() != 0L) {
            byte(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
        byte(x.toInt())
    }

    fun number(v: Int) = number(v.toLong() and 0xFFFFFFFFL)

    /** Um número que pode ser negativo. */
    fun signed(v: Long) = number((v shl 1) xor (v shr 63))

    fun bytes(b: ByteArray, from: Int = 0, count: Int = b.size) {
        flush()
        out.write(b, from, count)
    }

    /** null escreve-se 0; o resto, o tamanho mais um e o UTF-8. */
    fun text(s: String?) {
        if (s == null) return byte(0)
        val b = s.toByteArray(Charsets.UTF_8)
        number(b.size + 1)
        if (b.size > buf.size - n) flush()
        if (b.size > buf.size) out.write(b) else {
            b.copyInto(buf, n)
            n += b.size
        }
    }

    /** Um texto que se repete: da segunda vez vai só o número dele. */
    fun word(s: String?) {
        if (s == null) return byte(0)
        val seen = words[s]
        if (seen != null) return number(seen + 2)
        words[s] = words.size
        byte(1)
        text(s)
    }

    fun flush() {
        if (n > 0) out.write(buf, 0, n)
        n = 0
    }
}

/** O contrário do [CacheOut]. */
internal class CacheIn(private val input: InputStream) {
    private val buf = ByteArray(64 * 1024)
    private var n = 0
    private var at = 0
    private val words = ArrayList<String>()

    fun byte(): Int {
        if (at == n) fill()
        return buf[at++].toInt() and 0xFF
    }

    private fun fill() {
        at = 0
        n = input.read(buf, 0, buf.size)
        if (n <= 0) {
            n = 0
            throw EOFException()
        }
    }

    fun long(): Long {
        var v = 0L
        var shift = 0
        while (true) {
            val b = byte()
            v = v or ((b and 0x7F).toLong() shl shift)
            if (b < 0x80) return v
            shift += 7
            if (shift > 63) throw IOException("Bad number")
        }
    }

    fun int(): Int = long().toInt()

    fun signed(): Long = long().let { (it ushr 1) xor -(it and 1) }

    /** Quantos vêm a seguir: um ficheiro estragado não pode pedir memória sem fim. */
    fun count(): Int = int().also { if (it !in 0..MAX_COUNT) throw IOException("Bad count") }

    fun bytes(count: Int): ByteArray {
        val out = ByteArray(count)
        var done = 0
        while (done < count) {
            if (at == n) fill()
            val k = minOf(count - done, n - at)
            buf.copyInto(out, done, at, at + k)
            at += k
            done += k
        }
        return out
    }

    fun text(): String? {
        val size = count()
        if (size == 0) return null
        val len = size - 1
        if (len <= n - at) return String(buf, at, len, Charsets.UTF_8).also { at += len }
        return String(bytes(len), Charsets.UTF_8)
    }

    fun word(): String? = when (val i = int()) {
        0 -> null
        1 -> text()!!.also { words += it }
        else -> words[i - 2]
    }

    private companion object {
        const val MAX_COUNT = 256 * 1024 * 1024
    }
}

/** Junta bytes em memória com as mesmas contas do [CacheOut]. */
internal fun cacheBytes(body: (CacheOut) -> Unit): ByteArray = ByteArrayOutputStream().also { out -> CacheOut(out).also(body).flush() }.toByteArray()
