import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "com.openschedule.plugin.hzau.utilities"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.openschedule.plugin.hzau.utilities"
        minSdk = 26
        targetSdk = 37
        versionCode = 4
        versionName = "2.2.0"
    }

    sourceSets {
        getByName("main") {
            kotlin.directories.add("../hzau-shared/src/main/java")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    compileOnly(project(":core:plugin-sdk"))
}
