plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.darko44.launo"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "com.darko44.launo"
        minSdk = 26
        targetSdk = 35
        versionCode = 62
        versionName = "1.12.0"
        externalNativeBuild {
            cmake {
                // llama.cpp doit être optimisé même dans l'APK debug.
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release", "-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod")
            }
        }
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("launoStable") {
            val keystorePath = System.getenv("LAUNO_KEYSTORE_PATH")
            val storePasswordValue = System.getenv("LAUNO_STORE_PASSWORD")
            val keyAliasValue = System.getenv("LAUNO_KEY_ALIAS")
            val keyPasswordValue = System.getenv("LAUNO_KEY_PASSWORD")
            if (!keystorePath.isNullOrBlank() && !storePasswordValue.isNullOrBlank() && !keyAliasValue.isNullOrBlank() && !keyPasswordValue.isNullOrBlank()) {
                storeFile = file(keystorePath)
                storePassword = storePasswordValue
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        debug {
            versionNameSuffix = "-debug"
            signingConfig = signingConfigs.getByName("launoStable")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("launoStable")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v1.13.5")
    implementation("org.apache.commons:commons-compress:1.27.1")
}
