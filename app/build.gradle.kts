import com.android.build.api.variant.FilterConfiguration

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// F13: ABI 별 versionCode = 기본 versionCode × 10 + ABI 코드
val abiCodes = mapOf("arm64-v8a" to 1, "x86_64" to 2)

android {
    namespace = "io.github.gloriouslegacy.ytdownloader"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()

    defaultConfig {
        applicationId = "io.github.gloriouslegacy.ytdownloader"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.1.0"
    }

    // ABI 제한은 split include 로만(AGP 는 ndk.abiFilters 와 splits.abi 동시 지정을 거부)
    splits {
        abi {
            isEnable = true
            reset()
            include(*abiCodes.keys.toTypedArray())
            isUniversalApk = false
        }
    }

    // D14: youtubedl-android 는 네이티브 라이브러리 압축 해제가 필요(병합 매니페스트에 extractNativeLibs=true)
    packaging { jniLibs { useLegacyPackaging = true } }

    buildFeatures { compose = true }

    // D11·F11: ko/en 키 누락·초과를 빌드 실패로
    lint { error += setOf("MissingTranslation", "ExtraTranslation") }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.find { it.filterType == FilterConfiguration.FilterType.ABI }?.identifier
            val base = output.versionCode.orNull ?: 0
            output.versionCode.set(base * 10 + abiCodes.getValue(abi!!))
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":platform"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.androidx.activity.compose)

    testImplementation(libs.junit4)
    testImplementation(libs.kotlin.test)
}
