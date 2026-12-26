import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

// O núcleo do GoatTV partilhado entre o Android (jvm) e a Apple TV / iPhone (GoatShared.xcframework): a lógica pura,
// escrita uma vez. As plataformas só põem o que é delas (ver os expect/actual).
plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

kotlin {
    // O mesmo bytecode que a app (Java 17), com o JDK que corre o Gradle (sem procurar outros JDKs). Dele só se usa o que já havia no 17: com um mais novo, o
    // "removeLast" de uma lista passava a ser o do Java 21, que o Android só tem a partir do 15.
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjdk-release=17")
        }
    }

    // Só compila num Mac (o CI da Apple); no Linux estes alvos ficam de fora sozinhos. O macOS é para os testes do
    // GoatCore (`swift test` no Mac do CI), que agora usa este núcleo.
    // GOATSHARED_SLICES (no CI) escolhe as fatias a compilar ("tvos,macos"…): cada uma leva minutos, e cada CI só
    // precisa das suas. Sem ela, todas.
    val xcf = XCFramework("GoatShared")
    val slices = System.getenv("GOATSHARED_SLICES")?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }?.toSet()
    fun wanted(name: String) = slices == null || name in slices
    fun asked(name: String) = slices != null && name in slices
    listOfNotNull(
        if (wanted("tvos")) tvosArm64() else null,
        if (wanted("tvossim")) tvosSimulatorArm64() else null,
        if (wanted("ios")) iosArm64() else null,
        if (wanted("iossim")) iosSimulatorArm64() else null,
        if (wanted("macos")) macosArm64() else null,
        // Os Macs com Intel: só quando pedidos pelo nome (o CI da app do Mac, ver .github/workflows/macos.yml, e o simulador da Apple TV num deles).
        @Suppress("DEPRECATION")
        if (asked("macosx64")) macosX64() else null,
        @Suppress("DEPRECATION")
        if (asked("tvossimx64")) tvosX64() else null,
    ).forEach { target ->
        target.binaries.framework {
            baseName = "GoatShared"
            isStatic = true
            xcf.add(this)
        }
    }

    sourceSets {
        // O JSON das definições: a mesma biblioteca nas duas plataformas.
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
        // Os fusos horários. (Só na Apple: no Android esta biblioteca precisa do java.time, que só há a partir do 8. Ver WallTime.)
        appleMain.dependencies {
            implementation(libs.kotlinx.datetime)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}
