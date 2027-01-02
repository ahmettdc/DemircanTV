// Tablet (stage 1) and TV (stage 2) share this one app; the shared logic lives in :core.
// Kotlin is built in since AGP 9, so no org.jetbrains.kotlin.android plugin here.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Release signing comes from GitHub Secrets (see .github/workflows/build.yml). Never commit a keystore.
val keystorePath = providers.environmentVariable("DEMIRCANTV_KEYSTORE")

/** An environment variable, or null when it is missing or blank (an unset GitHub secret arrives as ""). */
fun env(name: String): String? = providers.environmentVariable(name).orNull?.takeIf { it.isNotBlank() }

android {
    namespace = "com.demircantv.app"
    // Compose 1.13 and Coil 3.7 need compileSdk 37.1 or later. This only affects compiling, not which devices it runs on.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.demircantv.app"
        minSdk = 30 // the TV: Philips 55PUS8057, Android TV 11
        targetSdk = 36 // the tablet: Galaxy Tab S11 Ultra, Android 16
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "0.1.0"
        // CI puts this next to the signed APK of every main build (see .github/workflows/build.yml).
        buildConfigField("String", "UPDATE_INFO_URL", "\"https://github.com/ahmettdc/DemircanTV/releases/download/son-surum/surum.json\"")
        // Both devices are ARM (the TV may run 32-bit); leaving out x86 keeps FFmpeg's size in check.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    signingConfigs {
        create("release") {
            if (keystorePath.isPresent) {
                storeFile = file(keystorePath.get())
                val storePass = env("DEMIRCANTV_KEYSTORE_PASSWORD")
                storePassword = storePass
                // The alias is not secret; PKCS12 keystores use one password for the store and the key.
                keyAlias = env("DEMIRCANTV_KEY_ALIAS") ?: "demircantv"
                keyPassword = env("DEMIRCANTV_KEY_PASSWORD") ?: storePass
            }
        }
    }

    buildTypes {
        debug {
            // Installs next to the release build as "DemircanTV Dev".
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = false
            if (keystorePath.isPresent) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // targetSdk follows the tablet (Android 16, API 36); raise it after testing on a newer Android.
        disable += "OldTargetApi"
        // Sideloaded on two ARM devices only; x86 would add FFmpeg's size for no device (see abiFilters).
        disable += "ChromeOsAbiSupport"
        // minSdk is the TV's Android 11 (API 30): a newer call or constant without a version check must fail CI.
        error += listOf("NewApi", "InlinedApi")
    }

    testOptions {
        // Robolectric runs the app on the JVM: a launch test without a device or emulator.
        unitTests.isIncludeAndroidResources = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(project(":core"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.zxing.core)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)

    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.datasource.okhttp)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
    implementation(libs.nextlib.media3ext)

    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)

    testImplementation(libs.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
}
