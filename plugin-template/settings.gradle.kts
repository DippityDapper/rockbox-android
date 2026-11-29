pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        mavenLocal()
        providers.gradleProperty("rockboxSdkRepo").orNull?.let { maven { url = uri(it) } }
    }
}

rootProject.name = "rockbox-plugin"
include(":plugin")
