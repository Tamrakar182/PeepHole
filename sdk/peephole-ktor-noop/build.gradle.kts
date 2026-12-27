plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
}

android {
    namespace = "np.com.manjultamrakar.peephole.ktor.noop"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

dependencies {
    api(project(":sdk:peephole-core-noop"))
    api(libs.ktor.client.core)
}

mavenPublishing {
    coordinates(artifactId = "peephole-ktor-noop")
    pom {
        name.set("Peephole Ktor (no-op)")
        description.set("No-op Peephole Ktor integration for release builds.")
    }
}
