plugins {
    id("com.android.application")
}

android {
    namespace = "com.voiceboard.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.voiceboard.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    // Постоянный ключ подписи: новые версии ставятся поверх старой без удаления.
    signingConfigs {
        getByName("debug") {
            storeFile = file("voiceboard.keystore")
            storePassword = "voiceboard"
            keyAlias = "voiceboard"
            keyPassword = "voiceboard"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
