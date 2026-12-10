plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "de.stickkino.voice"
    compileSdk = 36

    defaultConfig {
        applicationId = "de.stickkino.voice"
        minSdk = 28          // Fire OS 7 (Android 9)
        targetSdk = 34
        versionCode = 6
        versionName = "0.2.0"
        // 32-bit for the Fire TV, 64-bit for newer devices that no longer run 32-bit apps (some Android 14 TVs)
        ndk { abiFilters += listOf("armeabi-v7a", "arm64-v8a") }
    }

    // the app's own key (keys/stickkino.keystore next to the projects, never in git); without it: this Mac's debug key
    val keyFile = rootProject.file("../keys/stickkino.keystore")
    signingConfigs {
        create("stickkino") {
            storeFile = keyFile
            storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // the JNI layer looks up Kotlin classes and fields by name
            signingConfig = signingConfigs.getByName(if (keyFile.isFile) "stickkino" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    androidResources { noCompress += listOf("onnx") }
    packaging { jniLibs { useLegacyPackaging = false } }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
