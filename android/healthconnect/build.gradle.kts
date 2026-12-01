// Health Connect permissions, NutritionRecord write/read, changes sync. WBS I-6.
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "app.snackshot.healthconnect"
    compileSdk {
        version = release(37) { minorApiLevel = 2 } // Compose 1.13 needs 37.1+
    }
    defaultConfig {
        minSdk = 28
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":domain"))
    api(libs.health.connect.client)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.core)
}
