plugins {
    id("com.android.application")
}

android {
    namespace = "com.comtekglobal.navlights"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.comtekglobal.navlights"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1-beta"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signed with the local debug key, for installing on your own phone. A published APK needs its own
            // release key, kept out of this repository.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    lint {
        checkReleaseBuilds = false      // no lint pass on release builds, so they build offline from the Gradle cache
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
