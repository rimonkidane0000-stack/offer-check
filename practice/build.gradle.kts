plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

// Two small practice apps from one set of code. Their package names contain
// "lyft" and "uber", so Offer Check treats their screens like the real apps.
android {
    namespace = "app.offercheck.practice"
    compileSdk = 34

    defaultConfig {
        minSdk = 26
        targetSdk = 34
        versionCode = buildNumber
        versionName = "1.$buildNumber"
    }

    // The same fixed key as the main app, so a new build installs over the old one.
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

    flavorDimensions += "brand"
    productFlavors {
        create("lyft") {
            dimension = "brand"
            applicationId = "app.offercheck.practice.lyft"
            manifestPlaceholders["appLabel"] = "Practice Lyft"
        }
        create("uber") {
            dimension = "brand"
            applicationId = "app.offercheck.practice.uber"
            manifestPlaceholders["appLabel"] = "Practice Uber"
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
