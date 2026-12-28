package cc.slokker.itv.data.recording

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException

/**
 * As gravações no disco: em [dir] cada uma é `<id>.ts` (o vídeo) e `<id>.json` (a [RecordingInfo]). A lista do que
 * está marcado ([Schedule]) fica noutro sítio, [scheduleFile], na memória interna (tem os URLs com as credenciais).
 *
 * As fichas escrevem-se primeiro num `.tmp` e depois trocam de nome: uma app que morre a meio da escrita não deixa
 * uma ficha partida. Uma ficha que não se lê é ignorada (a gravação não aparece, o ficheiro fica).
 */
class RecordingFiles(private val dirs: () -> List<File>, private val scheduleFile: File) {
    /** Uma pasta só (os testes). */
    constructor(dir: File, scheduleFile: File) : this({ listOf(dir) }, scheduleFile)

    private val gson: Gson = GsonBuilder().serializeNulls().create()

    /** Onde se gravam as novas (as outras pastas de [dirs] só se leem: um disco USB, a pasta antiga). */
    val dir: File get() = dirs().first()

    /** O vídeo de [id]: onde ele estiver; uma gravação nova vai para [dir]. */
    fun videoFile(id: String): File = find("$id$VIDEO") ?: File(dir, "$id$VIDEO")

    /** A ficha fica ao lado do vídeo (uma que falhou pode não ter vídeo: procura-se a ficha também). */
    private fun infoFile(id: String): File = find("$id$INFO") ?: File(videoFile(id).parentFile, "$id$INFO")

    private fun find(name: String): File? = dirs().firstNotNullOfOrNull { d -> File(d, name).takeIf { it.exists() } }

    /** Todas as gravações (de todas as pastas), as mais recentes primeiro. */
    fun list(): List<RecordingInfo> =
        dirs().flatMap { d -> d.listFiles { f -> f.name.endsWith(INFO) }.orEmpty().asList() }
            .mapNotNull { read(it) }
            .distinctBy { it.id }
            .sortedByDescending { it.fileStartMs }

    fun read(id: String): RecordingInfo? = read(infoFile(id))

    private fun read(file: File): RecordingInfo? = try {
        parseInfo(file.readText())
    } catch (e: Exception) {
        null
    }

    fun write(info: RecordingInfo) {
        val file = infoFile(info.id)
        file.parentFile?.mkdirs()
        atomicWrite(file, encodeInfo(info))
    }

    /** Apaga o vídeo e a ficha. */
    fun delete(id: String): Boolean {
        val video = videoFile(id)
        val ok = !video.exists() || video.delete()
        infoFile(id).delete()
        return ok
    }

    fun encodeInfo(info: RecordingInfo): String = gson.toJson(info)

    /** Lê uma ficha; os campos que faltem ficam com o valor por omissão (null nos textos opcionais). */
    fun parseInfo(json: String): RecordingInfo? {
        val o = JsonParser.parseString(json).asJsonObject
        if (!o.has("id") || !o.has("state")) return null
        return gson.fromJson(o, RecordingInfo::class.java)
    }

    fun loadSchedule(): Schedule = try {
        if (!scheduleFile.exists()) Schedule() else parseSchedule(scheduleFile.readText())
    } catch (e: Exception) {
        Schedule()
    }

    fun saveSchedule(schedule: Schedule) {
        scheduleFile.parentFile?.mkdirs()
        atomicWrite(scheduleFile, encodeSchedule(schedule))
    }

    fun encodeSchedule(schedule: Schedule): String = gson.toJson(schedule)

    fun parseSchedule(json: String): Schedule {
        val o = JsonParser.parseString(json).asJsonObject
        val s = gson.fromJson(o, Schedule::class.java) ?: return Schedule()
        fun padding(key: String, default: Int) =
            o.get(key)?.takeIf { it.isJsonPrimitive }?.asInt?.takeIf { it in RecordingPlan.PADDING_OPTIONS } ?: default
        // O Gson não usa os valores por omissão do Kotlin: uma lista que falte vem null.
        @Suppress("SENSELESS_COMPARISON")
        return Schedule(
            version = s.version,
            recordings = (s.recordings ?: emptyList()).filter { it.id != null && it.candidates != null },
            series = s.series ?: emptyList(),
            handled = s.handled ?: emptyMap(),
            paddingBeforeMin = padding("paddingBeforeMin", RecordingPlan.PADDING_BEFORE_DEFAULT),
            paddingAfterMin = padding("paddingAfterMin", RecordingPlan.PADDING_AFTER_DEFAULT),
            keepDays = s.keepDays,
            keepSinceMs = s.keepSinceMs,
            told = s.told ?: emptyMap(),
            aired = (s.aired ?: emptyList()).filter { it.id != null && it.toMs > it.fromMs },
        )
    }

    private fun atomicWrite(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("Não deu para gravar ${file.name}")
        }
    }

    companion object {
        const val VIDEO = ".ts"
        const val INFO = ".json"
    }
}
