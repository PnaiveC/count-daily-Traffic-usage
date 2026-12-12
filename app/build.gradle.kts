import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingProperties = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.example.dailytraffic"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.example.dailytraffic"
        minSdk = 23
        targetSdk = 36
        versionCode = 5
        versionName = "0.5.0"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        create("dailyTraffic") {
            storeFile = file(System.getProperty("user.home") + "/Documents/Sign Cipher/DailyTraffic")
            keyAlias = "key0"
            storePassword = signingProperties.getProperty("dailyTraffic.storePassword").orEmpty()
            keyPassword = signingProperties.getProperty("dailyTraffic.keyPassword") ?: storePassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("dailyTraffic")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
}

val checkReleasePassword by tasks.registering {
    doLast {
        check(!signingProperties.getProperty("dailyTraffic.storePassword").isNullOrEmpty()) {
            "Set dailyTraffic.storePassword in local.properties"
        }
    }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach {
    dependsOn(checkReleasePassword)
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
