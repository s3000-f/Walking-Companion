plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.soroushfathi.walkingcompanion.mobile"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // Same id and signing key as the watch app: the Data Layer only connects apps that match on both.
        applicationId = "com.soroushfathi.walkingcompanion"
        minSdk = 33
        targetSdk = 37
        versionCode = 2
        versionName = "1.1"
    }

    // Same release key as the watch app (see app/build.gradle.kts).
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
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(platform(libs.compose.bom))
    implementation(libs.activity.compose)
    implementation(libs.phone.material3)
    implementation(libs.phone.icons)
    implementation(libs.ui)
    implementation(libs.ui.graphics)
    implementation(libs.ui.tooling.preview)
    debugImplementation(libs.ui.tooling)
}
