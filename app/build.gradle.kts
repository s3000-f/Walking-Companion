plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.soroushfathi.walkingcompanion"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.soroushfathi.walkingcompanion"
        minSdk = 34
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"

    }

    // Release key lives outside the repo: paths and passwords come from ~/.gradle/gradle.properties
    // (WALKING_STORE_FILE, WALKING_STORE_PASSWORD, WALKING_KEY_ALIAS, WALKING_KEY_PASSWORD).
    // Without them, release builds are simply unsigned, so anyone can still clone and build.
    val releaseStoreFile = providers.gradleProperty("WALKING_STORE_FILE").orNull
    signingConfigs {
        if (releaseStoreFile != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = providers.gradleProperty("WALKING_STORE_PASSWORD").get()
                keyAlias = providers.gradleProperty("WALKING_KEY_ALIAS").get()
                keyPassword = providers.gradleProperty("WALKING_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
            }
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    useLibrary("wear-sdk")
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling)
    implementation(libs.core.splashscreen)
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    implementation(libs.wear)
    implementation(libs.wear.ongoing)
    implementation(libs.health.services)
    implementation(libs.serialization.json)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.ui.test.junit4)
    debugImplementation(libs.ui.test.manifest)
    debugImplementation(libs.ui.tooling)
}