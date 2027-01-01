import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Chave fica no cofre: chave.py abrir anjodaguarda <codigo>  -> /dev/shm/assinaturaapk/anjodaguarda
// ANJO_COFRE permite usar uma cópia temporária da chave (em RAM) durante uma sessão de trabalho
val cofre = File(System.getenv("ANJO_COFRE") ?: "/dev/shm/assinaturaapk/anjodaguarda")
val kp = Properties().apply {
    val f = File(cofre, "keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "br.anjo.guarda"
    compileSdk = 34

    defaultConfig {
        applicationId = "br.anjo.guarda"
        minSdk = 29
        targetSdk = 34
        versionCode = 12
        versionName = "0.9.1"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake { arguments += listOf("-DCMAKE_BUILD_TYPE=Release") }
        }
    }

    ndkVersion = "26.3.11579264"
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        create("release") {
            storeFile = File(cofre, kp.getProperty("storeFile") ?: "anjodaguarda.jks")
            storePassword = kp.getProperty("storePassword")
            keyAlias = kp.getProperty("keyAlias") ?: "anjodaguarda"
            keyPassword = kp.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    // bibliotecas nativas compactadas no APK (arquivo menor para enviar e atualizar)
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("com.google.mlkit:translate:17.0.3")
    // OCR pelo Google Play Services (o modelo não vai dentro do APK)
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
}
