import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinAndroidProjectExtension
import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

val keyPropsFile = rootProject.file("key.properties")
val keyProps = Properties().apply {
    if (keyPropsFile.exists()) FileInputStream(keyPropsFile).use { load(it) }
}

val releaseVersionCode = 143
val releaseVersionName = "1.0.1"
val betaBaseVersionName = releaseVersionName.substringBeforeLast('.') + "." + (releaseVersionName.substringAfterLast('.').toIntOrNull()?.plus(1) ?: 1)
val betaVersionFile = rootProject.file("build/beta-version.properties")
val betaProps = Properties().apply {
    if (betaVersionFile.exists()) FileInputStream(betaVersionFile).use { load(it) }
}
val requestedTaskNames = gradle.startParameter.taskRequests.flatMap { it.args }.map { it.substringAfterLast(':') }
val debugApkRequested = requestedTaskNames.any { it in setOf("assembleDebug", "installDebug") }
val releaseApkRequested = "assembleRelease" in requestedTaskNames
val savedMaxVersionCode = betaProps.getProperty("versionCode")?.toIntOrNull() ?: (releaseVersionCode - 1)
val savedBetaNumber = betaProps.getProperty("betaVersion")?.toIntOrNull() ?: 0
val nextDebugVersionCode = maxOf(savedMaxVersionCode + 1, releaseVersionCode + 1)
val nextBetaNumber = savedBetaNumber + 1
if (debugApkRequested) {
    betaVersionFile.parentFile.mkdirs()
    betaVersionFile.writeText("versionCode=$nextDebugVersionCode\nbetaVersion=$nextBetaNumber\n")
} else if (releaseApkRequested) {
    betaVersionFile.parentFile.mkdirs()
    betaVersionFile.writeText("versionCode=${maxOf(savedMaxVersionCode, releaseVersionCode)}\nbetaVersion=0\n")
}
val betaVersionName = "$betaBaseVersionName-beta.$nextBetaNumber"

android {
    namespace = "com.qianjiassistant.app"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.qianjiassistant.app"
        minSdk = 30
        targetSdk = 36
        versionCode = if (debugApkRequested) nextDebugVersionCode else releaseVersionCode
        versionName = if (debugApkRequested) betaVersionName else releaseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            abiFilters += setOf("arm64-v8a") + ((project.findProperty("extraAbis") as String?)?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList())
        }
    }

    signingConfigs {
        create("qianjiSigning") {
            if (keyPropsFile.exists()) {
                storeFile = file(keyProps.getProperty("storeFile"))
                storePassword = keyProps.getProperty("storePassword")
                keyAlias = keyProps.getProperty("keyAlias")
                keyPassword = keyProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = if (keyPropsFile.exists()) signingConfigs.getByName("qianjiSigning") else signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            signingConfig = if (keyPropsFile.exists()) signingConfigs.getByName("qianjiSigning") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    testOptions {
        unitTests.all {
            it.jvmArgs("-Dfile.encoding=UTF-8")
        }
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/ASL2.0",
            )
        }
    }
}

extensions.configure<KotlinAndroidProjectExtension>("kotlin") {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.compose.ui:ui:1.13.0")
    implementation("androidx.compose.ui:ui-graphics:1.13.0")
    implementation("androidx.compose.ui:ui-tooling-preview:1.13.0")
    implementation("androidx.compose.foundation:foundation:1.13.0")
    implementation("androidx.compose.runtime:runtime:1.13.0")
    implementation("androidx.compose.runtime:runtime-saveable:1.13.0")
    debugImplementation("androidx.compose.ui:ui-tooling:1.13.0")

    implementation("top.yukonga.miuix.kmp:miuix-ui-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-preference-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-glass-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-material-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol-android:0.9.5-rc08")
    implementation("top.yukonga.miuix.kmp:miuix-nav-android:0.9.5-rc08")
    testImplementation("org.json:json:20250517")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
}
