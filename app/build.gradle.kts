import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.loopyluci.keyforge.voice"
    compileSdk = 35

    // Release signing: read keystore.properties (gitignored) locally, or from
    // environment variables in CI (KEYSTORE_FILE / KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD).
    val props = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }
    val storeFileProp = System.getenv("KEYSTORE_FILE") ?: props.getProperty("storeFile")
    val storePassProp = System.getenv("KEYSTORE_PASSWORD") ?: props.getProperty("storePassword")
    val aliasProp = System.getenv("KEY_ALIAS") ?: props.getProperty("keyAlias")
    val keyPassProp = System.getenv("KEY_PASSWORD") ?: props.getProperty("keyPassword")

    signingConfigs {
        create("release") {
            if (storeFileProp != null && storePassProp != null && aliasProp != null && keyPassProp != null) {
                storeFile = rootProject.file(storeFileProp)
                storePassword = storePassProp
                keyAlias = aliasProp
                keyPassword = keyPassProp
            }
        }
    }

    defaultConfig {
        applicationId = "io.loopyluci.keyforge.voice"
        minSdk = 26
        targetSdk = 35
        versionCode = 7
        versionName = "0.1.6"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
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
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("com.xdcobra.sherpa:sherpa-onnx:2.0.1-1")
    implementation("org.apache.commons:commons-compress:1.27.1")
    testImplementation("junit:junit:4.13.2")
}