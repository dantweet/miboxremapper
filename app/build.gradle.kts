import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.miboxremapper"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.miboxremapper"
        // Mi Box 3 roda Android 9 (API 28). Mirar exatamente nesse alvo evita
        // restrições de visibilidade de pacotes (API 30+) e de tipos de serviço (API 34+).
        minSdk = 28
        targetSdk = 28
        versionCode = 4
        versionName = "1.0.0"
    }

    // Assinatura do release: lê ../keystore.properties (fora do controle de versão).
    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile").removePrefix("../"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    lint {
        abortOnError = false
    }
}

dependencies {
    // Cliente ADB em JVM puro: o app fala com o adbd da própria caixa (127.0.0.1:5555).
    implementation("dev.mobile:dadb:1.2.10")
}
