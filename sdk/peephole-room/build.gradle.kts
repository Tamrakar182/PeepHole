plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.ksp)
}

android {
    namespace = "np.com.manjultamrakar.peephole.room"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig {
        minSdk = libs.versions.minSdk.get().toInt()
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

dependencies {
    api(project(":sdk:peephole-core"))
    compileOnly(libs.room.runtime)
    androidTestImplementation(libs.room.runtime)
    androidTestImplementation(libs.sqlite.bundled)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.junit)
    kspAndroidTest(libs.room.compiler)
}

mavenPublishing {
    coordinates(artifactId = "peephole-room")
    pom {
        name.set("Peephole Room")
        description.set("Lets the Peephole Android Studio plugin inspect and edit Room databases through Room itself.")
    }
}
