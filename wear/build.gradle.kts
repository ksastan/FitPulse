plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.fitpulse.watch"
    sourceSets["main"].java.srcDir("../shared/src/main/java")
    compileSdk = 35
    defaultConfig {
        applicationId = "com.fitpulse.app"
        minSdk = 30
        targetSdk = 34
        versionCode = providers.environmentVariable("GITHUB_RUN_NUMBER").orNull?.toInt()?.let { 1_000_000 + it } ?: 12
        versionName = "2.8.0"
    }
    buildTypes {
        create("preview") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".preview"
            matchingFallbacks += "debug"
            resValue("string", "watch_label", "FitPulse Тест")
        }
        getByName("debug") { resValue("string", "watch_label", "FitPulse") }
        getByName("release") {
            applicationIdSuffix = ".stable"
            resValue("string", "watch_label", "FitPulse Stable")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("com.google.guava:guava:33.3.1-android")
    implementation("androidx.health:health-services-client:1.0.0")
    implementation("com.google.android.gms:play-services-wearable:19.0.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
