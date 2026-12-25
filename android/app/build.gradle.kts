plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "run.bespex.maillet"
    compileSdk = 36

    defaultConfig {
        applicationId = "run.bespex.maillet"
        minSdk = 33
        targetSdk = 36
        versionCode = 10
        versionName = "0.4.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The release key is never in the repository: its path and passwords come from the environment
    // (the CI secrets, or ~/.config/maillet-dev/release.env loaded by hand). Without them the
    // release build stays unsigned.
    val keystore = System.getenv("MAILLET_KEYSTORE")
    signingConfigs {
        if (keystore != null) create("release") {
            storeFile = file(keystore)
            storePassword = System.getenv("MAILLET_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("MAILLET_KEY_ALIAS")
            keyPassword = System.getenv("MAILLET_KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.findByName("release")
        }
        // A test build says which commit it is from: 0.4.0-a1b2c3d, with a + for changes not committed
        debug {
            val commit = providers.exec {
                commandLine("git", "describe", "--always", "--exclude=*", "--abbrev=7", "--dirty=+")
                isIgnoreExitValue = true
            }.standardOutput.asText.get().trim()
            if (commit.isNotEmpty()) versionNameSuffix = "-$commit"
        }
    }

    buildFeatures { compose = true }

    // The cases shared with the desktop, to be judged by the regular expressions of Android as well.
    sourceSets.getByName("androidTest").assets.srcDir("../mailcore/src/test/resources")

    packaging {
        resources {
            // Jakarta Mail and Activation bring the same licence and service files.
            excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.md")
        }
    }
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":mailcore"))
    val compose = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(compose)
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
}
