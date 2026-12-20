import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ktlint)
}

/**
 * Cross-compiles figlock-ffi for the Android ABIs and generates the Kotlin bindings from the built library
 * (scripts/build-ffi.sh, ADR-0055 decision 10). Neither output is committed. The inputs are the Rust crates the
 * library is built from, so an unchanged core is not rebuilt.
 */
abstract class BuildFfi
    @Inject
    constructor(
        private val exec: ExecOperations,
    ) : DefaultTask() {
        @get:InputFiles
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val rustSources: org.gradle.api.file.ConfigurableFileCollection

        @get:Input
        abstract val profile: Property<String>

        @get:InputFile
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val script: RegularFileProperty

        @get:OutputDirectory
        abstract val jniLibs: DirectoryProperty

        @get:OutputDirectory
        abstract val kotlin: DirectoryProperty

        @TaskAction
        fun build() {
            exec.exec {
                commandLine(
                    script.get().asFile.absolutePath,
                    jniLibs.get().asFile.absolutePath,
                    kotlin.get().asFile.absolutePath,
                    profile.get(),
                )
            }
        }
    }

val repoRoot = rootProject.layout.projectDirectory.dir("../..")

fun ffiTask(profile: String) =
    tasks.register<BuildFfi>("buildFfi${profile.replaceFirstChar { it.uppercase() }}") {
        description = "Builds figlock-ffi ($profile) for the Android ABIs and generates the Kotlin bindings."
        group = "build"
        rustSources.from(
            repoRoot.asFileTree.matching {
                include(
                    "Cargo.toml",
                    "Cargo.lock",
                    "crates/figlock-core/**",
                    "crates/figlock-store/**",
                    "crates/figlock-sync/**",
                    "crates/figlock-ffi/**",
                )
                exclude("**/target/**")
            },
        )
        this.profile.set(profile)
        script.set(rootProject.layout.projectDirectory.file("scripts/build-ffi.sh"))
        jniLibs.set(layout.buildDirectory.dir("generated/ffi/$profile/jniLibs"))
        kotlin.set(layout.buildDirectory.dir("generated/ffi/$profile/kotlin"))
    }

val buildFfiDebug = ffiTask("debug")
val buildFfiRelease = ffiTask("release")

