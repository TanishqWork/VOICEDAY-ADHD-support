plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val relayUrl = providers.gradleProperty("voicedayRelayUrl")
    .orElse(providers.environmentVariable("VOICEDAY_RELAY_URL")).orElse("").get().trim()
val relayToken = providers.environmentVariable("VOICEDAY_RELAY_TOKEN").orElse("").get().trim()
val localNetworkResources = providers.gradleProperty("voicedayLocalNetworkResources").orNull
require(relayUrl.isEmpty() || uri(relayUrl).let {
    it.scheme == "https" && it.host != null && it.rawUserInfo == null && it.rawFragment == null && it.rawQuery == null
}) { "voicedayRelayUrl must be an HTTPS URL for the capture endpoint." }
require(relayToken.isEmpty() || relayToken.matches(Regex("[0-9a-f]{64}"))) {
    "Generate the VoiceDay relay token with secrets.token_hex(32)."
}

android {
    namespace = "dev.voiceday.app"
    compileSdk = 36
    ndkVersion = libs.versions.ndk.get()

    defaultConfig {
        applicationId = "dev.voiceday.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 16
        versionName = "0.9.4"
        buildConfigField("String", "VOICEDAY_RELAY_URL", "\"$relayUrl\"")
        buildConfigField("String", "VOICEDAY_RELAY_TOKEN", "\"$relayToken\"")
    }

    buildTypes {
        create("emulator") {
            initWith(getByName("debug"))
            matchingFallbacks += "debug"
            applicationIdSuffix = ".emulator"
            versionNameSuffix = "-emulator"
            buildConfigField("String", "VOICEDAY_RELAY_URL", "\"http://10.0.2.2:8765/capture\"")
            buildConfigField("String", "VOICEDAY_RELAY_TOKEN", "\"\"")
        }
    }

    sourceSets.getByName("debug") {
        localNetworkResources?.let { res.setSrcDirs(listOf(file(it))) }
    }

    buildFeatures.buildConfig = true
    buildFeatures.compose = true
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val checkPhoneRelay = tasks.register("checkPhoneRelay") {
    doLast {
        val host = relayUrl.takeIf { it.isNotEmpty() }?.let { uri(it).host }
        check(host != null && host.lowercase() !in setOf("localhost", "10.0.2.2", "0.0.0.0", "[::1]") &&
            !host.startsWith("127.")) {
            "Set voicedayRelayUrl to a reachable HTTPS capture endpoint to package a phone build. " +
                "Use :app:assembleEmulator for the local emulator."
        }
        check(relayToken.isNotEmpty()) { "Set the private capture server's VOICEDAY_RELAY_TOKEN for the phone build." }
    }
}

tasks.matching { it.name in setOf("packageDebug", "packageRelease", "packageReleaseBundle") }.configureEach {
    dependsOn(checkPhoneRelay)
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
