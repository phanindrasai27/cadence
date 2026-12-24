plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.cadence.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "dev.cadence.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        compose = true
    }

    // The exercise library lives at the repo root so the pipeline that builds it and the
    // app that ships it are looking at the same files, with no second copy in git.
    sourceSets["main"].assets.srcDir("../library")
    sourceSets["main"].assets.srcDir("../protocols")

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    // Release signing comes from the environment or -P properties, never from a committed file.
    // A release build without all four fails rather than shipping an unsigned or debug-signed
    // APK, because a build that quietly falls back is how an update stops installing over the
    // last one. -PallowUnsigned=true is the single explicit way to ask for an unsigned build,
    // and only the size gate uses it.
    val keystorePath = (findProperty("CADENCE_KEYSTORE") as String?) ?: System.getenv("CADENCE_KEYSTORE")
    val keystorePassword = (findProperty("CADENCE_KEYSTORE_PASSWORD") as String?)
        ?: System.getenv("CADENCE_KEYSTORE_PASSWORD")
    val signingAlias = (findProperty("CADENCE_KEY_ALIAS") as String?) ?: System.getenv("CADENCE_KEY_ALIAS")
    val signingKeyPassword = (findProperty("CADENCE_KEY_PASSWORD") as String?)
        ?: System.getenv("CADENCE_KEY_PASSWORD")
    val signingValues = listOf(keystorePath, keystorePassword, signingAlias, signingKeyPassword)
    val haveSigning = signingValues.all { !it.isNullOrBlank() }
    val allowUnsigned = (findProperty("allowUnsigned") as String?)?.toBoolean() ?: false

    signingConfigs {
        if (haveSigning) {
            create("release") {
                storeFile = file(keystorePath!!)
                storePassword = keystorePassword
                keyAlias = signingAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // ScreenshotTest renders the shipped library, and it reads ../protocols/protocols.json for
    // itself. Declared here for the same reason as in :core: an undeclared input means a green
    // suite about a library that changed underneath it.
    tasks.withType<Test>().configureEach {
        inputs.file(rootProject.file("protocols/protocols.json"))
            .withPropertyName("protocolLibrary")
            .withPathSensitivity(PathSensitivity.RELATIVE)
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // A class per JVM. Two SetupCommitTest methods fail only when other classes ran
            // before them: a shared JVM lets one class's Compose and looper state reach the
            // next, and the failure reads as that class being wrong. Isolating the classes
            // makes each one's result its own, at the cost of a JVM per class.
            all { it.forkEvery = 1 }
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Screenshot tests: the real composables rendered on the JVM, so the layout is
    // looked at rather than assumed.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    // debugImplementation, not testImplementation. Robolectric reads the app's merged
    // debug manifest, and ui-test-manifest is what declares the host ComponentActivity
    // there. On the test classpath it is a jar nobody merges, so createComposeRule() fails
    // with "Unable to resolve activity for ComponentActivity" and every interaction test
    // written in this repo hits that wall and concludes the app cannot be tested.
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

// The guard. It runs when the task graph is ready, before any task executes, so a release
// build without the four signing values fails before `packageRelease` has written an APK -
// guarding `assembleRelease` alone would throw after the unsigned artifact already existed,
// and `packageRelease` on its own would not be guarded at all.
val signingValuesPresent = listOf(
    "CADENCE_KEYSTORE", "CADENCE_KEYSTORE_PASSWORD", "CADENCE_KEY_ALIAS", "CADENCE_KEY_PASSWORD"
).all { !(project.findProperty(it) as String?).isNullOrBlank() || !System.getenv(it).isNullOrBlank() }
val unsignedAllowed = (project.findProperty("allowUnsigned") as String?)?.toBoolean() == true
if (!signingValuesPresent && !unsignedAllowed) {
    gradle.taskGraph.whenReady {
        val releaseTasks = allTasks.filter {
            it.name == "packageRelease" || it.name == "assembleRelease" || it.name == "bundleRelease"
        }
        if (releaseTasks.isNotEmpty()) {
            throw GradleException(
                "a release build needs CADENCE_KEYSTORE, CADENCE_KEYSTORE_PASSWORD, CADENCE_KEY_ALIAS and " +
                    "CADENCE_KEY_PASSWORD (environment or -P), and nothing has been written yet. Pass " +
                    "-PallowUnsigned=true only to measure an unsigned build."
            )
        }
    }
}
