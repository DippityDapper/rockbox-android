plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val sdkMajor = providers.gradleProperty("rockboxSdkMajor").get()
val sdkMinor = providers.gradleProperty("rockboxSdkMinor").get()

android {
    namespace = "app.dippd.rockbox.hello"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "app.dippd.rockbox.hello"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["rockboxSdkMajor"] = sdkMajor
        manifestPlaceholders["rockboxSdkMinor"] = sdkMinor
        signingConfig = signingConfigs.getByName("debug")
    }

    signingConfigs {
        create("otherKey") {
            storeFile = file("other-key.jks")
            storePassword = "android"
            keyAlias = "other"
            keyPassword = "android"
        }
    }

    flavorDimensions += "variant"
    productFlavors {
        create("standard") {
            dimension = "variant"
        }
        create("otherKey") {
            dimension = "variant"
            applicationIdSuffix = ".otherkey"
            signingConfig = signingConfigs.getByName("otherKey")
        }
        create("newerSdk") {
            dimension = "variant"
            applicationIdSuffix = ".newersdk"
            manifestPlaceholders["rockboxSdkMinor"] = "99"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    compileOnly(project(":sdk"))
}
