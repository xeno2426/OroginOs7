import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.orogin.lumenhome"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.orogin.lumenhome"
        minSdk = 29
        targetSdk = 28
        versionCode = 22
        versionName = "0.6.3-phase5"
    }

    signingConfigs {
        // Fixed debug keystore committed to this private repo so sideloaded
        // updates preserve user data across Codespace rebuilds.
        getByName("debug") {
            storeFile = rootProject.file("keystore/debug.keystore")
            storePassword = "lumenhome-debug"
            keyAlias = "lumenhome-debug"
            keyPassword = "lumenhome-debug"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            isDebuggable = true
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        viewBinding = false
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
        // Sideloaded APK intentionally targets Android 10 (API 29) for Redmi 9i / MIUI 12.
        disable += setOf("ExpiredTargetSdkVersion")
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/*.kotlin_module"
            )
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.dynamicanimation:dynamicanimation:1.0.0")
    testImplementation("junit:junit:4.13.2")
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}
