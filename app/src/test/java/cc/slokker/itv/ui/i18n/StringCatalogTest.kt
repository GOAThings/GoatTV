package cc.slokker.itv.ui.i18n

import com.google.gson.JsonParser
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Os textos das apps, que nada verifica ao compilar: as pastas `res/values*` do Android, a tabela que as apps da
 * Apple leem (`tvos/GoatTV/Resources/android_strings.json`, gerada por `tvos/scripts/import-android-strings.py`) e
 * as chaves que o Swift pede pelo nome (`r("…")`, `plural("…")`). Uma chave em falta aparece em inglês no Android
 * e com o próprio nome ("cancel") no iPhone e na Apple TV.
 */
class StringCatalogTest {

    private val root: File = generateSequence(File(System.getProperty("user.dir")!!).absoluteFile) { it.parentFile }
        .firstOrNull { File(it, "tvos").isDirectory && File(it, "app/src/main/res").isDirectory }
        ?: error("Pasta do projeto não encontrada a partir de ${System.getProperty("user.dir")}")
    private val res = File(root, "app/src/main/res")
    private val base = catalog("values")

    /** Pastas `values-*` com strings_ui.xml (as 21 línguas e o `values-pt`, que é o mesmo pt-PT). */
    private val localeFolders = res.listFiles()!!.filter { it.name.startsWith("values-") && File(it, FILE).exists() }.map { it.name }.sorted()

    @Test
    fun `every locale has every key and no other`() {
        val problems = localeFolders.mapNotNull { folder ->
            val c = catalog(folder)
            val missing = base.keys - c.keys
            val extra = c.keys - base.keys
            if (missing.isEmpty() && extra.isEmpty()) null
            else "$folder: em falta ${missing.sorted()}" + (if (extra.isNotEmpty()) ", a mais ${extra.sorted()}" else "")
        }
        if (problems.isNotEmpty()) fail("Textos por traduzir:\n" + problems.joinToString("\n"))
    }

    @Test
    fun `placeholders match the english text`() {
        val problems = mutableListOf<String>()
        for (folder in localeFolders) {
            val c = catalog(folder)
            for ((key, text) in c.strings) {
                val expected = base.strings[key] ?: continue
                if (placeholders(text) != placeholders(expected)) {
                    problems += "$folder/$key: ${placeholders(text)} em vez de ${placeholders(expected)}"
                }
            }
            // Plurais: cada forma da língua tem os valores do "other" inglês.
            for ((key, items) in c.plurals) {
                val expected = base.plurals[key]?.get("other")?.let(::placeholders) ?: continue
                items.forEach { (quantity, text) ->
                    if (placeholders(text) != expected) problems += "$folder/$key[$quantity]: ${placeholders(text)} em vez de $expected"
                }
            }
        }
        if (problems.isNotEmpty()) fail("Valores trocados:\n" + problems.joinToString("\n"))
    }

    /** O pt-PT da Apple vem de values-pt-rPT; o Android também usa values-pt. Têm de ser iguais. */
    @Test
    fun `both european portuguese folders are the same`() {
        val pt = catalog("values-pt")
        val ptPT = catalog("values-pt-rPT")
        val differ = (pt.strings.keys + ptPT.strings.keys).filter { pt.strings[it] != ptPT.strings[it] }.sorted()
        assertEquals("values-pt e values-pt-rPT diferem em", emptyList<String>(), differ)
        assertEquals(pt.plurals, ptPT.plurals)
    }

