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
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += listOf("armeabi-v7a") }   // runs on 32- and 64-bit ARM TVs alike
    }

    buildTypes {
        release {
            isMinifyEnabled = false   // the JNI layer looks up Kotlin classes and fields by name
            signingConfig = signingConfigs.getByName("debug")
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
