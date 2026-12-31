import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.klibs.io.notifier)
}

kotlin {
    android {
        namespace = "np.com.manjultamrakar.peephole.ktor"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.java.get())) }
        withHostTest { isReturnDefaultValues = true }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            api(project(":sdk:peephole-core"))
            api(libs.ktor.client.core)
        }
        iosTest.dependencies {
            implementation(libs.kotlin.test.common)
            implementation(libs.ktor.client.mock)
        }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.kotlin.test)
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.okhttp)
            implementation(libs.okhttp5.mockwebserver)
        }
    }
}

mavenPublishing {
    coordinates(artifactId = "peephole-ktor")
    pom {
        name.set("Peephole Ktor")
        description.set("Ktor client plugin that streams REST, GraphQL and WebSocket traffic to the Peephole tools.")
    }
}
