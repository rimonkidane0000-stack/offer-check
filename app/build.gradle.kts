plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "12").toInt()

android {
    namespace = "app.offercheck"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.offercheck"
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "0.3.$buildNumber"
    }

    // One fixed key, so every new build installs over the old one and keeps
    // the driver's settings. This is a private app shared as a file.
    signingConfigs {
        create("shared") {
            storeFile = rootProject.file("signing/offercheck-debug.jks")
            storePassword = "offercheck"
            keyAlias = "offercheck"
            keyPassword = "offercheck"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("shared")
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
    implementation(project(":core"))
    // On-device text reading, used only for Uber offers, which are read from a snapshot of the screen.
    implementation("com.google.mlkit:text-recognition:16.0.1")
}
