plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.voiceday.setup"
    buildFeatures.compose = true
}

dependencies {
    implementation(project(":design"))
    implementation(project(":calendar"))
    implementation(libs.androidx.core)
}
