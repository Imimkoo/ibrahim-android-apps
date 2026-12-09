plugins {
    id("com.android.application")
}

val geckoVersion = "161.0.20261130185826"

android {
    namespace = "com.ibrahim.youtube.av1"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.ibrahim.youtube.av1"
        minSdk = 26
        targetSdk = 35
        versionCode = 5
        versionName = "1.0.4"
    }

    defaultConfig {
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        debug { isDebuggable = true }
        release { isMinifyEnabled = false }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation("org.mozilla.geckoview:geckoview-arm64-v8a:$geckoVersion")
}
