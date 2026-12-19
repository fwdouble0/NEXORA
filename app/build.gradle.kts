plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.nexora.host"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.nexora.host"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.2.0-host-bridge"
        ndk { abiFilters += listOf("arm64-v8a") }
        externalNativeBuild {
            cmake { cppFlags += "-std=c++17" }
        }
    }

    buildFeatures { buildConfig = true }
    externalNativeBuild {
        cmake { path = file("src/main/cpp/CMakeLists.txt") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // Compile-time type only. The stub is deliberately excluded from the APK.
    compileOnly(project(":minecraft-api-stubs"))
}
