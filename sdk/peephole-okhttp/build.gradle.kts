plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.vanniktech.publish)
}

android {
    namespace = "np.com.manjultamrakar.peephole.okhttp"
    compileSdk = libs.versions.compileSdk.get().toInt()
    defaultConfig { minSdk = libs.versions.minSdk.get().toInt() }
    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(libs.versions.java.get())
        targetCompatibility = JavaVersion.toVersion(libs.versions.java.get())
    }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    api(project(":sdk:peephole-core"))
    api(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.okhttp.mockwebserver)
}

mavenPublishing {
    coordinates(artifactId = "peephole-okhttp")
    pom {
        name.set("Peephole OkHttp")
        description.set("OkHttp interceptor and WebSocket factory that stream REST, GraphQL and WebSocket traffic to the Peephole Android Studio plugin.")
    }
}

providers.gradleProperty("okhttpTestVersion").orNull?.let { v ->
    configurations.matching { it.name.contains("UnitTest") }.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "com.squareup.okhttp3") useVersion(v)
        }
    }
}
