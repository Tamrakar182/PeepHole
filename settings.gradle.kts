pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

rootProject.name = "peephole"

include(":protocol")
include(":sdk:peephole-core")
include(":sdk:peephole-okhttp")
include(":sdk:peephole-ktor")
include(":sdk:peephole-room")
include(":sdk:peephole-core-noop")
include(":sdk:peephole-okhttp-noop")
include(":sdk:peephole-ktor-noop")
include(":sdk:peephole-room-noop")
include(":tools:engine")
include(":tools:transport-adb")
include(":tools:transport-hub")
include(":tools:mcp")
include(":tools:bridge")
include(":tools:desktop")
include(":tools:plugin")
include(":sample")
