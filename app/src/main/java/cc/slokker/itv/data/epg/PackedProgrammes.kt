package cc.slokker.itv.data.epg

import cc.slokker.itv.data.CacheIn
import cc.slokker.itv.data.CacheOut
import cc.slokker.itv.data.EpgEntry
import cc.slokker.itv.data.EpgInfo
import cc.slokker.itv.data.oneSchedule
import java.io.ByteArrayOutputStream

/**
 * Os programas de um guia (canal → programas por ordem), guardados como bytes e abertos canal a canal, quando alguém os
 * pede. Um guia grande tem centenas de milhares de programas: como objetos eram dezenas de MB que o GC percorria de cada
 * vez, a app inteira ficava mais lenta, e lê-los do disco levava segundos no arranque. Assim são três blocos de bytes, que
 * são também o que se grava.
 */
class PackedProgrammes private constructor(
    /** Canal → a posição dele em [starts]. */
    private val index: Map<String, Int>,
    /** Onde começa cada canal em [data] (e no fim, o tamanho). */
    private val starts: IntArray,
    private val data: ByteArray,
    /** Os textos que se repetem (títulos, géneros): onde começa cada um em [wordData]. */
    private val wordStarts: IntArray,
    private val wordData: ByteArray,
) : AbstractMap<String, List<EpgEntry>>() {

    override val size: Int get() = index.size
    override val keys: Set<String> get() = index.keys
    override fun containsKey(key: String): Boolean = index.containsKey(key)

    /** Os últimos canais abertos: o ecrã pede os mesmos muitas vezes seguidas. */
    private val open = object : LinkedHashMap<String, List<EpgEntry>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<EpgEntry>>?) = size > OPEN
    }

    override fun get(key: String): List<EpgEntry>? {
        val i = index[key] ?: return null
        synchronized(open) { open[key] }?.let { return it }
        return unpack(i).also { synchronized(open) { open[key] = it } }
    }

    /** Percorre-se a abrir um canal de cada vez, sem os guardar. */
    override val entries: Set<Map.Entry<String, List<EpgEntry>>> = object : AbstractSet<Map.Entry<String, List<EpgEntry>>>() {
        override val size: Int get() = index.size
        override fun iterator() = index.entries.asSequence().map { (key, i) ->
            object : Map.Entry<String, List<EpgEntry>> {
                override val key = key
                override val value by lazy(LazyThreadSafetyMode.NONE) { unpack(i) }
            }
        }.iterator()
    }

    private fun word(i: Int) = String(wordData, wordStarts[i], wordStarts[i + 1] - wordStarts[i], Charsets.UTF_8)

    private fun unpack(i: Int): List<EpgEntry> {
        val r = Reader(data, starts[i])
        val out = ArrayList<EpgEntry>(r.int())
        var last = 0L
        while (r.at < starts[i + 1]) {
            val title = word(r.int())
            val start = last + r.signed()
            val end = start + r.signed()
            last = end
            val has = r.byte()
            val info = if (has == 0) null else EpgInfo(
                summary = if (has and 1 != 0) r.text() else null,
                category = if (has and 2 != 0) word(r.int()) else null,
                episode = if (has and 4 != 0) r.text() else null,
                image = if (has and 8 != 0) r.text() else null,
            )
            out += EpgEntry(title, start, end, info)
        }
        return out
    }

    internal fun write(out: CacheOut) {
        out.number(index.size)
        val ordered = arrayOfNulls<String>(index.size)
        for ((key, i) in index) ordered[i] = key
        for (i in ordered.indices) {
            out.text(ordered[i])
            out.number(starts[i + 1] - starts[i])
        }
        out.number(wordStarts.size - 1)
        for (i in 0 until wordStarts.size - 1) out.number(wordStarts[i + 1] - wordStarts[i])
        out.bytes(wordData)
        out.bytes(data)
    }

    private class Reader(private val b: ByteArray, var at: Int) {
        fun byte(): Int = b[at++].toInt() and 0xFF

        fun long(): Long {
            var v = 0L
            var shift = 0
            while (true) {
                val x = byte()
                v = v or ((x and 0x7F).toLong() shl shift)
                if (x < 0x80) return v
                shift += 7
            }
        }

        fun int() = long().toInt()
        fun signed() = long().let { (it ushr 1) xor -(it and 1) }
        fun text(): String {
            val len = int() - 1
            return String(b, at, len, Charsets.UTF_8).also { at += len }
        }
    }

    companion object {
        /** Quantos canais ficam abertos: o que se vê na lista e na grelha, com folga. */
        private const val OPEN = 96

        /** [programmes]: os de cada canal pela ordem em que vêm no guia. */
        fun of(programmes: Map<String, List<EpgEntry>>): PackedProgrammes {
            if (programmes is PackedProgrammes) return programmes
            val index = HashMap<String, Int>(programmes.size * 2)
            val starts = IntArray(programmes.size + 1)
            val words = HashMap<String, Int>()
            val wordStarts = IntList()
            val wordBytes = ByteArrayOutputStream(64 * 1024)
            val bytes = ByteArrayOutputStream(1024 * 1024)
            val out = CacheOut(bytes)
            fun word(s: String): Int = words.getOrPut(s) {
                wordStarts.add(wordBytes.size())
                wordBytes.write(s.toByteArray(Charsets.UTF_8))
                words.size
            }
            for ((key, all) in programmes) {
                // Um horário só por canal, com os programas por ordem (também num guia que uma versão antiga gravou).
                val list = all.oneSchedule()
                starts[index.size] = bytes.size()
                index[key] = index.size
                out.number(list.size)
                var last = 0L
                for (p in list) {
                    out.number(word(p.title))
                    out.signed(p.startMs - last)
                    out.signed(p.endMs - p.startMs)
                    last = p.endMs
                    val i = p.info
                    out.byte((if (i?.summary != null) 1 else 0) or (if (i?.category != null) 2 else 0) or (if (i?.episode != null) 4 else 0) or (if (i?.image != null) 8 else 0))
                    i?.summary?.let(out::text)
                    i?.category?.let { out.number(word(it)) }
                    i?.episode?.let(out::text)
                    i?.image?.let(out::text)
                }
                out.flush()
            }
            starts[index.size] = bytes.size()
            wordStarts.add(wordBytes.size())
            return PackedProgrammes(index, starts, bytes.toByteArray(), wordStarts.toArray(), wordBytes.toByteArray())
        }

        internal fun read(input: CacheIn): PackedProgrammes {
            val n = input.count()
            val index = HashMap<String, Int>(n * 2)
            val starts = IntArray(n + 1)
            for (i in 0 until n) {
                index[input.text()!!] = i
                starts[i + 1] = starts[i] + input.count()
            }
            val words = input.count()
            val wordStarts = IntArray(words + 1)
            for (i in 0 until words) wordStarts[i + 1] = wordStarts[i] + input.count()
            val wordData = input.bytes(wordStarts[words])
            return PackedProgrammes(index, starts, input.bytes(starts[n]), wordStarts, wordData)
        }
    }

    private class IntList {
        private var a = IntArray(1024)
        private var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }

        fun toArray() = a.copyOf(n)
    }
}
