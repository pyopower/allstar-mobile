plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ovh.adan.allstar"
    compileSdk = 36

    defaultConfig {
        applicationId = "ovh.adan.allstar"
        targetSdk = 36
        versionCode = 10
        versionName = "1.0.4"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64") }
    }
    ndkVersion = "25.2.9519653"     // the last one that builds for Android 4.4 (lite)
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    flavorDimensions += "ui"
    productFlavors {
        // phones: Compose UI with the normal and PoC layouts
        create("full") { dimension = "ui"; minSdk = 24 }
        // old PoC radios (Android 4.4+, small screens): Views UI, no androidx
        create("lite") {
            dimension = "ui"; minSdk = 19
            applicationIdSuffix = ".lite"; versionNameSuffix = "-lite"
        }
    }

    // Release signing: keystore and passwords live outside the repo
    // (~/allstarmobile-release.jks and ~/.gradle/gradle.properties).
    // Without them the release build falls back to the debug key.
    val ks = file(System.getProperty("user.home") + "/allstarmobile-release.jks")
    signingConfigs {
        if (ks.exists()) create("release") {
            storeFile = ks
            storePassword = project.findProperty("allstarStorePw") as String? ?: ""
            keyAlias = "allstarmobile"
            keyPassword = project.findProperty("allstarKeyPw") as String? ?: ""
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (ks.exists()) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2025.09.01")
    "fullImplementation"(bom)
    "fullImplementation"("androidx.core:core-ktx:1.16.0")
    "fullImplementation"("androidx.activity:activity-compose:1.10.1")
    "fullImplementation"("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    "fullImplementation"("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    "fullImplementation"("androidx.compose.ui:ui")
    "fullImplementation"("androidx.compose.foundation:foundation")
    "fullImplementation"("androidx.compose.material3:material3")
    "fullImplementation"("androidx.compose.material:material-icons-extended")
    // the Compose compiler plugin runs on every flavor: the lite one only needs the runtime to compile
    "liteCompileOnly"(bom)
    "liteCompileOnly"("androidx.compose.runtime:runtime")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // modern TLS (AES-GCM, ChaCha20) on Android 4.4
    "liteImplementation"("org.conscrypt:conscrypt-android:2.5.3")
    testImplementation("junit:junit:4.13.2")
}
