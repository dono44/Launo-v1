plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.darko44.launo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.darko44.launo"
        minSdk = 26
        targetSdk = 35
        versionCode = 48
        versionName = "48"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // Keep the same package name for the debug APK so it can update the
    // previously installed LAUNO package instead of becoming LAUNO.debug.
    buildTypes {
        debug {
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-ktx:1.10.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
}
