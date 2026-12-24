package cc.slokker.itv.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppExitTest {
    @Test
    fun onlyBadEndsAreTold() {
        assertNull(AppExit.describe(reason = 1, status = 0, visible = true, memoryMb = 100))
        assertNull(AppExit.describe(reason = 10, status = 0, visible = true, memoryMb = 100))
        // Escondida, o Android fecha-a quando quer: não é um problema.
        assertNull(AppExit.describe(AppExit.LOW_MEMORY, 0, visible = false, memoryMb = 300))
        assertNull(AppExit.describe(AppExit.SIGNALED, 9, visible = false, memoryMb = 300))
        assertNull(AppExit.describe(AppExit.SIGNALED, 15, visible = true, memoryMb = 300))
        assertEquals("Android closed the app: out of memory (312 MB in use)", AppExit.describe(AppExit.LOW_MEMORY, 0, visible = true, memoryMb = 312))
        assertEquals("The app stopped responding", AppExit.describe(AppExit.ANR, 0, visible = true, memoryMb = 0))
        assertTrue(AppExit.describe(AppExit.CRASH_NATIVE, 11, visible = false, memoryMb = 0)!!.contains("decoder"))
    }

    @Test
    fun fromAFreezeOnlyTheMainThread() {
        val trace = "----- pid 12 -----\n\"Signal Catcher\" daemon prio=10\n  at x\n\n\"main\" prio=5 tid=1 Runnable\n  | group=\"main\"\n  at a.B.c(B.kt:1)\n  at d.E.f(E.kt:2)\n\n\"other\" prio=5\n  at no\n"
        assertEquals("\"main\" prio=5 tid=1 Runnable\n  at a.B.c(B.kt:1)\n  at d.E.f(E.kt:2)", AppExit.mainThread(trace))
        assertNull(AppExit.mainThread("nothing here"))
    }

    // Um tombstone pequeno, escrito à mão em protobuf.
    private fun varint(value: Long): ByteArray {
        var v = value
        val out = ArrayList<Byte>()
        while (v >= 0x80) { out += ((v and 0x7f) or 0x80).toByte(); v = v ushr 7 }
        out += v.toByte()
        return out.toByteArray()
    }
    private fun number(field: Int, value: Long) = varint((field.toLong() shl 3)) + varint(value)
    private fun bytes(field: Int, value: ByteArray) = varint((field.toLong() shl 3) or 2) + varint(value.size.toLong()) + value
    private fun text(field: Int, value: String) = bytes(field, value.encodeToByteArray())

    @Test
    fun aNativeCrashTellsThreadAndFrames() {
        val frame = number(1, 0x1a2b) + text(4, "decode_frame") + number(5, 12) + text(6, "/data/app/x/lib/arm64/libgoatffmpeg.so")
        val crashed = number(1, 77) + text(2, "goat-video") + bytes(4, frame) + bytes(4, number(1, 16) + text(6, "/system/lib64/libc.so"))
        val other = number(1, 70) + text(2, "main")
        val signal = number(1, 11) + text(2, "SIGSEGV") + number(3, 1) + text(4, "SEGV_MAPERR")
        val tombstone = number(5, 70) + number(6, 77) + bytes(10, signal) + bytes(16, number(1, 70) + bytes(2, other)) + bytes(16, number(1, 77) + bytes(2, crashed))
        assertEquals(
            "SIGSEGV SEGV_MAPERR, thread \"goat-video\"\n  #00 libgoatffmpeg.so+0x1a2b decode_frame+12\n  #01 libc.so+0x10",
            Tombstone.summary(tombstone),
        )
        assertNull(Tombstone.summary("not a tombstone".encodeToByteArray()))
    }

    @Test
    fun asksOnlyWhenItClosedInFrontOfSomeone() {
        for (reason in listOf(AppExit.CRASH, AppExit.CRASH_NATIVE, AppExit.ANR, AppExit.LOW_MEMORY)) {
            assertTrue(AppExit.asks(reason, visible = true))
            assertFalse(AppExit.asks(reason, visible = false))
        }
        // Quem fechou a app (10), uma atualização (12) e um sinal sem explicação não se perguntam.
        for (reason in listOf(AppExit.SIGNALED, 10, 12)) assertFalse(AppExit.asks(reason, visible = true))
    }
}
