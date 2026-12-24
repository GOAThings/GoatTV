import java.util.TreeSet
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// A app do Windows: os ecrãs dos tablets e as regras da app do Android (os mesmos ficheiros, ver shared-files.txt), o núcleo
// partilhado (shared/) e o GoatCore com o vídeo e o som do Windows (native/, uma DLL em C++ sobre o FFmpeg, o Direct3D 11 e o
// WASAPI). O pouco do Android que esses ficheiros usam está em src/main/java/android e src/main/kotlin/androidx.
plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose.multiplatform)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_21) } }
java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

/** O que a app publica (goat.release=true) ou o que se testa: no segundo há as opções de teste do Android. */
val release = providers.gradleProperty("goat.release").map { it.toBoolean() }.orElse(false)

// ---- Os ficheiros da app do Android ----

val androidSources = rootDir.resolve("app/src/main/java")
val sharedFiles: Set<String> = providers.fileContents(layout.projectDirectory.file("shared-files.txt")).asText.get()
    .lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { "cc/slokker/itv/$it" }.toSet()

/** Os textos, as imagens e a letra da app do Android, e as classes R e BuildConfig que o Android gera. */
val androidResources = tasks.register<AndroidResources>("androidResources") {
    res.set(rootDir.resolve("app/src/main/res"))
    own.set(layout.projectDirectory.dir("src/main/res"))
    appBuild.set(rootDir.resolve("app/build.gradle.kts"))
    debug.set(release.map { !it })
    code.set(layout.buildDirectory.dir("generated/android/java"))
    files.set(layout.buildDirectory.dir("generated/android/resources"))
}

sourceSets.main {
    java.srcDir(androidResources.flatMap { it.code })
    resources.srcDir(androidResources.flatMap { it.files })
}

/** O ícone da janela é o do Android. */
tasks.processResources { from(rootDir.resolve("app/src/main/res/mipmap-xxxhdpi")) { include("ic_launcher.png") } }

kotlin.sourceSets.main {
    val shared = sharedFiles
    val android = androidSources.toPath()
    kotlin.srcDir(androidSources)
    kotlin.include { it.isDirectory || !it.file.toPath().startsWith(android) || it.path in shared }
}

// ---- Bibliotecas ----

/** As bibliotecas que só saem para Android (.aar): usa-se o classes.jar delas. */
val aar = configurations.create("aar") { isTransitive = false }
val aarJars = tasks.register<Sync>("aarJars") {
    into(layout.buildDirectory.dir("aar"))
    aar.files.forEach { file -> from(zipTree(file)) { include("classes.jar"); rename { "${file.nameWithoutExtension}.jar" } } }
}

// O Compose traz o desenho (Skia) para o Windows, o Mac e o Linux de uma vez, 43 MB: aqui só serve o do Windows.
configurations.configureEach { exclude("org.jetbrains.skiko", "skiko-awt-runtime-all") }

dependencies {
    implementation(project(":shared"))
    implementation(libs.compose.desktop.windows)
    runtimeOnly(libs.skiko.windows)
    implementation(libs.compose.desktop.lifecycle.viewmodel)
    implementation(libs.compose.desktop.lifecycle.runtime)
    implementation(libs.compose.desktop.navigationevent)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.datastore.preferences.core)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.zxing.core)
    // O leitor do Media3 não toca nada aqui: usam-se os modelos dele (Player, Format, DataSource…), os mesmos do Android.
    val media3 = listOf("common", "container", "database", "datasource", "decoder", "exoplayer", "extractor").map { "media3-$it-${libs.versions.media3.get()}" }
    media3.forEach { "aar"("androidx.media3:${it.substringBeforeLast('-')}:${it.substringAfterLast('-')}@aar") }
    implementation(files(media3.map { name -> layout.buildDirectory.file("aar/$name.jar") }).builtBy(aarJars))
    implementation(libs.guava)
    testImplementation(kotlin("test"))
}

compose.desktop {
    application {
        mainClass = "cc.slokker.itv.desktop.MainKt"
    }
}

// ---- A parte nativa, e uma pasta pronta a correr ----

/** A pasta das ferramentas que não vêm no projeto: gcc/mingw64, jdk/<versão> e ffmpeg (ver ffmpeg-windows/). */
val tools: String = providers.gradleProperty("goat.desktop.tools").orElse(rootDir.parentFile.resolve("desktop-tools").invariantSeparatorsPath).get()

/** desktop/build/app/native: as DLL todas juntas, como a app as quer (ver GoatNative). */
val nativeFolder = tasks.register<Sync>("nativeFolder") {
    into(layout.buildDirectory.dir("app/native"))
    from("$tools/ffmpeg/bin") { include("*.dll") }
    from(layout.buildDirectory.dir("native")) { include("goatplayer.dll") }
}

/** Para correr sem o Gradle à espera: os jar todos numa linha (java @desktop/build/app/run.txt …). */
tasks.register("runFile") {
    dependsOn(nativeFolder)
    val jars = files(tasks.named("jar"), configurations.runtimeClasspath)
    val folder = layout.buildDirectory.dir("app")
    inputs.files(jars)
    outputs.file(folder.map { it.file("run.txt") })
    doLast {
        val app = folder.get().asFile.invariantSeparatorsPath
        val path = jars.joinToString(File.pathSeparator) { it.invariantSeparatorsPath }
        File("$app/run.txt").writeText("-cp \"$path\"\n\"-Dgoat.native=$app/native\"\n--enable-native-access=ALL-UNNAMED\n--sun-misc-unsafe-memory-access=allow\n-Dstdout.encoding=UTF-8\n-Dstderr.encoding=UTF-8\ncc.slokker.itv.desktop.MainKt\n")
    }
}

