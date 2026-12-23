plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")

    testImplementation(kotlin("test-junit5"))
    testImplementation("org.junit.jupiter:junit-jupiter:5.10.2")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
    // Every test in this module that builds a day reads ../protocols/protocols.json at runtime,
    // and Gradle cannot see a file a test opens for itself. Without this the task stays up to
    // date when the library changes, and the suite reports on the file it last read: a green
    // result about a library that no longer exists.
    inputs.file(rootProject.file("protocols/protocols.json"))
        .withPropertyName("protocolLibrary")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    // The start-path budget test reads the assets the app actually ships, so it needs
    // the repo, not a copy.
    systemProperty("cadence.repoRoot", rootProject.projectDir.absolutePath)
    testLogging {
        events("passed", "failed", "skipped")
        // The start-path budget and the grid coverage lines are evidence only if they
        // reach the CI log, not just a developer's terminal.
        showStandardStreams = true
    }
}
