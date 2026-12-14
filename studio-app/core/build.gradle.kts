plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Target Java 17 bytecode (matches the Android app) with whatever JDK runs Gradle.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

// Generate AppBrand.kt from gradle.properties so the product name lives in one place.
val appName = providers.gradleProperty("studio.appName").get()
val brandDir = layout.buildDirectory.dir("generated/brand/kotlin")
val generateBrand by tasks.registering {
    inputs.property("appName", appName)
    outputs.dir(brandDir)
    doLast {
        val escaped = appName.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
        val out = brandDir.get().file("dev/localstudio/core/AppBrand.kt").asFile
        out.parentFile.mkdirs()
        out.writeText(
            """
            |// Generated from gradle.properties (studio.appName). Do not edit.
            |package dev.localstudio.core
            |
            |object AppBrand {
            |    const val NAME: String = "$escaped"
            |}
            |""".trimMargin()
        )
    }
}
sourceSets["main"].kotlin.srcDir(generateBrand)

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}