    @Test
    fun `every key the apple apps ask for exists`() {
        val swift = File(root, "tvos").walkTopDown().filter { it.isFile && it.extension == "swift" }.toList()
        assertTrue("Sem ficheiros Swift em tvos/", swift.isNotEmpty())
        val wide = appleTexts("Wide/wide_strings.json").getValue("en").keys
        val mac = appleTexts("Mac/mac_strings.json").getValue("en").keys
        var asked = 0
        val missing = sortedSetOf<String>()
        for (file in swift) {
            val text = file.readText()
            // Os ecrãs largos e o Mac têm textos só deles; o que a Apple TV usa tem de estar nos do Android.
            val known = base.strings.keys + when (file.relativeTo(File(root, "tvos")).invariantSeparatorsPath.substringBefore('/')) {
                "Mac" -> wide + mac
                "Wide", "iPhone" -> wide
                else -> emptySet()
            }
            // (E as chaves num `var key: String { switch self { case .x: "chave" … } }`, pedidas com r(option.key).)
            val keys = SWIFT_R.findAll(text).map { it.groupValues[1] } +
                SWIFT_KEY_SWITCH.findAll(text).flatMap { block -> SWIFT_CASE_KEY.findAll(block.value).map { it.groupValues[1] } }
            keys.forEach { key ->
                asked++
                if (key !in known) missing += "$key (${file.name})"
            }
            SWIFT_PLURAL.findAll(text).map { it.groupValues[1] }.filter { it !in base.plurals }.forEach { missing += "plural $it (${file.name})" }
        }
        assertTrue("Nenhum r(\"…\") encontrado no Swift: a expressão deixou de os apanhar?", asked > 50)
        assertEquals("Chaves pedidas pelo Swift que não existem em values/strings_ui.xml", emptyList<String>(), missing.toList())
    }

    /** Os textos só dos ecrãs largos e do Mac estão em todas as línguas, com os mesmos sítios para os valores. */
    @Test
    fun `the texts of the wide apple screens are in every language`() {
        val languages = appleTable().keys
        for (path in listOf("Wide/wide_strings.json", "Mac/mac_strings.json")) {
            val all = appleTexts(path)
            val english = all.getValue("en")
            assertEquals(path, languages.sorted(), all.keys.sorted())
            val problems = all.flatMap { (lang, texts) ->
                (english.keys + texts.keys).filter { key ->
                    val mine = texts[key]
                    val theirs = english[key]
                    mine.isNullOrBlank() || theirs == null || APPLE_PLACE.findAll(mine).map { it.value }.toSortedSet() != APPLE_PLACE.findAll(theirs).map { it.value }.toSortedSet()
                }.map { "$path $lang/$it" }
            }
            assertEquals("Textos em falta, a mais, ou com outros valores", emptyList<String>(), problems)
        }
    }

    private fun appleTexts(path: String): Map<String, Map<String, String>> =
        JsonParser.parseString(File(root, "tvos/$path").readText()).asJsonObject.entrySet()
            .associate { (lang, table) -> lang to table.asJsonObject.entrySet().associate { (k, v) -> k to v.asString } }

    /** A tabela da Apple é a que o script gera: sem isto, um texto novo ou corrigido no Android não chega lá. */
    @Test
    fun `apple string table matches what the import script produces`() {
        val expected = appleTable()
        val json = JsonParser.parseString(File(root, "tvos/GoatTV/Resources/android_strings.json").readText()).asJsonObject
        val actual = json.entrySet().associate { (lang, table) -> lang to table.asJsonObject.entrySet().associate { (k, v) -> k to v.asString } }
        assertEquals("Línguas", expected.keys.sorted(), actual.keys.sorted())
        val differ = expected.flatMap { (lang, table) ->
            val other = actual[lang].orEmpty()
            (table.keys + other.keys).filter { table[it] != other[it] }.sorted().map { "$lang/$it" }
        }
        assertEquals(
            "android_strings.json desatualizado; correr tvos/scripts/import-android-strings.py app/src/main/res",
            emptyList<String>(),
            differ.take(20),
        )
    }

    @Test
    fun `the language lists agree`() {
        val app = Strings.LANGUAGES.map { it.first }
        val localesConfig = LOCALE.findAll(File(res, "xml/locales_config.xml").readText()).map { it.groupValues[1] }.toList()
        assertEquals("locales_config.xml", app, localesConfig)
        // As pastas: values é o inglês; values-pt é o mesmo pt-PT (ver acima).
        val folders = (listOf("values") + localeFolders - "values-pt").map(::folderLanguage).sorted()
        assertEquals("pastas values-*", app.sorted(), folders)
        val script = File(root, "tvos/scripts/import-android-strings.py").readText()
        val scriptLangs = SCRIPT_LANG.findAll(script).associate { it.groupValues[1] to it.groupValues[2] }
        assertEquals("LANGS do script", app.sorted(), scriptLangs.values.sorted())
        scriptLangs.forEach { (folder, lang) -> assertEquals("LANGS do script: $folder", folderLanguage(folder), lang) }
        val swift = File(root, "tvos/GoatTV/UI/Strings.swift").readText()
        val block = swift.substringAfter("static let languages").substringBefore("\n    ]")
        assertEquals("Strings.languages da Apple", app, SWIFT_LANGUAGE.findAll(block).map { it.groupValues[1] }.toList())
    }

