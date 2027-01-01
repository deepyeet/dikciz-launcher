import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.konan.properties.Properties
import java.security.MessageDigest
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
}

val keystorePropertiesFile: File = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

fun hasSigningVars(): Boolean {
    return providers.environmentVariable("SIGNING_KEY_ALIAS").orNull != null
            && providers.environmentVariable("SIGNING_KEY_PASSWORD").orNull != null
            && providers.environmentVariable("SIGNING_STORE_FILE").orNull != null
            && providers.environmentVariable("SIGNING_STORE_PASSWORD").orNull != null
}

base {
    val versionCode = project.property("VERSION_CODE").toString().toInt()
    archivesName = "launcher-$versionCode"
}

// Dikciz releases from the repository VERSION, independent of the Fossify base version.
val dikcizVersionName: String = rootProject.file("VERSION").readText().trim()
// Minor may reach three digits (0.100.0); the major multiplier
// keeps 1.0.0 (100000) distinct from and above 0.100.0 (10000),
// and every code stays monotonic over the old formula's range.
val dikcizVersionCode: Int = Regex("""(\d+)\.(\d{1,3})\.(\d{1,2})""").matchEntire(dikcizVersionName)
    ?.destructured
    ?.let { (major, minor, patch) -> major.toInt() * 100000 + minor.toInt() * 100 + patch.toInt() }
    ?: throw GradleException("VERSION must be MAJOR.MINOR.PATCH with MINOR below 1000 and PATCH below 100, got '$dikcizVersionName'")

