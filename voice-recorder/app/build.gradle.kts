plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.ibrahim.voicerecorder"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.ibrahim.voicerecorder"
        minSdk = 23
        targetSdk = 35
        versionCode = 10
        versionName = "4.5.1"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.documentfile:documentfile:1.0.1")
}
