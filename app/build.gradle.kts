plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.georgehalltuition.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.georgehalltuition.launcher"
        minSdk = 26
        targetSdk = 34
        versionCode = 10
        versionName = "1.8.1"
    }

    signingConfigs {
        create("release") {
            // Populated from the environment in CI (see .github/workflows/android.yml).
            // Left empty for local builds, which then produce an unsigned release.
            val ksFile = System.getenv("GHT_KEYSTORE_FILE")
            if (ksFile != null) {
                storeFile = file(ksFile)
                storeType = "PKCS12"
                storePassword = System.getenv("GHT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("GHT_KEY_ALIAS")
                keyPassword = System.getenv("GHT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sign with the stable release key when CI provides it.
            if (System.getenv("GHT_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
}
