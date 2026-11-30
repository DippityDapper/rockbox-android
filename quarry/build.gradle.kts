plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

import java.util.Properties

val sdkMajor = providers.gradleProperty("rockboxSdkMajor").get()
val sdkMinor = providers.gradleProperty("rockboxSdkMinor").get()

val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply { if (keystoreFile.exists()) keystoreFile.inputStream().use { load(it) } }

android {
    namespace = "app.dippd.rockbox.quarry"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.dippd.rockbox.quarry"
        minSdk = 26
        targetSdk = 37
        versionCode = 19
        versionName = "0.1.18"
        manifestPlaceholders["rockboxSdkMajor"] = sdkMajor
        manifestPlaceholders["rockboxSdkMinor"] = sdkMinor
        manifestPlaceholders["updateRepo"] = providers.gradleProperty("updateRepo").get()
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    compileOnly(project(":sdk"))
    compileOnly(project(":sdk-okhttp"))
    compileOnly(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp.sse)

    testImplementation(project(":sdk"))
    testImplementation(project(":sdk-okhttp"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}
