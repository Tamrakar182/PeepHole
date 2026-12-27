plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
}

android {
    namespace = "np.com.manjultamrakar.peephole.sample"
    compileSdk = 37

    defaultConfig {
        applicationId = "np.com.manjultamrakar.peephole.sample"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
