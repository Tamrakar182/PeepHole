import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.klibs.io.notifier)
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.fromTarget(libs.versions.protocolJava.get()))
            apiVersion.set(KotlinVersion.fromVersion(libs.versions.ideKotlinApi.get()))
        }
    }
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonTest.dependencies { implementation(libs.kotlin.test.common) }
    }
}

mavenPublishing {
    coordinates(artifactId = "peephole-protocol")
    pom {
        name.set("Peephole Protocol")
        description.set("Wire protocol shared by the Peephole app libraries and the Peephole tools.")
    }
}
