plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.voiceday.capture"
    buildFeatures.compose = true
}

dependencies {
    implementation(project(":design"))
    implementation(project(":speech"))
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303")
}
