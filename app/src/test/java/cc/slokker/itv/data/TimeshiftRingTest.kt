package cc.slokker.itv.data

import java.io.File
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class TimeshiftRingTest {
    private lateinit var dir: File
    private var now = 1_000L
    private val rings = mutableListOf<TimeshiftRing>()

    @Before
    fun setUp() {
        dir = createTempDir()
    }

    @After
    fun tearDown() {
        rings.forEach { it.close() }
        dir.deleteRecursively()
    }

    private fun createTempDir(): File = File(System.getProperty("java.io.tmpdir"), "ring-test-${System.nanoTime()}").apply { mkdirs() }

    private fun ring(capacity: Long = 1L shl 20, maxAgeMs: Long = 30 * 60_000L) =
        TimeshiftRing(File(dir, "ring.ts"), capacity, maxAgeMs) { now }.also { rings += it }

    /** Um pacote TS de 188 bytes; com [pcrMs], leva o PCR no campo de adaptação. [fill]: o resto do pacote. */
    private fun packet(pid: Int = 0x100, pcrMs: Long? = null, fill: Byte = 0x11): ByteArray {
        val p = ByteArray(188) { fill }
        p[0] = 0x47
        p[1] = ((pid shr 8) and 0x1F).toByte()
        p[2] = (pid and 0xFF).toByte()
        if (pcrMs == null) {
            p[3] = 0x10
        } else {
            p[3] = 0x30
            p[4] = 7
            p[5] = 0x10
            val base = pcrMs * 90
            p[6] = (base shr 25).toByte()
            p[7] = (base shr 17).toByte()
            p[8] = (base shr 9).toByte()
            p[9] = (base shr 1).toByte()
            p[10] = (((base and 1) shl 7) or 0x7E).toByte()
            p[11] = 0
        }
        return p
    }

    /** [seconds] de "vídeo": um PCR a cada 100 ms e [perPcr] pacotes sem PCR entre eles. */
    private fun stream(fromMs: Long, seconds: Int, perPcr: Int = 4): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        for (i in 0 until seconds * 10) {
            out.write(packet(pcrMs = fromMs + i * 100L))
            repeat(perPcr) { out.write(packet()) }
        }
        return out.toByteArray()
    }

    private fun TimeshiftRing.writeAll(data: ByteArray, chunk: Int = 7_000) {
        var o = 0
        while (o < data.size) {
            val n = minOf(chunk, data.size - o)
            write(data, o, n)
            o += n
        }
    }

    private fun TimeshiftRing.readAll(from: Long, segment: Int, max: Int): Pair<ByteArray, Int> {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(4_096)
        var pos = from
        while (out.size() < max) {
            val n = read(pos, segment, buf, 0, minOf(buf.size, max - out.size()), 10)
            if (n <= 0) return out.toByteArray() to n
            out.write(buf, 0, n)
            pos += n
        }
        return out.toByteArray() to 1
    }

    // ---- TsScanner ----

    @Test
    fun scannerFindsPcrsAcrossChunksAndResyncs() {
        val pcrs = mutableListOf<Pair<Long, Long>>()
        val scanner = TsScanner { offset, pcr -> pcrs += offset to pcr }
        scanner.reset(0)
        // Lixo no início (desalinhado), depois pacotes, partidos em bocados que cortam os pacotes ao meio.
        val garbage = ByteArray(77) { 0x22 }
        val data = garbage + stream(10_000, 1)
        var o = 0
        while (o < data.size) {
            val n = minOf(101, data.size - o)
            scanner.feed(data, o, n)
            o += n
        }
        assertEquals(true, scanner.isTs)
        assertEquals(10, pcrs.size)
        assertEquals(77L, pcrs.first().first)
        assertEquals(10_000L, pcrs.first().second)
        assertEquals(10_900L, pcrs.last().second)
        // Cada PCR está no início de um pacote: 5 pacotes entre um e o seguinte.
        assertEquals(77L + 9 * 5 * 188, pcrs.last().first)
    }

    @Test
    fun scannerRejectsNonTs() {
        val scanner = TsScanner { _, _ -> fail("não é TS") }
        scanner.reset(0)
        // Um MP4 começa por "ftyp" e não tem 0x47 de 188 em 188 bytes.
        val mp4 = ByteArray(8_192) { i -> (i * 31 % 251).toByte() }
        "....ftypisom".toByteArray().copyInto(mp4)
        scanner.feed(mp4, 0, mp4.size)
        assertEquals(false, scanner.isTs)
    }

    @Test
    fun scannerUndecidedWithFewBytes() {
        val scanner = TsScanner { _, _ -> }
        scanner.reset(0)
        val p = packet()
        scanner.feed(p, 0, p.size)
        assertNull(scanner.isTs)
    }

    // ---- TimeshiftRing ----

    @Test
    fun readsBackWhatWasWritten() {
        val r = ring()
        r.beginSegment()
        val data = stream(0, 2)
        r.writeAll(data)
        val (back, _) = r.readAll(0, 0, data.size)
        assertArrayEquals(data, back)
        assertEquals(data.size.toLong(), r.writtenBytes)
    }

    @Test
    fun waitsAtTheLiveEdgeAndWakesUpWithNewData() {
        val r = ring()
        r.beginSegment()
        val first = stream(0, 1)
        r.write(first, 0, first.size)
        val buf = ByteArray(1_000)
        // No fim do que há: espera e devolve WAIT.
        assertEquals(TimeshiftRing.WAIT, r.read(first.size.toLong(), 0, buf, 0, buf.size, 5))
        // Outra thread escreve: o leitor acorda logo com os dados.
        val more = stream(1_000, 1)
        val writer = Thread {
            Thread.sleep(50)
            r.write(more, 0, more.size)
        }
        writer.start()
        val n = r.read(first.size.toLong(), 0, buf, 0, buf.size, 5_000)
        writer.join()
        assertTrue(n > 0)
        assertArrayEquals(more.copyOf(n), buf.copyOf(n))
    }

    @Test
    fun wrapsAroundAndReportsOverrun() {
        val capacity = 64L * 1024
        val r = ring(capacity)
        r.beginSegment()
        val data = stream(0, 20) // ~94 KB: dá a volta ao anel
        r.writeAll(data, 4_000)
        assertTrue(data.size > capacity)
        val buf = ByteArray(188)
        // O início já foi reescrito.
        assertEquals(TimeshiftRing.OVERRUN, r.read(0, 0, buf, 0, buf.size, 1))
        // O fim ainda está lá (e lê-se bem através da volta do ficheiro).
        val from = data.size - capacity + 1_000
        val (back, _) = r.readAll(from, 0, (capacity - 2_000).toInt())
        assertArrayEquals(data.copyOfRange(from.toInt(), (from + capacity - 2_000).toInt()), back)
        // O índice só aponta para o que ainda se pode ler.
        val oldest = r.oldest
        assertNotNull(oldest)
        assertTrue(oldest!!.offset >= data.size - capacity)
    }

    @Test
    fun indexFollowsThePcrClock() {
        val r = ring()
        r.beginSegment()
        // O servidor manda 10 s de vídeo de rajada (o relógio real quase não anda): conta o PCR.
        r.writeAll(stream(50_000, 10))
        assertEquals(9_900L, r.liveMediaMs)
        // Um ponto a cada meio segundo.
        val e = r.entryAtOrBefore(4_200)!!
        assertEquals(4_000L, e.mediaMs)
        assertEquals(40L * 5 * 188, e.offset)
        assertEquals(0L, r.entryAtOrBefore(-5)!!.offset)
        assertEquals(4_000L, r.mediaAt(e.offset + 10))
    }

    @Test
    fun pcrJumpContinuesTheClock() {
        val r = ring()
        r.beginSegment()
        r.writeAll(stream(0, 2))
        val before = r.liveMediaMs
        // O relógio do emissor salta uma hora para trás (outra fonte no servidor); passaram 3 s reais sem nada: o
        // tempo continua logo a seguir (um passo de PCR, 100 ms), como o player o vê (TsClock).
        now += 3_000
        r.writeAll(stream(-3_600_000L + 7_200_000L, 1))
        assertEquals(before + 100 + 900, r.liveMediaMs)
    }

    @Test
    fun burstsWithoutPcrAtTheStartAreNotCountedTwice() {
        val r = ring()
        r.beginSegment()
        r.writeAll(stream(0, 4))
        // A rajada seguinte, 4 s depois, começa com pacotes sem PCR: o tempo real conta até chegar o PCR, que o acerta.
        now += 4_000
        r.write(ByteArray(188 * 10).also { b -> repeat(10) { packet().copyInto(b, it * 188) } }, 0, 188 * 10)
        r.writeAll(stream(4_000, 4))
        assertEquals(7_900L, r.liveMediaMs)
    }

    @Test
    fun liveEdgeMovesWithTheClockBetweenBursts() {
        val r = ring()
        r.beginSegment()
        r.writeAll(stream(0, 4))
        assertEquals(3_900L, r.liveEdgeMs)
        // Nada chega durante 3 s: o direto continua a andar (menos 2 % que se esquece).
        now += 3_000
        assertEquals(3_900L, r.liveMediaMs)
        assertEquals(3_900L + 3_000 - 60, r.liveEdgeMs)
        // A rajada seguinte traz 4 s de uma vez: o direto vai para onde ela acaba.
        r.writeAll(stream(4_000, 4))
        assertEquals(7_900L, r.liveEdgeMs)
    }

    @Test
    fun segmentsDoNotMixAndReportBoundary() {
        val r = ring()
        r.beginSegment()
        val a = stream(0, 2)
        r.writeAll(a)
        // A ligação caiu; voltou 5 s depois (o PCR do servidor continua daí).
        r.endSegment(final = false)
        val buf = ByteArray(4_096)
        assertEquals(TimeshiftRing.WAIT, r.read(a.size.toLong(), 0, buf, 0, buf.size, 1))
        now += 5_000
        r.beginSegment()
        val b = stream(7_000, 2)
        r.writeAll(b)
        // Quem lia o primeiro segmento chega ao fim dele: BOUNDARY, e reabre no seguinte.
        val (backA, end) = r.readAll(0, 0, Int.MAX_VALUE)
        assertArrayEquals(a, backA)
        assertEquals(TimeshiftRing.BOUNDARY, end)
        assertEquals(1, r.segmentAt(a.size.toLong()))
        val next = r.entryFrom(a.size.toLong())!!
        assertEquals(a.size.toLong(), next.offset)
        // O tempo do segundo segmento continua logo o do primeiro (mais um passo de PCR): a espera não foi gravada.
        assertEquals(1_900L + 100, next.mediaMs)
        val (backB, _) = r.readAll(next.offset, r.segmentAt(next.offset), b.size)
        assertArrayEquals(b, backB)
    }

    /**
     * Um fornecedor que fecha cada ligação ~1 s depois de abrir (visto num SHIELD): o gravador volta a ligar de 5 em
     * 5 s, e cada ligação começa noutro PCR qualquer. Contava-se o tempo sem ligação: "30 min guardados" com um
     * quinto disso no anel, e recuar caía nos buracos (imagem preta).
     */
    @Test
    fun flakyProviderSavesOnlyTheRecordedTime() {
        val r = ring(capacity = 64L shl 20)
        val random = kotlin.random.Random(7)
        val connections = 200
        val starts = mutableListOf<Long>()
        repeat(connections) {
            r.beginSegment()
            starts += r.writtenBytes
            // 1 s de vídeo (10 PCR de 100 em 100 ms), que chega ao longo de 1 s real.
            val base = random.nextLong(0, (1L shl 33) / 90 - 10_000)
            val data = stream(base, 1)
            val chunk = data.size / 10
            for (i in 0 until 10) {
                val from = i * chunk
                val to = if (i == 9) data.size else from + chunk
                r.write(data, from, to - from)
                now += 100
            }
            r.endSegment(final = false)
            // 4 s até voltar a ligar.
            now += 4_000
        }
        val recorded = connections * 1_000L
        val saved = r.liveMediaMs - r.oldest!!.mediaMs
        assertTrue("guardado $saved ms, gravado $recorded ms", saved in recorded - 1_000..recorded)
        // Sem ligação o direto não anda: não fica à frente do que há.
        assertTrue("direto ${r.liveEdgeMs} para ${r.liveMediaMs}", r.liveEdgeMs - r.liveMediaMs <= 1_000)
        // Recuar para qualquer ponto cai dentro do que foi gravado: no máximo um segmento antes do pedido.
        var target = r.oldest!!.mediaMs
        while (target <= r.liveMediaMs) {
            val e = r.entryAtOrBefore(target)!!
            assertTrue("recuar para $target dá ${e.mediaMs}", target - e.mediaMs in 0 until 1_000)
            val segment = r.segmentAt(e.offset)
            val end = starts.getOrNull(segment + 1) ?: r.writtenBytes
            assertTrue(e.offset in starts[segment] until end)
            target += 250
        }
    }

    @Test
    fun liveEdgeStopsWhileDisconnected() {
        val r = ring()
        r.beginSegment()
        r.writeAll(stream(0, 4))
        now += 1_000
        val edge = r.liveEdgeMs
        r.endSegment(final = false)
        // 10 s sem ligação: o direto fica onde estava.
        now += 10_000
        assertEquals(edge, r.liveEdgeMs)
        r.beginSegment()
        r.writeAll(stream(900_000, 1))
        // Continua de onde estava, sem saltar para trás nem contar a espera.
        assertTrue(r.liveEdgeMs >= edge)
        assertTrue(r.liveEdgeMs <= edge + 1_000)
    }

    @Test
    fun finishedStreamEndsOrThrowsAfterTheData() {
        val r = ring()
        r.beginSegment()
        val a = stream(0, 1)
        r.writeAll(a)
        r.endSegment(final = true, error = IOException("caiu"))
        val (back, _) = r.readAll(0, 0, a.size)
        assertArrayEquals(a, back)
        try {
            r.read(a.size.toLong(), 0, ByteArray(10), 0, 10, 1)
            fail("devia lançar o erro da ligação")
        } catch (e: IOException) {
            assertEquals("caiu", e.message)
        }
        // Sem erro: só o fim.
        val r2 = TimeshiftRing(File(dir, "ring2.ts"), 1L shl 20, 60_000) { now }.also { rings += it }
        r2.beginSegment()
        r2.writeAll(a)
        r2.endSegment(final = true)
        assertTrue(r2.isFinished)
        assertEquals(TimeshiftRing.END, r2.read(a.size.toLong(), 0, ByteArray(10), 0, 10, 1))
    }

    @Test
    fun failureBeforeAnyDataIsThrownRightAway() {
        val r = ring()
        r.endSegment(final = true, error = IOException("403"))
        try {
            r.read(0, r.segmentAt(0), ByteArray(10), 0, 10, 1)
            fail("devia lançar")
        } catch (e: IOException) {
            assertEquals("403", e.message)
        }
    }

    @Test
    fun keepsAtMostMaxAge() {
        val r = ring(capacity = 8L shl 20, maxAgeMs = 5_000)
        r.beginSegment()
        r.writeAll(stream(0, 12))
        val oldest = r.oldest!!
        assertTrue("o mais antigo tem ${r.liveMediaMs - oldest.mediaMs} ms", r.liveMediaMs - oldest.mediaMs <= 5_000)
        assertTrue(oldest.mediaMs >= 6_000)
    }

    @Test
    fun dropsThePreviousProgramme() {
        val r = ring(capacity = 8L shl 20)
        r.beginSegment()
        r.writeAll(stream(0, 12))
        // O programa seguinte começou aos 7 s: antes disso já não se pode recuar.
        r.dropBefore(7_000)
        assertTrue("o mais antigo está em ${r.oldest!!.mediaMs} ms", r.oldest!!.mediaMs in 7_000..7_500)
        assertTrue(r.entryAtOrBefore(2_000)!!.mediaMs >= 7_000)
        // Só avança: um início mais antigo (guia recarregado) não traz nada de volta.
        r.dropBefore(3_000)
        assertTrue(r.oldest!!.mediaMs >= 7_000)
        // Nunca passa do direto: fica pelo menos o último ponto.
        r.dropBefore(60_000)
        assertNotNull(r.oldest)
    }

    @Test
    fun shorterMaxAgeTrimsRightAway() {
        val r = ring(capacity = 8L shl 20, maxAgeMs = 60_000)
        r.beginSegment()
        r.writeAll(stream(0, 12))
        assertEquals(0L, r.oldest!!.mediaMs)
        r.setMaxAge(5_000)
        assertTrue(r.liveMediaMs - r.oldest!!.mediaMs <= 5_000)
    }

    @Test
    fun shrinksToTheChannelBitrateAfterAMinute() {
        val r = ring(capacity = 64L shl 20, maxAgeMs = 2 * 60_000L)
        r.beginSegment()
        val minute = stream(0, 61, perPcr = 1)
        r.writeAll(minute, 32_000)
        // ~376 bytes por 100 ms: 2 min com 15 % de folga ficam muito abaixo de 64 MB (mas nunca abaixo do mínimo).
        assertEquals(TimeshiftRing.MIN_CAPACITY, r.capacity)
        // E continua a ler-se bem.
        val (back, _) = r.readAll(0, 0, 10_000)
        assertArrayEquals(minute.copyOf(10_000), back)
    }

    @Test
    fun closeWakesReadersAndDeletesTheFile() {
        val r = ring()
        r.beginSegment()
        val a = stream(0, 1)
        r.writeAll(a)
        var result = 99
        val reader = Thread { result = r.read(a.size.toLong(), 0, ByteArray(10), 0, 10, 10_000) }
        reader.start()
        Thread.sleep(50)
        r.close()
        reader.join(2_000)
        assertFalse(reader.isAlive)
        assertEquals(TimeshiftRing.END, result)
        assertFalse(File(dir, "ring.ts").exists())
        try {
            r.write(a, 0, a.size)
            fail("escrever num anel fechado")
        } catch (_: IOException) {
        }
    }

    @Test
    fun readerInterruptIsReported() {
        val r = ring()
        r.beginSegment()
        var error: Throwable? = null
        val reader = Thread {
            try {
                r.read(0, 0, ByteArray(10), 0, 10, 10_000)
            } catch (e: Throwable) {
                error = e
            }
        }
        reader.start()
        Thread.sleep(50)
        reader.interrupt()
        reader.join(2_000)
        assertTrue(error is java.io.InterruptedIOException)
    }
}

