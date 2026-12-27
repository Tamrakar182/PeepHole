import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.vanniktech.publish)
}

kotlin {
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.protocolJava.get())) }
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
