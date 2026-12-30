import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.intellij.platform)
}

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

java {
    sourceCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
    targetCompatibility = JavaVersion.toVersion(libs.versions.toolsJava.get())
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get()))
        apiVersion.set(KotlinVersion.fromVersion(libs.versions.ideKotlinApi.get()))
        jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
    }
}

dependencies {
    implementation(project(":tools:engine"))
    implementation(project(":tools:transport-adb"))
    implementation(project(":tools:transport-hub"))
    intellijPlatform {
        local(providers.gradleProperty("studioPath").get())
        bundledPlugin("org.jetbrains.android")
    }
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}

configurations.named("runtimeClasspath") {
    exclude(group = "org.jetbrains.kotlin")
}

intellijPlatform {
    buildSearchableOptions = false
    publishing {
        token = providers.environmentVariable("JETBRAINS_MARKETPLACE_TOKEN")
    }
    instrumentCode = false
    pluginConfiguration {
        id = "np.com.manjultamrakar.peephole"
        name = "Peephole"
        version = project.version.toString()
        changeNotes = """
            <h3>0.6.0</h3>
            <ul>
              <li><b>Throttling</b>: slow down the app's HTTP calls to 4G, 3G or 2G, or make them fail as if the device was offline. Needs version 0.6.0 of the libraries in your app.</li>
              <li>Select several WebSocket messages by dragging over them, and copy them or the whole conversation.</li>
            </ul>
            <h3>0.5.0</h3>
            <ul>
              <li>No changes in the plugin. Peephole is now also available for VS Code and as a Windows app.</li>
            </ul>
            <h3>0.4.0</h3>
            <ul>
              <li><b>Databases of iOS apps</b>: browse and edit SwiftData, Core Data and other SQLite files. Needs version 0.4.0 of the Swift package.</li>
              <li>The Swift package can be added in Xcode with the address of the repository.</li>
              <li>The libraries for Android, React Native and Flutter stay at 0.3.0.</li>
            </ul>
            <h3>0.3.2</h3>
            <ul>
              <li>Replaced an internal API of older IDE versions with a public one.</li>
            </ul>
            <h3>0.3.1</h3>
            <ul>
              <li>Fixes errors about a missing Kotlin class when showing calls and databases.</li>
              <li>The libraries in your app stay at 0.3.0.</li>
            </ul>
            <h3>0.3.0</h3>
            <ul>
              <li><b>iOS, React Native, Expo and Flutter apps</b> can connect too. Simulators connect by themselves; real devices need <i>Allow real devices on this network</i> in Settings → Tools → Peephole.</li>
              <li>Works beside the new Peephole desktop app and its MCP server for coding agents. All three can run at the same time.</li>
              <li>Android apps with version 0.2.0 of the Peephole libraries keep working.</li>
            </ul>
            <h3>0.2.0</h3>
            <ul>
              <li><b>Database inspector</b>: a new Database tab to browse, search, sort and edit the app's Room / SQLite databases while it runs.</li>
              <li><b>Custom SQL</b> with history; several statements run in one transaction.</li>
              <li><b>JSON in cells</b> is recognized, shown formatted, and can be copied formatted or compact. Rows can be copied as JSON, CSV or INSERT statements.</li>
              <li>With the new <code>peephole-room</code> artifact, edits refresh the app's <code>Flow</code> and <code>LiveData</code> queries.</li>
              <li>Requires version 0.2.0 of the Peephole libraries in the app.</li>
            </ul>
            <h3>0.1.1</h3>
            <ul>
              <li>Declares the Android plugin as a dependency, so Marketplace lists Peephole for Android Studio and for IntelliJ IDEA with Android support.</li>
              <li>Replaced an API scheduled for removal and removed deprecated/experimental API usages flagged by the Plugin Verifier.</li>
            </ul>
            <h3>0.1.0 — First release</h3>
            <ul>
              <li><b>Live traffic in the IDE</b> for OkHttp (incl. Retrofit and Apollo Kotlin) and Ktor, over an adb-forwarded socket. Logcat stays clean.</li>
              <li><b>REST, GraphQL and WebSocket</b>: GraphQL operations are detected and named; WebSocket messages are listed per connection, including GraphQL-over-WebSocket.</li>
              <li><b>Multiple devices and apps</b>: pick any connected device and any process running the library.</li>
              <li><b>Readable bodies</b>: JSON and GraphQL are pretty-printed with collapsible blocks; record-separated (SignalR) WebSocket payloads are split into JSON.</li>
              <li><b>Copy anything</b>: body, full request, full response, URL, or the request as cURL.</li>
              <li><b>Filters</b> by type, status and text; pause recording; follow new calls automatically.</li>
              <li><b>Export to HAR</b> for Chrome DevTools, Charles or Proxyman.</li>
              <li>No-op artifacts for release builds, so nothing ships in production.</li>
            </ul>
        """.trimIndent()
        ideaVersion {
            sinceBuild = "253"
            untilBuild = provider { null }
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    compilerOptions.jvmTarget.set(JvmTarget.fromTarget(libs.versions.toolsJava.get()))
}

tasks.named<Zip>("buildPlugin") {
    archiveBaseName.set("peephole")
}
