plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.rk.sshmanager"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.rk.sshmanager"
        minSdk = 26
        targetSdk = 37
        versionCode = 6
        versionName = "1.4.1"
    }

    buildFeatures { compose = true }

    buildTypes {
        release {
            isMinifyEnabled = true
            isDebuggable = false
            proguardFiles(file("proguard-rules.pro"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    kotlin { jvmToolchain(21) }
}

dependencies {
    compileOnly(files("libs/sdk.jar"))

    compileOnly(platform("androidx.compose:compose-bom:2025.12.00"))
    compileOnly("androidx.compose.runtime:runtime")
    compileOnly("androidx.compose.ui:ui")
    compileOnly("androidx.compose.ui:ui-graphics")
    compileOnly("androidx.compose.foundation:foundation")
    compileOnly("androidx.compose.material3:material3")
    compileOnly("androidx.compose.material:material-icons-core:1.7.8")
    compileOnly("androidx.activity:activity-compose:1.12.0")
    compileOnly("androidx.core:core-ktx:1.17.0")
    compileOnly("androidx.appcompat:appcompat:1.7.1")
    compileOnly("androidx.activity:activity:1.12.0")
    compileOnly("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    compileOnly("androidx.lifecycle:lifecycle-runtime-ktx:2.10.0")
    compileOnly("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
