plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.onebotyt.tvlauncher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.onebotyt.tvlauncher"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0-base"

        // Default PC bridge IP on the user's LAN (editable inside the app UI)
        buildConfigField("String", "DEFAULT_BRIDGE_URL", "\"http://192.168.1.12:8765\"")
        // Set to your GitHub repo once created, e.g. "onebotyt/xstream-tv-launcher"
        buildConfigField("String", "GITHUB_REPO", "\"onebotyt/xstream-tv-launcher\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
