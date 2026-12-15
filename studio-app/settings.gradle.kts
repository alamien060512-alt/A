pluginManagement {
    repositories {
        // Google's mirror of Maven Central first: Central rate-limits bursts (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        // Google's mirror of Maven Central first: Central rate-limits bursts (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2/")
        google()
        mavenCentral()
    }
}

rootProject.name = "studio-app"

// :core is plain Kotlin/JVM: product rules (navigation, capability states,
// settings definitions, feature matrix). It builds and tests anywhere a JDK
// exists, with no Android SDK.
include(":core")

// :app needs the Android SDK. It is included only when one is configured,
// so `./gradlew :core:test` still works on machines without the SDK.
val localProps = file("local.properties")
val sdkFromLocal = localProps.takeIf { it.exists() }
    ?.readLines()
    ?.firstOrNull { it.trim().startsWith("sdk.dir=") }
    ?.substringAfter("=")
    ?.trim()
val sdkDir = sdkFromLocal ?: System.getenv("ANDROID_HOME") ?: System.getenv("ANDROID_SDK_ROOT")
if (sdkDir != null && file(sdkDir).exists()) {
    include(":app", ":llama", ":sdimage")
} else {
    logger.lifecycle("Android SDK not found: building :core only. Set ANDROID_HOME or sdk.dir in local.properties to build :app.")
}
