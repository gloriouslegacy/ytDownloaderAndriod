plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.gloriouslegacy.ytdownloader.platform"
    compileSdk = libs.versions.compileSdk.get().toInt()

    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
    }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.androidx.core.ktx)
}
