import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Chave de assinatura do release: keystore.properties na raiz (fora do git). Sem ele, o release sai sem assinatura.
val keystoreProperties = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "cc.slokker.itv"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "cc.slokker.itv"
        // As bibliotecas AndroidX atuais (Compose, Media3, tv-material) exigem minSdk 23.
        minSdk = 23
        targetSdk = 35
        versionCode = 77
        versionName = "0.23.1"
        // As boxes de TV são ARM. Sem x86 (só emuladores): o FFmpeg traz bibliotecas nativas por arquitetura.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        if (keystoreProperties.containsKey("storeFile")) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // O debug instala-se ao lado do release ("i-tv debug"), para testar sem mexer na app do dia a dia.
            applicationIdSuffix = ".debug"
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            // Otimização da app inteira. Não usar `packageScope`: otimizar só alguns pacotes deixou classes
            // a estender classes privadas de outro pacote (IllegalAccessError no Android 11 da SHIELD).
            optimization {
                enable = true
            }
        }
        // Release com R8 mas depurável (modo de teste disponível), para validar o build final num emulador.
        create("staging") {
            initWith(getByName("release"))
            // -PstagingDebuggable=false: igual ao release também aqui (medir a fluidez na TV; sem run-as nem modo de teste).
            isDebuggable = providers.gradleProperty("stagingDebuggable").orNull != "false"
            applicationIdSuffix = ".staging"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        // Classes do Media3 (ex.: TrackGroup) chamam funções do Android que nos testes no PC não existem: devolvem o neutro.
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        jniLibs {
            // Bibliotecas nativas comprimidas no APK (mais pequeno a descarregar); o Android extrai-as ao instalar.
            useLegacyPackaging = true
            // Várias bibliotecas trazem a mesma libc++.
            pickFirsts += "**/libc++_shared.so"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.tv.material)

    // O núcleo partilhado com a Apple TV e o iPhone (canais, versões, nomes…).
    implementation(project(":shared"))

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    // Os canais com Widevine/PlayReady: o ExoPlayer com o DRM do sistema (o GoatCore decifra só o ClearKey).
    implementation(libs.media3.exoplayer.dash)
    // Os endereços rtsp:// e rtmp:// (o GoatCore só lê HTTP, UDP e RTP): o ExoPlayer com os módulos oficiais do Media3.
    implementation(libs.media3.exoplayer.rtsp)
    implementation(libs.media3.datasource.rtmp)
    implementation(libs.media3.ui)
    // A sessão de media: teclas de media, "OK Google, pausa", e a notificação da rádio no telemóvel.
    implementation(libs.media3.session)
    // Áudio por software no ExoPlayer quando a box não o descodifica (MP2, AC-3, E-AC-3, DTS…).
    implementation(libs.nextlib.media3ext)

    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.androidx.appcompat)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.gson)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.zxing.core)
    implementation(libs.tvprovider)

    testImplementation(libs.junit)
}
