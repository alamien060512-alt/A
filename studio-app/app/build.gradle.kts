import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val appName = providers.gradleProperty("studio.appName").get()

android {
    namespace = "app.kiln"
    compileSdk = 35

    defaultConfig {
        applicationId = providers.gradleProperty("studio.applicationId").get()
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-phase1"
        // Launcher label comes from gradle.properties, like AppBrand in :core.
        resValue("string", "app_name", appName)
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Release signing: put storeFile/storePassword/keyAlias/keyPassword in
    // keystore.properties (git-ignored). Without it the release build is signed
    // with the local debug key so it can still be installed for testing.
    val ksFile = rootProject.file("keystore.properties")
    signingConfigs {
        if (ksFile.exists()) create("release") {
            val p = Properties().apply { ksFile.inputStream().use { load(it) } }
            storeFile = rootProject.file(p.getProperty("storeFile"))
            storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias")
            keyPassword = p.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfig = if (ksFile.exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Native libs are extracted to nativeLibraryDir so llama.cpp can pick the
    // best CPU variant at runtime with dlopen().
    packaging { jniLibs { useLegacyPackaging = true } }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                // Robolectric's Android runtime jar is pre-fetched into build/robolectric-jars
                // (see docs/TEST_REPORT.md) so tests run offline.
                val jars = rootProject.layout.buildDirectory.dir("robolectric-jars").get().asFile
                if (jars.exists()) {
                    it.systemProperty("robolectric.offline", "true")
                    it.systemProperty("robolectric.dependency.dir", jars.absolutePath)
                }
                it.maxHeapSize = "3g"
                it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":llama"))
    implementation(project(":sdimage"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.jgit)
    implementation(libs.documentfile)
    implementation(libs.pdfbox)
    implementation(libs.work)
    implementation(libs.androidsvg)
    testImplementation("androidx.work:work-testing:2.9.1")
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.orgjson)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.kotlinx.coroutines.test)
}
