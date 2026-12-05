plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.voiceday.speech"
    ndkVersion = libs.versions.ndk.get()
    defaultConfig.testInstrumentationRunner = "dev.voiceday.speech.OfflineSpeechSmoke"

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }
}

dependencies {
    implementation(libs.coroutines.android)
}
