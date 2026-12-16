import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

val odaqProxyBaseUrl: String = localProps.getProperty(
    "ODAQ_PROXY_BASE_URL",
    "https://odaq-maps-api.designemin.workers.dev"
)
val updateManifestUrl: String = localProps.getProperty(
    "ODAQ_UPDATE_MANIFEST_URL",
    "https://designemin.github.io/odaq-maps/api/update.json"
)

android {
    namespace = "com.odaq.maps"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.odaq.maps"
        minSdk = 26
        targetSdk = 35
        versionCode = 30500
        versionName = "3.5.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }

        buildConfigField("String", "ODAQ_PROXY_BASE_URL", "\"$odaqProxyBaseUrl\"")
        buildConfigField("String", "UPDATE_MANIFEST_URL", "\"$updateManifestUrl\"")
        buildConfigField("String", "APP_USER_AGENT", "\"ODAQMaps/3.3.0 (com.odaq.maps; Android)\"")
    }

    signingConfigs {
        create("release") {
            val keystoreFile = rootProject.file("../signing/odaq-maps-release.jks")
            storeFile = keystoreFile
            storePassword = System.getenv("ODAQ_KEYSTORE_PASS") ?: "ODAQMapsRelease2026!"
            keyAlias = System.getenv("ODAQ_KEY_ALIAS") ?: "odaq_maps_release"
            keyPassword = System.getenv("ODAQ_KEY_PASS") ?: "ODAQMapsRelease2026!"
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    // Core Android & Lifecycle
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // Jetpack Compose BOM
    val composeBom = platform("androidx.compose:compose-bom:2024.10.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material3:material3-window-size-class")
    implementation("androidx.compose.material:material-icons-extended")

    // Adaptive Foldable / Tablet / DeX support
    implementation("androidx.window:window:1.3.0")

    // MapLibre Native Android SDK (BSD-2-Clause, OpenGL ES for maximum phone/tablet/DeX compatibility)
    implementation("org.maplibre.gl:android-sdk-opengl:11.13.5")

    // Room SQLite (Favorites, History, Offline POIs, Offline Road Graph, Trip Stats, Traffic Cache)
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Networking & Serialization
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Secure API Key & Preferences Storage
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    // Unit Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
