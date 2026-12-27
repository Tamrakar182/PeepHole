plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
}

android {
    namespace = "np.com.manjultamrakar.peephole.room.noop"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

dependencies {
    api(project(":sdk:peephole-core-noop"))
    compileOnly(libs.room.runtime)
}

mavenPublishing {
    coordinates(artifactId = "peephole-room-noop")
    pom {
        name.set("Peephole Room (no-op)")
        description.set("No-op Peephole Room integration for release builds.")
    }
}
