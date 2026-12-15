plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
    alias(libs.plugins.ksp)
}

android {
    namespace = "np.com.manjultamrakar.peephole.room"
    compileSdk = 36
    defaultConfig {
        minSdk = 21
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":android:peephole-core"))
    // The app always has Room itself; don't force a version on it.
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
