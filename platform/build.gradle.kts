plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.gloriouslegacy.ytdownloader.platform"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()

    defaultConfig {
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // D14: APK 에 든 yt-dlp 판 = gradle/ytdlp.version 첫 줄(LibraryTools apkYtDlpVersion)
        val apkYtDlp =
            rootProject
                .file("gradle/ytdlp.version")
                .readLines()
                .first()
                .trim()
        buildConfigField("String", "YTDLP_VERSION", "\"$apkYtDlp\"")
    }

    buildFeatures { buildConfig = true }

    // D14: 계측 테스트 APK 도 네이티브 라이브러리 압축 해제(nativeLibraryDir 의 libpython·libqjs 실행)
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.youtubedl.library)
    implementation(libs.youtubedl.ffmpeg)
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
