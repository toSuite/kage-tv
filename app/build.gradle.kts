import java.security.KeyStore

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val appVersionName = (System.getenv("KAGE_VERSION_NAME") ?: "dev").ifBlank { "dev" }
val appVersionCode = (System.getenv("KAGE_VERSION_CODE") ?: "1").toIntOrNull() ?: 1

android {
    namespace = "com.tosuite.kagetv"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tosuite.kagetv"
        minSdk = 26
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "REPO_URL", "\"https://github.com/toSuite/kage-tv\"")
    }

    signingConfigs {
        val ksPath = System.getenv("SIGNING_KEYSTORE_PATH").orEmpty()
        val ksPwd = System.getenv("SIGNING_STORE_PASSWORD").orEmpty()
        if (ksPath.isNotBlank() && file(ksPath).exists()) {
            val resolvedAlias = runCatching {
                val ks = KeyStore.getInstance("PKCS12")
                file(ksPath).inputStream().use { ks.load(it, ksPwd.toCharArray()) }
                val envAlias = System.getenv("SIGNING_KEY_ALIAS").orEmpty()
                if (envAlias.isNotBlank() && ks.containsAlias(envAlias)) envAlias
                else ks.aliases().nextElement()
            }.getOrElse { System.getenv("SIGNING_KEY_ALIAS").orEmpty() }

            create("release") {
                storeFile = file(ksPath)
                storePassword = ksPwd
                keyAlias = resolvedAlias
                keyPassword = System.getenv("SIGNING_KEY_PASSWORD")
                storeType = "PKCS12"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.findByName("release")
                ?: signingConfigs.getByName("debug")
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
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:1.0.0")

    // Media3 (ExoPlayer) - hardware-first video + FFmpeg audio fallback (DTS/TrueHD/AC3/EAC3)
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.5.0")
    implementation("org.jellyfin.media3:media3-ffmpeg-decoder:1.5.0+1")

    // Networking, JSON, and lightweight image loading
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    testImplementation("junit:junit:4.13.2")
}
