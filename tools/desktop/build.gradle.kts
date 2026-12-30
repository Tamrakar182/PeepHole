import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose)
    alias(libs.plugins.compose.compiler)
}

repositories {
    google()
    mavenCentral()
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
    implementation(project(":tools:mcp"))
    implementation(libs.compose.foundation)
    implementation(libs.compose.ui)
    implementation(libs.compose.resources)
    implementation(libs.compose.material3)
    implementation(libs.jna)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.compose.ui.test)
}

compose.resources { packageOfResClass = "np.com.manjultamrakar.peephole.desktop.resources" }

compose.desktop {
    application {
        mainClass = "np.com.manjultamrakar.peephole.desktop.MainKt"
        jvmArgs("--enable-native-access=ALL-UNNAMED")
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Peephole"
            packageVersion = project.version.toString()
            description = "Network and database inspector for mobile apps"
            vendor = "Manjul Tamrakar"
            modules("java.instrument", "jdk.unsupported")
            macOS {
                bundleID = "np.com.manjultamrakar.peephole.desktop"
                packageVersion = project.version.toString().replaceFirst(Regex("^0\\."), "1.")
                iconFile = file("icons/peephole.icns")
            }
            windows {
                iconFile = file("icons/peephole.ico")
                menuGroup = "Peephole"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "6f0a3c0e-52c7-4a55-9d1c-3b7c1b2f4e61"
            }
            linux { iconFile = file("icons/peephole.png") }
        }
    }
}