android {
    compileSdk = project.libs.versions.app.build.compileSDKVersion.get().toInt()

    defaultConfig {
        applicationId = project.property("APP_ID").toString()
        minSdk = project.libs.versions.app.build.minimumSDK.get().toInt()
        targetSdk = project.libs.versions.app.build.targetSDK.get().toInt()
        versionName = project.property("VERSION_NAME").toString()
        versionCode = project.property("VERSION_CODE").toString().toInt()
        ksp {
            arg("room.schemaLocation", "$projectDir/schemas")
        }
    }

    signingConfigs {
        if (keystorePropertiesFile.exists()) {
            register("release") {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        } else if (hasSigningVars()) {
            register("release") {
                keyAlias = providers.environmentVariable("SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("SIGNING_KEY_PASSWORD").get()
                storeFile = file(providers.environmentVariable("SIGNING_STORE_FILE").get())
                storePassword = providers.environmentVariable("SIGNING_STORE_PASSWORD").get()
            }
        } else {
            logger.warn("Warning: No signing config found. Build will be unsigned.")
        }
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystorePropertiesFile.exists() || hasSigningVars()) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        create("minified") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
        }
    }

    flavorDimensions.add("variants")
    productFlavors {
        register("core")
        register("dikciz") {
            applicationId = "eu.psyb0t.dikciz.launcher"
            proguardFiles("src/dikciz/proguard-rules.pro")
            versionName = dikcizVersionName
            versionCode = dikcizVersionCode
        }
        // R2 (move): the same product under the public
        // applicationId. Only applicationId changes: code
        // namespace, class names, channel ids, key aliases and
        // the backup format stay, and the source set below is
        // the dikciz one, so the two flavours cannot drift.
        // The old flavour remains so both apps install side by
        // side during the trial week; debug adds ".debug" to
        // each (io.github.deepyeet.frecency.debug beside
        // eu.psyb0t.dikciz.launcher.debug).
        register("dikcizMoved") {
            applicationId = "io.github.deepyeet.frecency"
            proguardFiles("src/dikciz/proguard-rules.pro")
            versionName = dikcizVersionName
            versionCode = dikcizVersionCode
        }
        register("foss")
        register("gplay")
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
        getByName("dikciz").java.directories.add("src/dikciz/kotlin")
        getByName("dikciz").aidl.directories.add("src/dikciz/aidl")
        getByName("testDikciz").java.directories.add("src/testDikciz/kotlin")
        // R2: dikcizMoved compiles the dikciz source set
        // unchanged (manifest, resources, assets, aidl, code);
        // its debug and unit-test source sets likewise alias
        // the dikciz ones, so the same tests run under the new
        // applicationId.
        getByName("dikcizMoved").apply {
            manifest.srcFile("src/dikciz/AndroidManifest.xml")
            java.directories.clear()
            java.directories.add("src/dikciz/kotlin")
            kotlin.directories.clear()
            kotlin.directories.add("src/dikciz/kotlin")
            res.directories.clear()
            res.directories.add("src/dikciz/res")
            assets.directories.clear()
            assets.directories.add("src/dikciz/assets")
            aidl.directories.clear()
            aidl.directories.add("src/dikciz/aidl")
        }
        maybeCreate("dikcizMovedDebug").apply {
            manifest.srcFile("src/dikcizDebug/AndroidManifest.xml")
            res.directories.clear()
            res.directories.add("src/dikcizDebug/res")
        }
        maybeCreate("testDikcizMoved").apply {
            java.directories.clear()
            java.directories.add("src/testDikciz/kotlin")
            kotlin.directories.clear()
            kotlin.directories.add("src/testDikciz/kotlin")
            resources.directories.clear()
            resources.directories.add("src/testDikciz/resources")
        }
        maybeCreate("testDikcizMovedDebug").apply {
            resources.directories.clear()
            resources.directories.add("src/testDikcizDebug/resources")
        }
    }

    compileOptions {
        val currentJavaVersionFromLibs = JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    dependenciesInfo {
        includeInApk = false
    }


    androidResources {
        @Suppress("UnstableApiUsage")
        generateLocaleConfig = true
    }

    tasks.withType<KotlinCompile> {
        compilerOptions.jvmTarget.set(
            JvmTarget.fromTarget(project.libs.versions.app.build.kotlinJVMTarget.get())
        )
    }

    namespace = project.property("APP_ID").toString()

    lint {
        // 5A.2: correctness/security/performance/accessibility/
        // RTL gate. app/lint.xml ignores human-reader rules
        // (typography, wording, translation completeness) per
        // the owner lint philosophy; warningsAsErrors makes
        // every remaining new finding fail, and
        // lint-baseline.xml (shrink-only, pinned by
        // scripts/check-lint-baseline.py) captures the existing
        // ones with no source edits. checkReleaseBuilds stays
        // false: the gate variant is dikcizDebug via
        // `make lint-native`; release/minified lint remains
        // available manually (`make lint`).
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = true
        baseline = file("lint-baseline.xml")
        lintConfig = file("lint.xml")
    }

    bundle {
        language {
            enableSplit = false
        }
    }

    // PL-0.1: Robolectric picture tests need merged resources.
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

detekt {
    // OD-10: gate covers upstream main + dikciz flavor + flavor
    // tests (previously main only, 42 files). detekt.yml is a
    // complete allowlist (correctness/perf/AI-edit-risk rules);
    // buildUponDefaultConfig stays false so default style rules
    // cannot creep back. See detekt.yml header.
    baseline = file("detekt-baseline.xml")
    config.setFrom("$rootDir/detekt.yml")
    buildUponDefaultConfig = false
    allRules = false
    source.setFrom(
        files(
            "src/main/kotlin",
            "src/dikciz/kotlin",
            "src/testDikciz/kotlin",
        ),
    )
}

dependencies {
    implementation(libs.fossify.commons)
    add("dikcizImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    add("dikcizImplementation", "at.favre.lib:bcrypt:0.10.2")
    // Shizuku bridge (0.93.0): official API + provider, pinned
    // and checksum-verified below with their transitive
    // aidl/shared artifacts. Used only for ping/uid/version/
    // permission/newProcess (shell-uid commands); no user
    // service, no enrolment facade. See HARDENING.md.
    add("dikcizImplementation", "dev.rikka.shizuku:api:13.1.5")
    add("dikcizImplementation", "dev.rikka.shizuku:provider:13.1.5")
    // PL-4 app list RecyclerView: pinned and checksum-verified below.
    add("dikcizImplementation", libs.androidx.recyclerview)
    // Embedded tsnet node AAR: a build artifact of tsnet/ (see
    // scripts/build-tsnet-aar.sh), never committed. Builds without it
    // are identical except the default-off feature reports
    // not_compiled_in; DikcizTsnetNode bridges by reflection.
    val tsnetAar = file("libs/tsnetmobile.aar")
    if (tsnetAar.exists()) {
        add("dikcizImplementation", files(tsnetAar))
    }
    add("testDikcizImplementation", "junit:junit:4.13.2")
    // Real org.json for JVM unit tests: attenuation probes construct
    // request JSON, which the android stub cannot serve.
    add("testDikcizImplementation", "org.json:json:20240303")
    // PL-0.1 picture tests: Robolectric real drawing + Roborazzi
    // goldens. Test-only; checksum-verified below, never in APK.
    add("testDikcizImplementation", libs.robolectric)
    add("testDikcizImplementation", libs.roborazzi)
    add("testDikcizImplementation", libs.androidx.test.core)
    // R2: the moved flavour resolves exactly the dikciz
    // dependencies (including the optional tsnet AAR when
    // present); no second dependency list to drift.
    configurations.named("dikcizMovedImplementation") {
        extendsFrom(configurations.getByName("dikcizImplementation"))
    }
    configurations.named("testDikcizMovedImplementation") {
        extendsFrom(configurations.getByName("testDikcizImplementation"))
    }

    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)
}


// Keep checksum verification scoped to pinned extension artifacts and Dikciz variants.
val dikcizSdkDependencyHashes = mapOf(
    "dev.rikka.shizuku:api:13.1.5" to "4def9bde498ef8626614c2fc5db9af4749c86f16f6c33e3f5658d35e70bab59b",
    "dev.rikka.shizuku:provider:13.1.5" to "b0f18cd9812464ec171c53cac93a819fe411718a3965c311f01eb4de265381b3",
    "dev.rikka.shizuku:aidl:13.1.5" to "33fe7191cdd69fcb66d649264f3b0c47acb2f3d6343afc05b98dbbff6f221963",
    "dev.rikka.shizuku:shared:13.1.5" to "4659642c9339be0a26e9c65bb8648f7ad6d8f4a465f557993ccbc78802381635",
    "androidx.recyclerview:recyclerview:1.2.1" to "a1ea0329ee6d938305dfd0f8ce5c48dea2aac14e5606d23e7fb60afcfb655d6e",
)
listOf(
    "DikcizDebug", "DikcizRelease", "DikcizMinified",
    "DikcizMovedDebug", "DikcizMovedRelease", "DikcizMovedMinified",
).forEach { variant ->
    val verification = tasks.register("verify${variant}SdkDependencies") {
        doLast {
            val runtime = variant.replaceFirstChar { it.lowercase() } + "RuntimeClasspath"
            val artifacts = configurations.getByName(runtime).resolvedConfiguration.resolvedArtifacts
            val seen = mutableSetOf<String>()
            artifacts.forEach { artifact ->
                val coordinate = artifact.moduleVersion.id.toString()
                val expected = dikcizSdkDependencyHashes[coordinate] ?: return@forEach
                val digest = MessageDigest.getInstance("SHA-256")
                artifact.file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                check(actual == expected) { "Dikciz dependency checksum mismatch: $coordinate" }
                seen.add(coordinate)
            }
            check(seen == dikcizSdkDependencyHashes.keys) { "Dikciz dependency version or artifact is missing" }
        }
    }
    tasks.matching { it.name == "pre${variant}Build" }.configureEach { dependsOn(verification) }
}

// PL-0.1: picture-test libraries are pinned and checksum-verified
// like the SDK artifacts above; they resolve only on the unit-test
// classpath, so the release APK dependency list cannot gain them.
val dikcizTestDependencyHashes = mapOf(
    "org.robolectric:robolectric:4.18.1" to "218fcb25bc9629262c157ea44af196d33b963ef15966d28fc87513bcdd7fb8b4",
    "io.github.takahirom.roborazzi:roborazzi:1.84.0" to "d346e812440aa888182cdc4be9fe53bd055ad43d930ca8abb024a88ba4e0eb75",
)
val verifyDikcizTestDependencies = tasks.register("verifyDikcizTestDependencies") {
    doLast {
        val artifacts = configurations.getByName("dikcizDebugUnitTestRuntimeClasspath")
            .resolvedConfiguration.resolvedArtifacts
        val seen = mutableSetOf<String>()
        artifacts.forEach { artifact ->
            val coordinate = artifact.moduleVersion.id.toString()
            val expected = dikcizTestDependencyHashes[coordinate] ?: return@forEach
            val digest = MessageDigest.getInstance("SHA-256")
            artifact.file.inputStream().use { input ->
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual == expected) { "Dikciz test dependency checksum mismatch: $coordinate" }
            seen.add(coordinate)
        }
        check(seen == dikcizTestDependencyHashes.keys) {
            "Dikciz test dependency version or artifact is missing: $seen"
        }
    }
}
tasks.matching { it.name == "testDikcizDebugUnitTest" }.configureEach {
    dependsOn(verifyDikcizTestDependencies)
}

// PL-0.1: goldens verify by default; record only on explicit
// -Pdikciz.ui.record=true (or -Ddikciz.ui.record=true).
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    val record = providers.gradleProperty("dikciz.ui.record").orNull == "true" ||
        System.getProperty("dikciz.ui.record") == "true"
    systemProperty("roborazzi.test.record", record.toString())
    systemProperty("roborazzi.test.verify", (!record).toString())
    systemProperty("dikciz.ui.record", record.toString())
    systemProperty("robolectric.graphicsMode", "NATIVE")
    // PL-8: Robolectric keeps the launcher activities of finished tests alive, and the whole suite filled about
    // 460 MB of Gradle's 512 MB default before the first-run tests; the picture tests then ran out of heap.
    // D30-2a: the suite then ended with 963 MB live of 1 GB, and a few more activity tests ran out again.
    maxHeapSize = "1536m"
}

// Docs discovery dump (DikcizT7Test): only when the invoking
// build passes the property explicitly.
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    System.getProperty("dikciz.docsDiscoveryDir")?.let { dir ->
        systemProperty("dikciz.docsDiscoveryDir", dir)
    }
    // P5a eval baseline protocol: forward snapshot/verbose flags
    // to the test JVM only when explicitly passed. Test
    // infrastructure only; zero app behavior change.
    for (name in listOf(
        "dikciz.eval.writeSnapshot",
        "dikciz.eval.verboseHeldOut",
        "dikciz.eval.recordedAtCommit",
        "lat1.printHashes",
        // AG-W2 §13.5: seeds 83001-83010 run once, by hand.
        "agw.graph.heldOut",
    )) {
        System.getProperty(name)?.let { value ->
            systemProperty(name, value)
        }
    }
}

