plugins {
    id("com.android.application")
}

val geckoVersion = "156.0.20260921121718"

android {
    namespace = "com.ibrahim.youtube.av1"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.ibrahim.youtube.av1"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.3"
    }

    flavorDimensions += "abi"

    productFlavors {
        create("arm64") {
            dimension = "abi"
            ndk {
                abiFilters.add("arm64-v8a")
            }
        }
        create("x64") {
            dimension = "abi"
            applicationIdSuffix = ".x64"
            ndk {
                abiFilters.add("x86_64")
            }
        }
    }

    buildTypes {
        debug {
            isDebuggable = true
        }
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    add("arm64Implementation", "org.mozilla.geckoview:geckoview-arm64-v8a:$geckoVersion")
    add("x64Implementation", "org.mozilla.geckoview:geckoview-x86_64:$geckoVersion")
}
