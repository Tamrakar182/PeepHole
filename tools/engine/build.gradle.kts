import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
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
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
}

dependencies {
    api(project(":protocol"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
