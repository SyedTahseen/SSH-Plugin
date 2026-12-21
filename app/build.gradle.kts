plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val pluginVersion: String =
    Regex(""""version"\s*:\s*"([^"]+)"""").find(rootProject.file("manifest.json").readText())?.groupValues?.get(1)
        ?: error("manifest.json has no version")

val pluginVersionCode: Int =
    pluginVersion.split(".", "-", "+").take(3).map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        .let { (it.getOrElse(0) { 0 } * 10000) + (it.getOrElse(1) { 0 } * 100) + it.getOrElse(2) { 0 } }

android {
    namespace = "com.rk.sshmanager"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.rk.sshmanager"
        minSdk = 26
        targetSdk = 37
        versionCode = pluginVersionCode
        versionName = pluginVersion
    }

    buildFeatures { compose = true }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        resources.excludes += listOf(
            "META-INF/versions/**",
            "META-INF/*.version",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*",
            "META-INF/DEPENDENCIES",
            "META-INF/AL2.0",
            "META-INF/LGPL2.1",
            "META-INF/proguard/**",
            "DebugProbesKt.bin",
            "kotlin-tooling-metadata.json",
            "org/bouncycastle/**",
        )
    }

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
}

kotlin { jvmToolchain(21) }

dependencies {
    compileOnly(files("libs/sdk.jar"))
    compileOnly("com.mohamedrejeb.dnd:compose-dnd:0.4.0")

    implementation("com.github.mwiede:jsch:2.27.7")
    implementation("org.bouncycastle:bcprov-jdk18on:1.83")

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
