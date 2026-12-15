plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
}

android {
    namespace = "np.com.manjultamrakar.peephole.room.noop"
    compileSdk = 36
    defaultConfig { minSdk = 21 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":android:peephole-core-noop"))
    // The app always has Room itself; don't force a version on it.
    compileOnly(libs.room.runtime)
}

mavenPublishing {
    coordinates(artifactId = "peephole-room-noop")
    pom {
        name.set("Peephole Room (no-op)")
        description.set("No-op Peephole Room integration for release builds.")
    }
}
