group = "np.com.manjultamrakar.peephole.flutter"
version = "0.6.0"

plugins {
    id("com.android.library")
}

allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

android {
    namespace = "np.com.manjultamrakar.peephole.flutter"
    compileSdk = 36

    defaultConfig {
        minSdk = 21
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val core = "np.com.manjultamrakar:peephole-core:$version"
    compileOnly(core)
    "debugRuntimeOnly"(core)
}
