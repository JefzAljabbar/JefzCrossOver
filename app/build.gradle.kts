plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.jefz.crossover"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.jefz.crossover"
        minSdk = 26
        targetSdk = 34
        versionCode = 15
        versionName = "1.5.7"
    }

    // Keystore tetap (ada di repo) supaya setiap build punya tanda tangan sama
    // dan APK baru bisa menimpa yang lama tanpa uninstall.
    signingConfigs {
        create("jefz") {
            storeFile = file("../jefz.keystore")
            storePassword = "jefz123456"
            keyAlias = "jefz"
            keyPassword = "jefz123456"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("jefz")
        }
        debug {
            signingConfig = signingConfigs.getByName("jefz")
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

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.11.0")
}