// 5A.3: coverage reports only. No verify rules / thresholds: a
// coverage floor is a separate owner decision, not a tooling
// side effect. Reports: ./gradlew :app:koverHtmlReportDikcizDebug
// (and koverXmlReportDikcizDebug). Kover instruments JVM unit
// tests only; it adds no APK runtime dependency.
kover {
    reports {
        total {
            html { onCheck = false }
            xml { onCheck = false }
        }
    }
}


// PL-1.8: kit counter gate (only the kit draws; shrink-only).
// Static app shortcuts must name their package literally, which differs per build type.
abstract class GenerateShortcutsXml : DefaultTask() {
    @get:InputFile
    abstract val template: RegularFileProperty

    @get:Input
    abstract val applicationId: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val directory = output.get().dir("xml").asFile.apply { mkdirs() }
        directory.resolve("dikciz_shortcuts.xml")
            .writeText(template.get().asFile.readText().replace("@APPLICATION_ID@", applicationId.get()))
    }
}

androidComponents {
    onVariants(selector().all()) { variant ->
        // R2: shortcuts name the running applicationId, so
        // both flavours generate them (old and moved).
        if (variant.flavorName !in listOf("dikciz", "dikcizMoved")) {
            return@onVariants
        }
        val name = variant.name.replaceFirstChar { it.uppercase() }
        val shortcuts = tasks.register<GenerateShortcutsXml>("generate${name}ShortcutsXml") {
            template.set(layout.projectDirectory.file("src/dikciz/templates/dikciz_shortcuts.xml"))
            applicationId.set(variant.applicationId)
        }
        variant.sources.res?.addGeneratedSourceDirectory(shortcuts, GenerateShortcutsXml::output)
    }
}

val checkUiKit = tasks.register<Exec>("checkUiKit") {
    workingDir = rootDir
    commandLine("python3", "scripts/check-ui-kit.py")
}
tasks.matching { it.name == "check" }.configureEach {
    dependsOn(checkUiKit)
}
