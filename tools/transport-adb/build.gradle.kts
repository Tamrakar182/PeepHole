import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
    targetCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get()))
        apiVersion.set(KotlinVersion.fromVersion(libs.versions.ideKotlinApi.get()))
    }
}

dependencies {
    api(project(":tools:engine"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