    // ---- Leitura dos ficheiros (as mesmas expressões do import-android-strings.py) ----

    private class Catalog(val strings: Map<String, String>, val plurals: Map<String, Map<String, String>>) {
        val keys: Set<String> get() = strings.keys + plurals.keys
    }

    private fun catalog(folder: String): Catalog {
        val xml = File(res, "$folder/$FILE").readText()
        val strings = STRING.findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }
        val plurals = PLURALS.findAll(xml).associate { m ->
            m.groupValues[1] to ITEM.findAll(m.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
        }
        return Catalog(strings, plurals)
    }

    private fun placeholders(text: String): List<String> = PLACEHOLDER.findAll(text).map { it.value }.sorted().toList()

    private fun folderLanguage(folder: String): String = when (folder) {
        "values" -> "en"
        "values-in" -> "id" // o Android ainda usa o código antigo do indonésio
        else -> folder.removePrefix("values-").replace("-r", "-")
    }

    /** O que o import-android-strings.py escreve: língua → chave → texto (plurais como `chave_quantidade`). */
    private fun appleTable(): Map<String, Map<String, String>> {
        val script = File(root, "tvos/scripts/import-android-strings.py").readText()
        return SCRIPT_LANG.findAll(script).associate { m ->
            val c = catalog(m.groupValues[1])
            val table = c.strings.mapValues { clean(it.value) }.toMutableMap()
            c.plurals.forEach { (key, items) -> items.forEach { (q, text) -> table[key + "_" + q] = clean(text) } }
            m.groupValues[2] to table
        }
    }

    /** O `clean` do script: tira as aspas e os escapes do Android e passa %1$s / %d a %1$@ / %@. */
    private fun clean(raw: String): String {
        var t = raw.trim()
        if (t.startsWith('"') && t.endsWith('"')) t = t.substring(1, (t.length - 1).coerceAtLeast(1))
        t = t.replace("\\'", "'").replace("\\\"", "\"").replace("\\n", "\n").replace("\\@", "@").replace("\\?", "?")
        t = t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'").replace("&amp;", "&")
        t = Regex("%(\\d+)\\$[sd]").replace(t) { "%${it.groupValues[1]}\$@" }
        return Regex("%[sd]").replace(t, "%@")
    }

    private companion object {
        const val FILE = "strings_ui.xml"
        val STRING = Regex("<string name=\"([a-z0-9_]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        val PLURALS = Regex("<plurals name=\"([a-z0-9_]+)\">(.*?)</plurals>", RegexOption.DOT_MATCHES_ALL)
        val ITEM = Regex("<item quantity=\"([a-z]+)\">(.*?)</item>", RegexOption.DOT_MATCHES_ALL)
        val PLACEHOLDER = Regex("%(\\d+\\$)?[-#+ 0,(]*\\d*(\\.\\d+)?[a-zA-Z%]")
        val APPLE_PLACE = Regex("%(\\d+\\$)?@")
        val LOCALE = Regex("<locale android:name=\"([^\"]+)\"")
        val SCRIPT_LANG = Regex("\"(values[a-zA-Z-]*)\": \"([^\"]+)\"")
        val SWIFT_R = Regex("\\br\\(\"([a-z0-9_]+)\"")
        val SWIFT_PLURAL = Regex("\\bplural\\(\"([a-z0-9_]+)\"")
        val SWIFT_KEY_SWITCH = Regex("var key: String \\{.*?\\n    \\}", RegexOption.DOT_MATCHES_ALL)
        val SWIFT_CASE_KEY = Regex("case \\.[A-Za-z]+: \"([a-z0-9_]+)\"")
        val SWIFT_LANGUAGE = Regex("\\(\"([A-Za-z-]+)\", \"")
    }
}
