plugins {
    `maven-publish`
    alias(libs.plugins.android.library)
}

val sdkMajor = providers.gradleProperty("rockboxSdkMajor").get()
val sdkMinor = providers.gradleProperty("rockboxSdkMinor").get()

android {
    namespace = "app.dippd.rockbox.sdk.okhttp"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 26
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":sdk"))
    api(libs.okhttp)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "app.dippd.rockbox"
            artifactId = "sdk-okhttp"
            version = "$sdkMajor.$sdkMinor.0"
            afterEvaluate { from(components["release"]) }
        }
    }
    repositories {
        maven {
            name = "build"
            url = uri(rootProject.layout.buildDirectory.dir("sdk-repo"))
        }
    }
}
