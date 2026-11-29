plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

// Session logic, history storage and the timer service used by both the watch (:app) and phone (:mobile) apps.
android {
    namespace = "com.soroushfathi.walkingcompanion.shared"
    compileSdk {
        version = release(37)
    }
    defaultConfig {
        minSdk = 33
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    api(libs.serialization.json)
    api(libs.coroutines.android)
    api(libs.play.services.wearable)
    implementation(libs.core)
    testImplementation(libs.junit)
}
