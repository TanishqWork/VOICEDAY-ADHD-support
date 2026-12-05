plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.kapt)
}

android {
    namespace = "dev.voiceday.reminders"
}

kapt {
    arguments {
        arg("room.schemaLocation", "${projectDir}/schemas")
    }
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    kapt(libs.room.compiler)
}
