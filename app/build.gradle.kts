import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Release signing, first match wins:
//  1. env vars (CI): MC_KEYSTORE_PATH, MC_KEYSTORE_PASSWORD, MC_KEY_ALIAS, MC_KEY_PASSWORD
//  2. keystore/release.properties (local only, never committed): storeFile, storePassword, keyAlias, keyPassword
//  3. neither → the release APK is signed with the debug key so a fresh clone still builds (warning printed).
val releaseProps = Properties().apply {
    val f = rootProject.file("keystore/release.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
data class ReleaseKey(val store: File, val storePassword: String, val alias: String, val keyPassword: String, val source: String)
val releaseKey: ReleaseKey? = run {
    val envPath = System.getenv("MC_KEYSTORE_PATH").orEmpty()
    val envStorePw = System.getenv("MC_KEYSTORE_PASSWORD").orEmpty()
    val envAlias = System.getenv("MC_KEY_ALIAS").orEmpty()
    if (envPath.isNotBlank() && file(envPath).isFile && envStorePw.isNotEmpty() && envAlias.isNotEmpty()) {
        ReleaseKey(file(envPath), envStorePw, envAlias, System.getenv("MC_KEY_PASSWORD")?.takeIf { it.isNotEmpty() } ?: envStorePw, "environment")
    } else if (releaseProps.isNotEmpty()) {
        val f = rootProject.file("keystore/" + releaseProps.getProperty("storeFile", ""))
        if (f.isFile) ReleaseKey(f, releaseProps.getProperty("storePassword", ""), releaseProps.getProperty("keyAlias", ""),
            releaseProps.getProperty("keyPassword", releaseProps.getProperty("storePassword", "")), "keystore/release.properties")
        else null
    } else null
}

android {
    namespace = "com.milad.micloner"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "com.milad.micloner"
        minSdk = 26
        targetSdk = 35
        versionCode = 39
        versionName = "2.1.0"
    }
    androidResources { localeFilters += listOf("fa", "en") }
    signingConfigs {
        create("release") {
            if (releaseKey != null) {
                storeFile = releaseKey.store
                storePassword = releaseKey.storePassword
                keyAlias = releaseKey.alias
                keyPassword = releaseKey.keyPassword
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = (project.findProperty("micloner.minify") ?: "true") == "true"
            // Resource shrinking is off: the arm64 aapt2 build drops the manifest + resources when converting shrunk proto resources.
            isShrinkResources = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (releaseKey != null) {
                logger.lifecycle("Mi Cloner: release signing key from ${releaseKey.source}")
                signingConfigs.getByName("release")
            } else {
                logger.warn("Mi Cloner: no release keystore (env MC_KEYSTORE_* or keystore/release.properties) — " +
                    "signing the release APK with the DEBUG key. It will not install over official releases.")
                signingConfigs.getByName("debug")
            }
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources { excludes += listOf("META-INF/*.version", "META-INF/LICENSE*", "META-INF/NOTICE*", "DebugProbesKt.bin") }
        // v1.5.0: native libs (zstd) stored compressed → smaller download
        jniLibs { useLegacyPackaging = true }
    }
}

// The clone data helper (clonestub → d8) is bundled as assets/stub/micloner-stub.dex and appended to clones.
abstract class StubAssetTask : DefaultTask() {
    @get:InputFile abstract val dex: RegularFileProperty
    @get:InputFile abstract val loaderDex: RegularFileProperty
    @get:InputFile abstract val rtDex: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty
    @TaskAction fun run() {
        val d = outputDir.get().asFile
        d.deleteRecursively(); File(d, "stub").mkdirs()
        dex.get().asFile.copyTo(File(d, "stub/micloner-stub.dex"), overwrite = true)
        loaderDex.get().asFile.copyTo(File(d, "stub/micloner-loader.dex"), overwrite = true)
        rtDex.get().asFile.copyTo(File(d, "stub/micloner-rt.dex"), overwrite = true)
    }
}
val stubAssets = tasks.register<StubAssetTask>("stubAssets") {
    dex.set(project(":clonestub").layout.buildDirectory.file("stub/micloner-stub.dex"))
    outputDir.set(layout.buildDirectory.dir("generated/stubAssets"))
    loaderDex.set(project(":cloneloader").layout.buildDirectory.file("loader/micloner-loader.dex"))
    rtDex.set(project(":clonestub").layout.buildDirectory.file("stub/micloner-rt.dex"))
    dependsOn(":clonestub:stubDex", ":clonestub:rtDex", ":cloneloader:loaderDex")
}
androidComponents {
    onVariants { v -> v.sources.assets?.addGeneratedSourceDirectory(stubAssets, StubAssetTask::outputDir) }
}

dependencies {
    implementation(project(":engine"))
    implementation(project(":installer"))
    implementation(project(":sandbox"))
    implementation(project(":data"))

    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.graphics:graphics-shapes:1.1.0")
    implementation("androidx.palette:palette-ktx:1.1.0")
    implementation("dev.chrisbanes.haze:haze:2.2.0")
    implementation("dev.chrisbanes.haze:haze-blur:2.2.0")
    implementation("com.google.accompanist:accompanist-drawablepainter:0.37.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    implementation("androidx.biometric:biometric:1.4.0")
    // v1.5.0 #58 zstd-compressed backups (zstd-jni, BSD-2-Clause; native codec for each ABI)
    implementation("com.github.luben:zstd-jni:1.6.0-1@aar")
}
