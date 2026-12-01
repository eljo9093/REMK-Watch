plugins {
    id("com.android.application")
}

android {
    namespace = "eu.remk.coaching.watchface.status"
    compileSdk = 35

    defaultConfig {
        applicationId = "eu.remk.coaching.watchface.status"
        minSdk = 33
        targetSdk = 35
        versionCode = 3830
        versionName = "38.3-status-window"
    }

    signingConfigs {
        create("remkFixed") {
            storeFile = rootProject.file("remk_watch_fixed.jks")
            storePassword = "remkwatch2026"
            keyAlias = "remkwatch"
            keyPassword = "remkwatch2026"
        }
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("remkFixed")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("remkFixed")
        }
    }
}
