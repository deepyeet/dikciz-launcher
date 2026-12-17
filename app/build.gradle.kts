import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.jetbrains.kotlin.konan.properties.Properties
import java.security.MessageDigest
import java.io.FileInputStream

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.ksp)
    alias(libs.plugins.detekt)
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
val dikcizVersionCode: Int = Regex("""(\d+)\.(\d{1,2})\.(\d{1,2})""").matchEntire(dikcizVersionName)
    ?.destructured
    ?.let { (major, minor, patch) -> major.toInt() * 10000 + minor.toInt() * 100 + patch.toInt() }
    ?: throw GradleException("VERSION must be MAJOR.MINOR.PATCH with MINOR and PATCH below 100, got '$dikcizVersionName'")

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
        // T7: the Shizuku user-service interface is AIDL
        // (src/dikciz/aidl). Only the dikciz source set carries
        // .aidl files; other flavors compile none.
        aidl = true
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
        register("foss")
        register("gplay")
    }

    sourceSets {
        getByName("main").java.directories.add("src/main/kotlin")
        getByName("dikciz").java.directories.add("src/dikciz/kotlin")
        getByName("dikciz").aidl.directories.add("src/dikciz/aidl")
        getByName("testDikciz").java.directories.add("src/testDikciz/kotlin")
    }

    compileOptions {
        val currentJavaVersionFromLibs = JavaVersion.valueOf(libs.versions.app.build.javaVersion.get())
        sourceCompatibility = currentJavaVersionFromLibs
        targetCompatibility = currentJavaVersionFromLibs
    }

    dependenciesInfo {
        includeInApk = false
    }

    testOptions {
        unitTests.all {
            // Docs discovery dump (DikcizT7Test): only when the
            // invoking build passes the property explicitly.
            System.getProperty("dikciz.docsDiscoveryDir")?.let { dir ->
                systemProperty("dikciz.docsDiscoveryDir", dir)
            }
        }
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
        checkReleaseBuilds = false
        abortOnError = true
        warningsAsErrors = false
        baseline = file("lint-baseline.xml")
        lintConfig = rootProject.file("lint.xml")
    }

    bundle {
        language {
            enableSplit = false
        }
    }
}

detekt {
    baseline = file("detekt-baseline.xml")
    config.setFrom("$rootDir/detekt.yml")
    buildUponDefaultConfig = true
    allRules = false
}

dependencies {
    implementation(libs.fossify.commons)
    add("dikcizImplementation", "org.luaj:luaj-jse:3.0.1")
    add("dikcizImplementation", "org.mozilla:rhino:1.9.2")
    add("dikcizImplementation", "com.linkedin.dexmaker:dexmaker:2.28.6")
    add("dikcizImplementation", "com.jakewharton.android.repackaged:dalvik-dx:9.0.0_r3")
    add("dikcizImplementation", "androidx.health.connect:connect-client:1.1.0")
    add("dikcizImplementation", "com.google.mlkit:text-recognition:16.0.1")
    add("dikcizImplementation", "com.google.mlkit:barcode-scanning:17.3.0")
    add("dikcizImplementation", "org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    add("dikcizImplementation", "at.favre.lib:bcrypt:0.10.2")
    // T7 Shizuku bridge (design §8.1): official API + provider,
    // pinned and checksum-verified below with their transitive
    // aidl/shared artifacts. The provider AAR declares only the
    // API_V23 permission and V3 meta-data; the ShizukuProvider
    // component itself is declared explicitly in the dikciz
    // manifest and snapshot-asserted. No generic-shell surface
    // of the API is used (see HARDENING.md).
    add("dikcizImplementation", "dev.rikka.shizuku:api:13.1.5")
    add("dikcizImplementation", "dev.rikka.shizuku:provider:13.1.5")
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

    implementation(libs.bundles.room)
    ksp(libs.androidx.room.compiler)
    detektPlugins(libs.compose.detekt)
}


// Keep checksum verification scoped to pinned extension artifacts and Dikciz variants.
val dikcizSdkDependencyHashes = mapOf(
    "org.mozilla:rhino:1.9.2" to "0d28c18bb7d60c736556700ac2d51e2e1bf11b173fe5a16f9893092abc7e3d90",
    "com.google.mlkit:text-recognition:16.0.1" to "da753265d02479a8cfe4dbf891ba7d189248e7c8430b6f72bd4d532c757a69b3",
    "com.google.mlkit:barcode-scanning:17.3.0" to "64c5cf48bb94b6c54f2c785c660640a7d167aff6ad72bc2c920706dc4187b79a",
    "com.linkedin.dexmaker:dexmaker:2.28.6" to "fdb1d3632c66694ed4cd3445cd86da70286f93b55d613e30361abec6d23404ac",
    "com.jakewharton.android.repackaged:dalvik-dx:9.0.0_r3" to "b29c1c21e52ed6238cd3fed39d880a17ecf2360118604548cea8821be6801e1c",
    "dev.rikka.shizuku:api:13.1.5" to "4def9bde498ef8626614c2fc5db9af4749c86f16f6c33e3f5658d35e70bab59b",
    "dev.rikka.shizuku:provider:13.1.5" to "b0f18cd9812464ec171c53cac93a819fe411718a3965c311f01eb4de265381b3",
    "dev.rikka.shizuku:aidl:13.1.5" to "33fe7191cdd69fcb66d649264f3b0c47acb2f3d6343afc05b98dbbff6f221963",
    "dev.rikka.shizuku:shared:13.1.5" to "4659642c9339be0a26e9c65bb8648f7ad6d8f4a465f557993ccbc78802381635",
)
listOf("DikcizDebug", "DikcizRelease", "DikcizMinified").forEach { variant ->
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
