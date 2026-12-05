plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "dev.voiceday.calendar"
}

dependencies {
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
