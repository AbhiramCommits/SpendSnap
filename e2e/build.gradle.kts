plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.ktlint)
}

// Drives the installed app from outside, with the real database, WorkManager and server.
android {
    namespace = "com.spendsnap.e2e"
    compileSdk = 34
    targetProjectPath = ":app"
    experimentalProperties["android.experimental.self-instrumenting"] = true

    defaultConfig {
        minSdk = 29
        targetSdk = 34
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["apiUrl"] = providers.gradleProperty("spendsnap.apiUrl").getOrElse("")
        testInstrumentationRunnerArguments["apiToken"] = providers.gradleProperty("spendsnap.apiToken").getOrElse("")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

ktlint { android.set(true) }

dependencies {
    implementation(libs.androidx.test.junit)
    implementation(libs.androidx.test.runner)
    implementation(libs.androidx.uiautomator)
    implementation(libs.truth)
}
