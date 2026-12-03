import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    // AGP 9 ships built-in Kotlin support; applying org.jetbrains.kotlin.android is an error.
    alias(libs.plugins.kotlin.compose)
}

/**
 * Release signing material lives **outside** the repository, in `keystore.properties` at the
 * project root (git-ignored). Without it a release build is produced unsigned, which keeps a clean
 * clone buildable without shipping a key.
 *
 * This has to sit after `plugins {}` — Gradle only allows imports, `buildscript` and
 * `pluginManagement` before that block.
 */
val keystoreProps: Properties? = rootProject.file("keystore.properties")
    .takeIf { it.exists() }
    ?.let { file -> Properties().apply { file.inputStream().use { load(it) } } }

android {
    namespace = "dev.cooler.control"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.cooler.control"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
        vectorDrawables { useSupportLibrary = true }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps != null) {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    /**
     * Two flavours, one boundary:
     *
     *  - `open`        — everything in this repository. Vendor code is a stub that reports
     *                    "protocol not included"; a clean clone always builds.
     *  - `proprietary` — additionally compiles `src/proprietary/`, which is git-ignored and
     *                    holds the real per-brand protocol implementations.
     *
     * Nothing brand-specific lives in `src/main`; the shared code only knows the semantic
     * interface in `dev.cooler.control.protocol`.
     */
    flavorDimensions += "vendor"
    productFlavors {
        create("open") {
            dimension = "vendor"
            isDefault = true
            versionNameSuffix = "-open"
        }
        create("proprietary") {
            dimension = "vendor"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Unsigned when no local keystore is configured; never fall back to the debug key.
            if (keystoreProps != null) signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlin {
        jvmToolchain(21)
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.ui.tooling.preview)
    // HSV colour wheel + brightness/alpha sliders for the lighting colour picker.
    implementation(libs.colorpicker.compose)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
}
