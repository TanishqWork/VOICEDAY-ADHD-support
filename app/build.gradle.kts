plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "dev.voiceday.app"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "dev.voiceday.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 11
        versionName = "0.8.1"
    }

    buildFeatures.compose = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":design"))
    implementation(project(":setup"))
    implementation(project(":capture"))
    implementation(project(":reminders"))
    implementation(project(":today"))
    implementation(project(":clock"))
    implementation(project(":calendar"))
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle)
    implementation(libs.coroutines.android)
}
