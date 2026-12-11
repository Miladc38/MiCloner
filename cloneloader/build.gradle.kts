// v1.7.0 "Repackage – loader" runtime: a small dex shipped inside loader-mode clones (assets/micloner/loader.dex) and
// loaded by the clone's helper on Android 9+. The app's own dex files stay untouched; package / authority / permission
// names that the code still uses are redirected at the binder boundary instead (research/16).
// Pure Java, no AndroidX. Bundles LSPosed AndroidHiddenApiBypass (Apache-2.0) for access to framework internals.
import java.util.Properties

plugins { `java-library` }

val sdkDir: String = System.getenv("ANDROID_HOME") ?: Properties().run {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    getProperty("sdk.dir")
}
val androidJar = file("$sdkDir/platforms/android-35/android.jar")
val d8 = file("$sdkDir/build-tools/35.0.0/d8")

val bypassAar: Configuration by configurations.creating { isTransitive = false }
dependencies { bypassAar("org.lsposed.hiddenapibypass:hiddenapibypass:6.1@aar") }

/** classes.jar out of the HiddenApiBypass AAR (compiled in and dexed with the loader). */
val bypassJar by tasks.registering(Copy::class) {
    from({ zipTree(bypassAar.singleFile) }) { include("classes.jar") }
    into(layout.buildDirectory.dir("bypass"))
}
val bypassClasses = layout.buildDirectory.file("bypass/classes.jar")

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}
tasks.withType<JavaCompile>().configureEach {
    dependsOn(bypassJar)
    options.compilerArgs.addAll(listOf("-Xlint:-options", "-nowarn"))
    options.encoding = "UTF-8"
}
dependencies {
    compileOnly(files(androidJar))
    compileOnly(files(bypassClasses))
}

/** d8 → build/loader/micloner-loader.dex (min-api 28: only loaded on Android 9+). */
val loaderDex by tasks.registering(Exec::class) {
    val classes = sourceSets.main.get().output.classesDirs
    dependsOn(tasks.named("classes"), bypassJar)
    inputs.files(classes)
    val outDir = layout.buildDirectory.dir("loader/d8").get().asFile
    val outFile = layout.buildDirectory.file("loader/micloner-loader.dex").get().asFile
    outputs.file(outFile)
    doFirst { outDir.deleteRecursively(); outDir.mkdirs() }
    executable = d8.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--release", "--min-api", "28", "--lib", androidJar.absolutePath, "--output", outDir.absolutePath) +
            classes.asFileTree.matching { include("**/*.class") }.files.map { it.absolutePath } + bypassClasses.get().asFile.absolutePath
    })
    doLast { File(outDir, "classes.dex").copyTo(outFile, overwrite = true) }
}
