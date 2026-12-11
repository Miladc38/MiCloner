// Plain-Java helper injected into every clone as an extra classesN.dex (see research/05-app-data-export.md §6).
// No Kotlin, no AndroidX: it runs inside arbitrary apps. Pure-Java parts (Tar, Json, Index, Exporter, Importer,
// Fence, Fs) are also used by the engine/app and unit-tested on the JVM.
import java.util.Properties

plugins { `java-library` }

val sdkDir: String = System.getenv("ANDROID_HOME") ?: Properties().run {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
    getProperty("sdk.dir")
}
val androidJar = file("$sdkDir/platforms/android-35/android.jar")
val d8 = file("$sdkDir/build-tools/35.0.0/d8")

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
}
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-Xlint:-options", "-nowarn"))
    options.encoding = "UTF-8"
}
dependencies {
    compileOnly(files(androidJar))
}

/** d8 → build/stub/micloner-stub.dex (min-api 21; bundled as an app asset, appended to clones at clone time). */
val stubDex by tasks.registering(Exec::class) {
    val classes = sourceSets.main.get().output.classesDirs
    dependsOn(tasks.named("classes"))
    inputs.files(classes)
    val outDir = layout.buildDirectory.dir("stub/d8").get().asFile
    val outFile = layout.buildDirectory.file("stub/micloner-stub.dex").get().asFile
    outputs.file(outFile)
    doFirst { outDir.deleteRecursively(); outDir.mkdirs() }
    executable = d8.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--release", "--min-api", "21", "--lib", androidJar.absolutePath, "--output", outDir.absolutePath) +
            classes.asFileTree.matching { include("**/*.class"); exclude("com/milad/micloner/rt/**") }.files.map { it.absolutePath }
    })
    doLast { File(outDir, "classes.dex").copyTo(outFile, overwrite = true) }
}

/**
 * v1.7.7 d8 → build/stub/micloner-rt.dex: the runtime of the "Remove ads" / "Allow screenshots" code patches
 * (package com.milad.micloner.rt only). Added to a clone as its own classesN.dex when the engine rewrote call sites.
 */
val rtDex by tasks.registering(Exec::class) {
    val classes = sourceSets.main.get().output.classesDirs
    dependsOn(tasks.named("classes"))
    inputs.files(classes)
    val outDir = layout.buildDirectory.dir("stub/d8rt").get().asFile
    val outFile = layout.buildDirectory.file("stub/micloner-rt.dex").get().asFile
    outputs.file(outFile)
    doFirst { outDir.deleteRecursively(); outDir.mkdirs() }
    executable = d8.absolutePath
    argumentProviders.add(CommandLineArgumentProvider {
        listOf("--release", "--min-api", "21", "--lib", androidJar.absolutePath, "--output", outDir.absolutePath) +
            classes.asFileTree.matching { include("com/milad/micloner/rt/**/*.class") }.files.map { it.absolutePath }
    })
    doLast { File(outDir, "classes.dex").copyTo(outFile, overwrite = true) }
}
