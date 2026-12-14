import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

val secretProps = Properties().apply {
    listOf("keystore.properties", "local.properties").forEach { name ->
        val f = rootProject.file(name)
        if (f.isFile) f.inputStream().use(::load)
    }
}
val rawQWeatherKey = (secretProps.getProperty("qweather.apiKey")
    ?: System.getenv("QWEATHER_API_KEY")
    ?: "").trim()
val qwPlainBytes = rawQWeatherKey.toByteArray(Charsets.UTF_8)
val qwMaskBytes = IntArray(qwPlainBytes.size) { i -> ((i * 73 + 0x5A) and 0xFF) }
val qwEncodedBytes = IntArray(qwPlainBytes.size) { i ->
    (qwPlainBytes[i].toInt() and 0xFF) xor qwMaskBytes[i]
}
val qwDataLiteral = "new int[]{${qwEncodedBytes.joinToString(",")}}"
val qwMaskLiteral = "new int[]{${qwMaskBytes.joinToString(",")}}"

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.openschedule.feature.home"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        buildConfigField("int[]", "QW_DATA", qwDataLiteral)
        buildConfigField("int[]", "QW_MASK", qwMaskLiteral)
    }

    buildFeatures {
        compose = true
        buildConfig = true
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
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:ui"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
}
