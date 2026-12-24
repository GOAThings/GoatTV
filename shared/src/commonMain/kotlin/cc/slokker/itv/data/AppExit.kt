package cc.slokker.itv.data

/** Como a app acabou, dito pelo Android (as razões do ApplicationExitInfo). Só conta o que não devia ter acontecido. */
object AppExit {
    const val SIGNALED = 2
    const val LOW_MEMORY = 3
    const val CRASH = 4
    const val CRASH_NATIVE = 5
    const val ANR = 6
    const val INITIALIZATION_FAILURE = 7
    const val EXCESSIVE_RESOURCE_USAGE = 9
    private const val SIGKILL = 9

    /**
     * Uma linha para o diário e o relatório, ou null se foi um fim normal (a pessoa saiu, uma atualização, o Android a precisar da memória com
     * a app escondida). [visible]: a app estava no ecrã. [status]: o sinal, quando foi por um. [memoryMb]: o que ocupava, 0 se não se sabe.
     */
    fun describe(reason: Int, status: Int, visible: Boolean, memoryMb: Long): String? {
        val memory = if (memoryMb > 0) " ($memoryMb MB in use)" else ""
        return when (reason) {
            CRASH -> "The app crashed$memory"
            CRASH_NATIVE -> "The app crashed in native code: decoder or driver$memory"
            ANR -> "The app stopped responding$memory"
            INITIALIZATION_FAILURE -> "The app could not start"
            EXCESSIVE_RESOURCE_USAGE -> "Android closed the app: too much work in the background$memory"
            LOW_MEMORY -> if (visible) "Android closed the app: out of memory$memory" else null
            // Aparelhos que não dizem que foi a memória: um SIGKILL com a app à frente quase sempre é isso.
            SIGNALED -> if (visible && status == SIGKILL) "Android killed the app while it was open, probably out of memory$memory" else null
            else -> null
        }
    }

    /** Vale a pena perguntar pelo relatório: a app fechou-se sozinha à frente da pessoa. (Um sinal sem mais nada também pode ser de quem a fechou.) */
    fun asks(reason: Int, visible: Boolean): Boolean = visible && (reason == CRASH || reason == CRASH_NATIVE || reason == ANR || reason == LOW_MEMORY)

    /** De um registo de "não responde" (o texto que o Android guarda), só a thread principal: diz o que a prendeu. */
    fun mainThread(trace: String, maxLines: Int = 40): String? {
        val from = trace.indexOf("\"main\" ").takeIf { it >= 0 } ?: return null
        return trace.substring(from).lineSequence().takeWhile { it.isNotBlank() }.filterNot { it.trimStart().startsWith("| ") }.take(maxLines).joinToString("\n")
    }
}

/** O resumo de um crash em código nativo: o "tombstone" do Android 12 ou mais novo, em protobuf. Só se leem os campos que servem. */
object Tombstone {
    fun summary(bytes: ByteArray, maxFrames: Int = 24): String? = runCatching {
        var signal = ""
        var abort = ""
        var crashed = 0L
        val threads = HashMap<Long, ByteArray>()
        fields(bytes) { number, value, data ->
            when (number) {
                6 -> crashed = value
                10 -> data?.let { fields(it) { n, _, d -> if ((n == 2 || n == 4) && d != null) signal += (if (signal.isEmpty()) "" else " ") + d.decodeToString() } }
                14 -> data?.let { abort = it.decodeToString().take(300) }
                16 -> data?.let { entry ->
                    var id = 0L
                    var thread: ByteArray? = null
                    fields(entry) { n, v, d -> if (n == 1) id = v else if (n == 2) thread = d }
                    thread?.let { threads[id] = it }
                }
            }
        }
        val thread = threads[crashed] ?: return null
        var name = ""
        val frames = ArrayList<String>()
        fields(thread) { number, _, data ->
            if (number == 2 && data != null) name = data.decodeToString()
            if (number == 4 && data != null && frames.size < maxFrames) frames += frame(data)
        }
        buildString {
            append(signal.ifEmpty { "native crash" }).append(", thread \"").append(name).append('"')
            if (abort.isNotEmpty()) append("\n  ").append(abort)
            frames.forEachIndexed { i, f -> append("\n  #").append(i.toString().padStart(2, '0')).append(' ').append(f) }
        }
    }.getOrNull()

    private fun frame(bytes: ByteArray): String {
        var at = 0L
        var function = ""
        var offset = 0L
        var file = ""
        fields(bytes) { number, value, data ->
            when (number) {
                1 -> at = value
                4 -> function = data?.decodeToString().orEmpty()
                5 -> offset = value
                6 -> file = data?.decodeToString().orEmpty().substringAfterLast('/')
            }
        }
        return "$file+0x${at.toULong().toString(16)}" + if (function.isEmpty()) "" else " $function+$offset"
    }

    /** Cada campo de uma mensagem: o número, o valor (se for um número) e os bytes (se for um texto ou outra mensagem). */
    private fun fields(bytes: ByteArray, each: (number: Int, value: Long, data: ByteArray?) -> Unit) {
        var at = 0
        fun varint(): Long {
            var out = 0L
            var shift = 0
            while (true) {
                val b = bytes[at++].toInt()
                out = out or ((b and 0x7f).toLong() shl shift)
                if (b and 0x80 == 0) return out
                shift += 7
            }
        }
        while (at < bytes.size) {
            val key = varint()
            when ((key and 7).toInt()) {
                0 -> each((key shr 3).toInt(), varint(), null)
                1 -> at += 8
                2 -> {
                    val size = varint().toInt()
                    each((key shr 3).toInt(), 0L, bytes.copyOfRange(at, at + size))
                    at += size
                }
                5 -> at += 4
                else -> return
            }
        }
    }
}
