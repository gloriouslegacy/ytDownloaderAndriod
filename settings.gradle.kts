pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal() // detekt·ktlint-gradle 플러그인
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral() // youtubedl-android(io.github.junkfood02.youtubedl-android)도 여기
    }
}

rootProject.name = "ytDownloaderAndroid"
include(":core", ":platform", ":app")
