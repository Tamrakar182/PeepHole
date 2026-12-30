import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
    targetCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get())) }
}

dependencies {
    implementation(project(":tools:engine"))
    implementation(project(":tools:transport-adb"))
    implementation(project(":tools:transport-hub"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}

application {
    applicationName = "peephole-bridge"
    mainClass = "np.com.manjultamrakar.peephole.bridge.MainKt"
}
