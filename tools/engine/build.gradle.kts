import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
    targetCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
}

val generateVersion = tasks.register("generateVersion") {
    val version = project.version.toString()
    val dir = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(dir)
    doLast {
        dir.get().file("ToolsVersion.kt").asFile.writeText(
            "package np.com.manjultamrakar.peephole.engine\n\nconst val TOOLS_VERSION = \"$version\"\n",
        )
    }
}

kotlin {
    sourceSets.main { kotlin.srcDir(generateVersion) }
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get()))
        apiVersion.set(KotlinVersion.fromVersion(libs.versions.ideKotlinApi.get()))
    }
}

dependencies {
    api(project(":protocol"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
