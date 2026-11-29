plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val rockboxSdk = "1.0.0"

android {
    namespace = "com.example.rockboxplugin"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.rockboxplugin"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        manifestPlaceholders["rockboxSdkMajor"] = rockboxSdk.split(".")[0]
        manifestPlaceholders["rockboxSdkMinor"] = rockboxSdk.split(".")[1]
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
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
    compileOnly("app.dippd.rockbox:sdk:$rockboxSdk")
}
