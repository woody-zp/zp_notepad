plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.example.stockslive"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.example.stockslive"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "0.0.11-r10"
        val url = (project.findProperty("stockslive.url") as String?) ?: "http://192.168.1.100:8099/"
        buildConfigField("String", "DEFAULT_URL", "\"$url\"")
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}
