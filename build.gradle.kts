import com.vanniktech.maven.publish.MavenPublishBaseExtension

plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.kmp.library) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.compose) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.intellij.platform) apply false
    alias(libs.plugins.vanniktech.publish) apply false
    alias(libs.plugins.klibs.io.notifier) apply false
    alias(libs.plugins.ksp) apply false
}

val releaseVersion = providers.gradleProperty("versionName").get()

allprojects {
    group = "np.com.manjultamrakar"
    version = releaseVersion
}

subprojects {
    plugins.withId("com.vanniktech.maven.publish") {
        extensions.configure<MavenPublishBaseExtension> {
            publishToMavenCentral()
            val hasSigningKey = listOf("signingInMemoryKey", "signing.keyId", "signing.gnupg.keyName")
                .any { providers.gradleProperty(it).isPresent }
            if (hasSigningKey) signAllPublications()
            pom {
                inceptionYear.set("2026")
                url.set("https://github.com/Tamrakar182/PeepHole")
                licenses {
                    license {
                        name.set("MIT License")
                        url.set("https://opensource.org/licenses/MIT")
                        distribution.set("repo")
                    }
                }
                developers {
                    developer {
                        id.set("Tamrakar182")
                        name.set("Manjul Tamrakar")
                        url.set("https://manjultamrakar.com.np")
                    }
                }
                scm {
                    url.set("https://github.com/Tamrakar182/PeepHole")
                    connection.set("scm:git:https://github.com/Tamrakar182/PeepHole.git")
                    developerConnection.set("scm:git:ssh://git@github.com/Tamrakar182/PeepHole.git")
                }
            }
        }
    }
}
