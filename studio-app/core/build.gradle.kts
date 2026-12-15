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
val developer = providers.gradleProperty("studio.developer").get()
val brandDir = layout.buildDirectory.dir("generated/brand/kotlin")
val generateBrand by tasks.registering {
    inputs.property("appName", appName)
    inputs.property("developer", developer)
    outputs.dir(brandDir)
    doLast {
        val escaped = appName.replace("\\", "\\\\").replace("\"", "\\\"").replace("$", "\\$")
        val out = brandDir.get().file("app/kiln/core/AppBrand.kt").asFile
        out.parentFile.mkdirs()
        out.writeText(
            """
            |// Generated from gradle.properties (studio.appName). Do not edit.
            |package app.kiln.core
            |
            |object AppBrand {
            |    const val NAME: String = "$escaped"
            |    const val DEVELOPER: String = "$developer"
            |
            |    /** Fixed identity, added to every chat's system prompt so it cannot be edited away. */
            |    const val IDENTITY: String = "Your name is $escaped. You are an AI assistant app developed by $developer. " +
            |        "If anyone asks who or what you are, who made you, or who developed you, answer that you are $escaped, developed by $developer."
            |}
            |""".trimMargin()
        )
    }
}
sourceSets["main"].kotlin.srcDir(generateBrand)

// Generate the list of model architectures the pinned llama.cpp supports,
// straight from its source, so the compatibility registry cannot drift.
val llamaDir = rootProject.layout.projectDirectory.dir("third_party/llama.cpp")
val llamaTag = providers.gradleProperty("studio.llamaTag").get()
val runtimeDir = layout.buildDirectory.dir("generated/runtime/kotlin")
val generateRuntimeInfo by tasks.registering {
    val archFile = llamaDir.file("src/llama-arch.cpp")
    inputs.file(archFile)
    inputs.property("tag", llamaTag)
    outputs.dir(runtimeDir)
    doLast {
        val src = archFile.asFile.readText()
        val block = src.substringAfter("LLM_ARCH_NAMES = {").substringBefore("};")
        val names = Regex("""\{\s*LLM_ARCH_\w+\s*,\s*"([^"]+)"\s*\}""").findAll(block)
            .map { it.groupValues[1] }.filter { it != "(unknown)" }.toSortedSet()
        check(names.size > 20) { "Could not parse architectures from llama-arch.cpp" }
        val out = runtimeDir.get().file("app/kiln/core/LlamaRuntime.kt").asFile
        out.parentFile.mkdirs()
        out.writeText(buildString {
            appendLine("// Generated from third_party/llama.cpp/src/llama-arch.cpp. Do not edit.")
            appendLine("package app.kiln.core")
            appendLine()
            appendLine("object LlamaRuntime {")
            appendLine("    const val VERSION: String = \"llama.cpp $llamaTag\"")
            appendLine("    val ARCHITECTURES: Set<String> = setOf(")
            names.forEach { appendLine("        \"$it\",") }
            appendLine("    )")
            appendLine("}")
        })
    }
}
sourceSets["main"].kotlin.srcDir(generateRuntimeInfo)

dependencies {
    implementation(libs.kotlinx.coroutines.core)
    // Android ships org.json; the JVM tests need the jar.
    compileOnly(libs.orgjson)
    testImplementation(libs.orgjson)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}