/** A hora das imagens no TS: não se deixa enganar por um relógio (PCR) que anda depressa demais, e o som só conta sem imagem. */
class TsPictureTimeTest {
    private fun packet(pid: Int, stream: Int, ptsMs: Long, dtsMs: Long? = null, pcrMs: Long? = null) = ByteArray(188) { 0xFF.toByte() }.also { p ->
        fun put(at: Int, vararg v: Int) = v.forEachIndexed { i, b -> p[at + i] = b.toByte() }
        fun time(at: Int, mark: Int, ms: Long) = (ms * 90).let { t -> put(at, mark or ((t shr 29).toInt() and 0x0E) or 1, (t shr 22).toInt(), ((t shr 14).toInt() and 0xFE) or 1, (t shr 7).toInt(), ((t shl 1).toInt() and 0xFE) or 1) }
        put(0, 0x47, 0x40 or (pid shr 8), pid and 0xFF, if (pcrMs == null) 0x10 else 0x30)
        var at = 4
        if (pcrMs != null) {
            val b = pcrMs * 90
            put(4, 7, 0x10, (b shr 25).toInt(), (b shr 17).toInt(), (b shr 9).toInt(), (b shr 1).toInt(), ((b and 1).toInt() shl 7) or 0x7E, 0)
            at = 12
        }
        put(at, 0, 0, 1, stream, 0, 0, 0x80, if (dtsMs == null) 0x80 else 0xC0, 10)
        time(at + 9, if (dtsMs == null) 0x20 else 0x30, ptsMs)
        dtsMs?.let { time(at + 14, 0x10, it) }
    }

