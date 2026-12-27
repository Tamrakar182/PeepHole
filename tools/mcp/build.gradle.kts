import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
}

dependencies {
    implementation(project(":tools:engine"))
    implementation(project(":tools:transport-adb"))
    implementation(project(":tools:transport-hub"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}

application {
    applicationName = "peephole-mcp"
    mainClass = "np.com.manjultamrakar.peephole.mcp.MainKt"
}
