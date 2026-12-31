package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals

class Utf8CharsTest {
    private fun text(bytes: ByteArray, size: Int, room: Int = 64): String {
        var at = 0
        val chars = Utf8Chars { buf ->
            val n = minOf(size, buf.size, bytes.size - at)
            bytes.copyInto(buf, 0, at, at + n)
            at += n
            if (n == 0) -1 else n
        }
        val out = StringBuilder()
        val buf = CharArray(room)
        while (true) {
            val n = chars.read(buf)
            if (n < 0) break
            out.appendRange(buf, 0, n)
        }
        return out.toString()
    }

    @Test
    fun everyKindOfCharacterInPieces() {
        val text = "TVP Żółć | Кино | العربية | 日本 | \uD83C\uDFC0 ᴴᴰ {\"a\":\"\\u0142\"}"
        for (size in listOf(1, 2, 3, 5, 1000)) for (room in listOf(2, 3, 64)) assertEquals(text, text(text.encodeToByteArray(), size, room), "$size $room")
        val long = text.repeat(2000)
        assertEquals(long, text(long.encodeToByteArray(), 100_000, 16_384))
        assertEquals("", text(ByteArray(0), 10))
    }

    @Test
    fun brokenBytesDoNotStopIt() {
        fun bytes(vararg b: Int) = ByteArray(b.size) { b[it].toByte() }
        assertEquals("A\uFFFDB", text(bytes(0x41, 0xF3, 0x42), 1))
        assertEquals("\uFFFD", text(bytes(0xE2, 0x82), 1))
        assertEquals("\uFFFD\uFFFDx", text(bytes(0xFF, 0x80, 0x78), 10))
        assertEquals("\uFFFDx", text(bytes(0xED, 0xA0, 0x80, 0x78), 10))
    }
}
