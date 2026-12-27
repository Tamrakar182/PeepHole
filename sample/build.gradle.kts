plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

android {
    namespace = "np.com.manjultamrakar.peephole.sample"
    compileSdk = libs.versions.sampleCompileSdk.get().toInt()

    defaultConfig {
        applicationId = "np.com.manjultamrakar.peephole.sample"
        minSdk = libs.versions.sampleMinSdk.get().toInt()
        targetSdk = libs.versions.sampleTargetSdk.get().toInt()
        versionCode = providers.gradleProperty("sampleVersionCode").get().toInt()
        versionName = providers.gradleProperty("sampleVersionName").get()
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
}

dependencies {
    implementation(libs.okhttp5)
    implementation(libs.ktor.client.cio)
    implementation(libs.room.runtime.latest)
    ksp(libs.room.compiler)

    debugImplementation(project(":sdk:peephole-okhttp"))
    debugImplementation(project(":sdk:peephole-ktor"))
    debugImplementation(project(":sdk:peephole-room"))
    releaseImplementation(project(":sdk:peephole-okhttp-noop"))
    releaseImplementation(project(":sdk:peephole-ktor-noop"))
    releaseImplementation(project(":sdk:peephole-room-noop"))
}
