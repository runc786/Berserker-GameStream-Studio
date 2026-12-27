plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.aruncharak.gamestream"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.aruncharak.gamestream"
        minSdk = 28
        targetSdk = 37
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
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
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)

    // RootEncoder (GPU compositing & RTMP/RTMPS broadcast to YouTube/Twitch)
    implementation("com.github.pedroSG94.RootEncoder:library:2.8.2")
    implementation("com.github.pedroSG94.RootEncoder:extra-sources:2.8.2")

    // Media3 ExoPlayer (Receives the local RTSP/UDP stream from your PC)
    implementation("androidx.media3:media3-exoplayer:1.11.0")
    implementation("androidx.media3:media3-exoplayer-rtsp:1.11.0")

    // Google OAuth / AuthorizationClient (YouTube Sign-In)
    implementation("com.google.android.gms:play-services-auth:21.3.0")

    // HTTP & JSON for YouTube Live Streaming API calls & mask downloads
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.json:json:20240303")

    // CameraX (Front/Back Camera PiP overlay)
    val cameraXVersion = "1.4.0"
    implementation("androidx.camera:camera-core:$cameraXVersion")
    implementation("androidx.camera:camera-camera2:$cameraXVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraXVersion")
    implementation("androidx.camera:camera-view:$cameraXVersion")

    // ML Kit Face Detection (optional for automatic face-tracking masks)
    implementation("com.google.mlkit:face-detection:16.1.7")
}