plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
}

android {
    namespace = "np.com.manjultamrakar.peephole.okhttp.noop"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

dependencies {
    api(project(":sdk:peephole-core-noop"))
    api(libs.okhttp)
}

mavenPublishing {
    coordinates(artifactId = "peephole-okhttp-noop")
    pom {
        name.set("Peephole OkHttp (no-op)")
        description.set("No-op Peephole OkHttp integration for release builds.")
    }
}
