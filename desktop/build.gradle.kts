import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// A app do Windows: os ecrãs em Compose, o núcleo partilhado (shared/) e o GoatCore com o vídeo e o som do Windows
// (native/, uma DLL em C++ sobre o FFmpeg, o Direct3D 11 e o WASAPI).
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

dependencies {
    implementation(project(":shared"))
    implementation(libs.compose.desktop.windows)
    implementation(libs.zxing.core)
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
        File("$app/run.txt").writeText("-cp \"$path\"\n\"-Dgoat.native=$app/native\"\n--enable-native-access=ALL-UNNAMED\ncc.slokker.itv.desktop.MainKt\n")
    }
}
