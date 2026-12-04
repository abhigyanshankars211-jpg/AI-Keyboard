plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.aikeyboard"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aikeyboard"
        minSdk = 23
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        val firebaseApiKey = System.getenv("FIREBASE_WEB_API_KEY") ?: ""
        val backendBaseUrl = System.getenv("BACKEND_BASE_URL") ?: "https://ai-keyboard-opal.vercel.app"
        buildConfigField("String", "FIREBASE_WEB_API_KEY", "\"${firebaseApiKey.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
        buildConfigField("String", "BACKEND_BASE_URL", "\"${backendBaseUrl.replace("\\", "\\\\").replace("\"", "\\\"")}\"")
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