// ---- O R e o BuildConfig do Android ----

/**
 * Lê a pasta res da app do Android: os textos de cada língua (um ficheiro por língua, "nome<TAB>texto"; os plurais são
 * "nome#one"), as imagens (a maior de cada), a letra e os sons; e escreve o R.java e o BuildConfig.java.
 */
abstract class AndroidResources : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val res: DirectoryProperty

    /** Os textos do Windows: os que são só dele, e os que nele são outros (o último de cada nome é o que conta). */
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val own: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val appBuild: RegularFileProperty
    @get:Input abstract val debug: Property<Boolean>
    @get:OutputDirectory abstract val code: DirectoryProperty
    @get:OutputDirectory abstract val files: DirectoryProperty

    @TaskAction
    fun write() {
        val out = files.get().asFile.apply { deleteRecursively(); mkdirs() }
        val names = sortedMapOf<String, TreeSet<String>>()
        fun name(type: String, name: String) = names.getOrPut(type) { TreeSet() }.add(name)
        val images = HashMap<String, Pair<Int, File>>()
        val sizes = listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi", "nodpi")
        for (folder in listOf(res, own).flatMap { from -> from.get().asFile.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name } }) {
            val type = folder.name.substringBefore('-')
            val qualifier = folder.name.substringAfter('-', "")
            for (file in folder.listFiles().orEmpty().sortedBy { it.name }) {
                val plain = file.name.substringBefore('.')
                if (type != "values") {
                    name(type, plain)
                    if (file.extension == "xml") continue
                    val key = "$type/$plain"
                    val size = sizes.indexOf(qualifier)
                    if (images[key].let { it == null || it.first < size }) images[key] = size to file
                    continue
                }
                val texts = StringBuilder()
                val root = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
                val nodes = root.childNodes
                for (i in 0 until nodes.length) {
                    val node = nodes.item(i) as? org.w3c.dom.Element ?: continue
                    val id = node.getAttribute("name")
                    if (node.tagName == "string") {
                        name("string", id)
                        texts.append(id).append('\t').append(plainText(node.textContent)).append('\n')
                    } else if (node.tagName == "plurals") {
                        name("plurals", id)
                        val items = node.getElementsByTagName("item")
                        for (n in 0 until items.length) {
                            val item = items.item(n) as org.w3c.dom.Element
                            texts.append(id).append('#').append(item.getAttribute("quantity")).append('\t').append(plainText(item.textContent)).append('\n')
                        }
                    }
                }
                if (texts.isNotEmpty()) out.resolve("res/text/${qualifier.ifEmpty { "en" }}.txt").apply { parentFile.mkdirs() }.appendText(texts.toString())
            }
        }
        images.forEach { (key, image) -> image.second.copyTo(out.resolve("res/$key.${image.second.extension}").apply { parentFile.mkdirs() }) }
        val paths = images.entries.associate { (key, image) -> key to "$key.${image.second.extension}" }

        val r = StringBuilder("package cc.slokker.itv;\n\n/** Gerado: ver AndroidResources em desktop/build.gradle.kts. */\npublic final class R {\n")
        val ids = StringBuilder()
        names.entries.forEachIndexed { t, (type, all) ->
            r.append("    public static final class $type {\n")
            all.forEachIndexed { i, id ->
                val number = 0x7f000000 + ((t + 1) shl 16) + i
                r.append("        public static final int $id = $number;\n")
                ids.append(number).append('\t').append(paths["$type/$id"] ?: "$type/$id").append('\n')
            }
            r.append("    }\n")
        }
        r.append("}\n")
        out.resolve("res/ids.txt").writeText(ids.toString())
        val app = appBuild.get().asFile.readText()
        val version = Regex("versionName = \"([^\"]+)\"").find(app)!!.groupValues[1]
        val number = Regex("versionCode = (\\d+)").find(app)!!.groupValues[1]
        val java = code.get().asFile.apply { deleteRecursively() }.resolve("cc/slokker/itv").apply { mkdirs() }
        java.resolve("R.java").writeText(r.toString())
        java.resolve("BuildConfig.java").writeText(
            """
            package cc.slokker.itv;

            /** Gerado: ver AndroidResources em desktop/build.gradle.kts. */
            public final class BuildConfig {
                public static final boolean DEBUG = Boolean.parseBoolean("${debug.get()}");
                public static final String APPLICATION_ID = "cc.slokker.itv";
                public static final String BUILD_TYPE = "${if (debug.get()) "debug" else "release"}";
                public static final int VERSION_CODE = $number;
                public static final String VERSION_NAME = "$version";
            }
            """.trimIndent() + "\n",
        )
    }

    /** O texto como o Android o mostra: os espaços seguidos contam por um, fora das aspas, e \n, \', \" e \u00a0 são o que dizem. */
    private fun plainText(raw: String): String {
        val text = StringBuilder()
        var quoted = false
        var space = false
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            when {
                c == '\\' && i + 1 < raw.length -> {
                    if (space && text.isNotEmpty()) text.append(' ')
                    space = false
                    i++
                    when (val e = raw[i]) {
                        'n' -> text.append('\n')
                        't' -> text.append('\t')
                        'u' -> { text.append(raw.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        else -> text.append(e)
                    }
                }
                c == '"' -> quoted = !quoted
                !quoted && c.isWhitespace() && c != '\u00a0' -> space = true
                else -> {
                    if (space && text.isNotEmpty()) text.append(' ')
                    space = false
                    text.append(c)
                }
            }
            i++
        }
        return text.toString().replace("\\", "\\\\").replace("\n", "\\n").replace("\t", "\\t")
    }
}
