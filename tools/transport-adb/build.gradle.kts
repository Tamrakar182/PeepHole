import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
    targetCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get())) }
}

dependencies {
    api(project(":tools:engine"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
