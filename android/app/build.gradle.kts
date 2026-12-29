import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Garmin's simulator over adb instead of a real watch: -PgarminSimulator
val simulator = providers.gradleProperty("garminSimulator").isPresent
val signing = rootDir.resolve("../.private/android.properties")

android {
    namespace = "com.remydevbio.runpath"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.remydevbio.runpath"
        minSdk = 26
        targetSdk = 37
        versionCode = 5
        versionName = "0.4.0"
        buildConfigField("boolean", "GARMIN_SIMULATOR", "$simulator")
    }
    signingConfigs {
        if (signing.exists()) create("own") {
            val p = Properties().apply { signing.inputStream().use { load(it) } }
            storeFile = rootDir.resolve("../.private/android.jks")
            storePassword = p.getProperty("password")
            keyAlias = "runpath"
            keyPassword = p.getProperty("password")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("own")
            ndk { abiFilters += if (simulator) listOf("x86_64") else listOf("arm64-v8a", "armeabi-v7a") }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.maplibre)
    implementation(libs.okhttp)
    implementation(libs.garmin.connectiq)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
