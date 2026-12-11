plugins { id("com.android.library") }
android {
    namespace = "com.milad.micloner.installer"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26; consumerProguardFiles("consumer-rules.pro") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Shizuku (Apache-2.0): silent install/uninstall through the shell identity when the user runs Shizuku.
    api("dev.rikka.shizuku:api:13.1.5")
    api("dev.rikka.shizuku:provider:13.1.5")
    // Hidden-API access for IPackageInstaller / PackageInstaller.Session constructors (Apache-2.0).
    implementation("org.lsposed.hiddenapibypass:hiddenapibypass:6.1")
    // v1.5.0 #89 root channel: libsu core (Apache-2.0) — same fixed verbs as the Shizuku path, run through su.
    api("com.github.topjohnwu.libsu:core:6.0.0")
}