android {
    namespace = "com.figlock.android"
    // Current AndroidX needs API 37.2 to compile against; targetSdk below is what the app opts in to.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.figlock.android"
        // ADR-0055 decision 1 (amended, FIG-182): Android 13. The Credential Manager provider needs 34 and is added
        // for 34 and up only; everything else runs on 33.
        minSdk = 33
        targetSdk = 37
        // The Android-type OAuth client in the figlock-prod Google Cloud project (package + release SHA-1, custom URI
        // scheme on). A client ID is public and has no secret. A build signed with another key is not recognised.
        val googleClientId = providers.gradleProperty("figlock.googleClientId").get()
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        // Marketing recordings only (FIG-410): -Pfiglock.capture=true lets the screen be recorded.
        // Release builds refuse it.
        buildConfigField(
            "boolean",
            "CAPTURE_BUILD",
            (providers.gradleProperty("figlock.capture").orNull == "true").toString(),
        )
        // Google's redirect scheme for a client is its id, reversed: the part before .apps.googleusercontent.com.
        manifestPlaceholders["appAuthRedirectScheme"] =
            "com.googleusercontent.apps." + googleClientId.removeSuffix(".apps.googleusercontent.com")
        // The release workflow passes the tag's version and its run number (scripts/ios-version.sh prints both);
        // Play wants versionCode to go up with every upload. A local build keeps 1 and 0.0.0.
        versionCode = providers.gradleProperty("figlock.versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("figlock.versionName").orNull ?: "0.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // arm64-v8a for phones, x86_64 for the emulator and Chromebooks. No 32 bit builds.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    // `-Pfiglock.testBuildType=release` runs the instrumented smoke test against the R8 build, signed with the debug
    // key, so a missing keep rule fails CI. Real release signing comes from the Play upload key (docs/android-release.md).
    val smokeRelease = providers.gradleProperty("figlock.testBuildType").orNull == "release"
    if (smokeRelease) {
        testBuildType = "release"
        // Compose's test library cannot run against the minified Compose of the release app, so the screen flows
        // (package ...ui) run in the debug build only. Everything below the screens runs against R8 here.
        defaultConfig.testInstrumentationRunnerArguments["notPackage"] = "com.figlock.android.ui"
        // The same goes for these three: they drive Compose (AutofillAuthTest, AutofillSaveTest) or WorkManager's
        // test hooks and the application's overrideDrive (SyncWorkTest) from the separately shrunk test APK, so R8 has
        // renamed what they call. They run in the debug build. Keeping those classes just for the tests would stop R8
        // shrinking production code.
        defaultConfig.testInstrumentationRunnerArguments["notClass"] =
            "com.figlock.android.autofill.AutofillAuthTest," +
            "com.figlock.android.autofill.AutofillSaveTest," +
            "com.figlock.android.vault.SyncWorkTest"
    }

    // Release signing reads FIGLOCK_RELEASE_* from the environment or ~/.gradle/gradle.properties. Without them the
    // release build stays unsigned, so CI and contributors still build. Never put these values in the repo.
    fun signingValue(name: String): String? =
        providers.environmentVariable(name).orNull ?: providers.gradleProperty(name).orNull
    val releaseStore = signingValue("FIGLOCK_RELEASE_STORE_FILE")
    signingConfigs {
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = signingValue("FIGLOCK_RELEASE_STORE_PASSWORD")
                keyAlias = signingValue("FIGLOCK_RELEASE_KEY_ALIAS") ?: "figlock"
                keyPassword = signingValue("FIGLOCK_RELEASE_KEY_PASSWORD")
                    ?: signingValue("FIGLOCK_RELEASE_STORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (smokeRelease) {
                signingConfig = signingConfigs.getByName("debug")
            } else if (releaseStore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            testProguardFiles("proguard-test-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // JNA's own dispatch library and ours are loaded by path, so they must be extracted and aligned.
            useLegacyPackaging = false
        }
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        checkDependencies = true
        // Version checks are reported by Dependabot; they would make an unrelated release break CI.
        disable += setOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable")
    }

    testOptions {
        managedDevices {
            localDevices {
                create("pixel6Api33") {
                    device = "Pixel 6"
                    apiLevel = 33
                    // aosp-atd ships arm64 images (Apple Silicon runners); the tests need no Google Play services.
                    systemImageSource = "aosp-atd"
                }
            }
        }
    }
}

androidComponents {
    onVariants { variant ->
        val ffi = if (variant.buildType == "release") buildFfiRelease else buildFfiDebug
        variant.sources.jniLibs?.addGeneratedSourceDirectory(ffi, BuildFfi::jniLibs)
        variant.sources.kotlin?.addGeneratedSourceDirectory(ffi, BuildFfi::kotlin)
    }
}

val ktlintVersion = libs.versions.ktlintEngine.get()

ktlint {
    version.set(ktlintVersion)
    android.set(true)
    filter {
        // The UniFFI bindings are generated into build/ and are not ours to format.
        exclude { it.file.path.contains("/build/") }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.icons.core)
    implementation(libs.androidx.compose.icons.extended)
    implementation(libs.appauth)
    implementation(libs.play.code.scanner)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.credentials)
    implementation(libs.jna) { artifact { type = "aar" } }
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.androidx.compose.ui.test.accessibility)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}

gradle.taskGraph.whenReady {
    val capture = providers.gradleProperty("figlock.capture").orNull == "true"
    if (capture &&
        allTasks.any { it.name.contains("Release") && (it.name.startsWith("assemble") || it.name.startsWith("bundle")) }
    ) {
        throw GradleException(
            "figlock.capture=true turns off screenshot protection and must never be used for a release build",
        )
    }
}