    @org.junit.Test
    fun `counts pictures and not the clock`() {
        val times = ArrayList<Pair<Long, Long>>()
        val clock = ArrayList<Long>()
        val scanner = TsScanner(onTime = { offset, ms -> times += offset to ms }) { _, ms -> clock += ms }
        val data = (0 until 50).flatMap { i ->
            listOf(packet(257, 0xC0, 5_000L + i * 40), packet(256, 0xE0, 1_080L + i * 40, 1_000L + i * 40, pcrMs = 1_000L + i * 60))
        }.fold(ByteArray(0)) { a, b -> a + b }
        // Aos bocados, como chega da rede.
        for (at in data.indices step 700) scanner.feed(data, at, minOf(700, data.size - at))
        // O primeiro é de som; daí em diante, só as imagens.
        val pictures = times.drop(1)
        org.junit.Assert.assertEquals(5_000L, times.first().second)
        org.junit.Assert.assertEquals((0 until 50).map { 1_000L + it * 40 }, pictures.map { it.second })
        org.junit.Assert.assertEquals((0 until 50).map { it * 376L + 188 }, pictures.map { it.first })
        org.junit.Assert.assertEquals(1_000L + 49 * 60, clock.last())
    }

    @org.junit.Test
    fun `a radio channel counts by its sound`() {
        val times = ArrayList<Long>()
        val scanner = TsScanner(onTime = { _, ms -> times += ms }) { _, _ -> }
        val data = (0 until 10).map { packet(257, 0xC0, 95_443_000L + it * 24) }.fold(ByteArray(0)) { a, b -> a + b }
        scanner.feed(data, 0, data.size)
        org.junit.Assert.assertEquals((0 until 10).map { 95_443_000L + it * 24 }, times)
    }
}
