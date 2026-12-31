import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.plugin.mpp.apple.XCFramework

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.klibs.io.notifier)
}

val generateVersion = tasks.register("generateVersion") {
    val version = project.version.toString()
    val dir = layout.buildDirectory.dir("generated/version")
    inputs.property("version", version)
    outputs.dir(dir)
    doLast {
        dir.get().file("LibraryVersion.kt").asFile.writeText(
            "package np.com.manjultamrakar.peephole.core\n\ninternal const val LIBRARY_VERSION = \"$version\"\n",
        )
    }
}

kotlin {
    android {
        namespace = "np.com.manjultamrakar.peephole.core"
        compileSdk = libs.versions.compileSdk.get().toInt()
        minSdk = libs.versions.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.fromTarget(libs.versions.java.get())) }
        optimization {
            consumerKeepRules.publish = true
            consumerKeepRules.file("consumer-rules.pro")
        }
        withHostTest { isReturnDefaultValues = true }
        withDeviceTest { instrumentationRunner = "androidx.test.runner.AndroidJUnitRunner" }
    }
    val xcframework = XCFramework("PeepholeCore")
    listOf(iosArm64(), iosSimulatorArm64()).forEach { target ->
        target.binaries.framework {
            baseName = "PeepholeCore"
            isStatic = true
            binaryOption("bundleId", "np.com.manjultamrakar.peephole.core")
            xcframework.add(this)
        }
    }

    compilerOptions { freeCompilerArgs.add("-Xexpect-actual-classes") }

    sourceSets {
        commonMain {
            kotlin.srcDir(generateVersion)
            dependencies { api(project(":protocol")) }
        }
        commonTest.dependencies { implementation(libs.kotlin.test.common) }
        getByName("androidHostTest").dependencies {
            implementation(libs.junit)
            implementation(libs.kotlin.test)
            implementation(libs.sqlite.jdbc)
        }
        getByName("androidDeviceTest").dependencies {
            implementation(libs.androidx.test.runner)
            implementation(libs.junit)
        }
    }
}

tasks.register<Sync>("swiftPackage") {
    from(tasks.named("assemblePeepholeCoreReleaseXCFramework").map { layout.buildDirectory.dir("XCFrameworks/release") })
    listOf("ios-arm64", "ios-arm64-simulator").forEach { slice ->
        from(rootProject.layout.projectDirectory.file("sdk/ios/PrivacyInfo.xcprivacy")) {
            into("PeepholeCore.xcframework/$slice/PeepholeCore.framework")
        }
    }
    into(rootProject.layout.projectDirectory.dir("sdk/ios/Frameworks"))
}

tasks.register<Sync>("flutterPackage") {
    from(tasks.named("assemblePeepholeCoreReleaseXCFramework").map { layout.buildDirectory.dir("XCFrameworks/release") })
    into(rootProject.layout.projectDirectory.dir("sdk/flutter/ios/peephole_flutter/Frameworks"))
}

mavenPublishing {
    coordinates(artifactId = "peephole-core")
    pom {
        name.set("Peephole Core")
        description.set("Captures events in the app and streams them to the Peephole tools.")
    }
}
