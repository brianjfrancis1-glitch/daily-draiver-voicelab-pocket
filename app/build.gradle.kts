plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.dailydraiver.voicelabpocket"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.dailydraiver.voicelabpocket"
        minSdk = 29
        targetSdk = 34
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        ndk { abiFilters += listOf("arm64-v8a") } // Samsung Galaxy S23 FE and other modern phones
    }

    // Personal sideload build: signed with a fixed copy of Android's standard public debug key
    // (well-known password "android"), so each new build installs over the last as an update.
    // For a store release, create a private key and keep it in a GitHub secret instead.
    signingConfigs {
        create("pocket") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("pocket")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    androidResources { noCompress += listOf("onnx", "bin") }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    // sherpa-onnx (Apache 2.0): downloaded by the build workflow into app/libs
    implementation(files("libs/sherpa-onnx.aar"))
}
