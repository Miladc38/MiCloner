// Pure-JVM cloning engine: unit-testable on desktop, consumed by the Android app.
plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm")
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { jvmToolchain(17) }
dependencies {
    // REAndroid ARSCLib 1.4.0 (Apache-2.0) from Maven Central, repacked without its bundled
    // android.* / org.xmlpull.* stub classes (they clash with the Android framework).
    api(files("libs/arsclib-1.4.0-nostubs.jar"))
    compileOnly(files("libs/arsclib-1.4.0-android-stubs.jar"))
    api("com.android.tools.build:apksig:9.5.3")
    // Data helper (TAR / index / exporter / importer are pure Java and shared with the in-clone stub).
    api(project(":clonestub"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    // v1.7.7 dex-level code patches ("Remove ads", "Allow screenshots"): Google's smali/dexlib2 fork (BSD-3-Clause).
    api("com.android.tools.smali:smali-dexlib2:3.0.9")
    // v1.5.0 #84 manifest diff: java-diff-utils (Apache-2.0), Myers diff.
    api("io.github.java-diff-utils:java-diff-utils:4.15")
    // v1.5.0 #58 zstd for .mcdata (zstd-jni, BSD-2). The app bundles the Android aar; the JVM jar is for tests.
    compileOnly("com.github.luben:zstd-jni:1.6.0-1")
    testImplementation("com.github.luben:zstd-jni:1.6.0-1")
    testImplementation(files("libs/arsclib-1.4.0-android-stubs.jar"))
    testImplementation("junit:junit:4.13.2")
    // v1.7.7 tests assemble small smali fixtures (ad SDK shapes, FLAG_SECURE call sites)
    testImplementation("com.android.tools.smali:smali:3.0.9")
    testImplementation("org.xerial:sqlite-jdbc:3.54.1.0")
}
tasks.test {
    dependsOn(":clonestub:stubDex", ":clonestub:rtDex")
    systemProperty("rtDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-rt.dex").get().asFile.absolutePath)
    systemProperty("adSdkDir", rootProject.file("../work/corpus/adsdk").absolutePath)
    systemProperty("sampleApk", System.getenv("SAMPLE_APK") ?: rootProject.file("engine/src/test/resources/sample.apk").absolutePath)
    systemProperty("stubDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-stub.dex").get().asFile.absolutePath)
    systemProperty("miclonerApk", rootProject.file("../dist/MiCloner-v1.1.0.apk").absolutePath)
    systemProperty("reportTxt", rootProject.file("../files/uploads/micloner-report-20261206-141438-e52ab4ae0277.txt").absolutePath)
    systemProperty("devicesJson", rootProject.file("app/src/main/assets/devices/devices.json").absolutePath)
    systemProperty("corpusDir", rootProject.file("../work/corpus").absolutePath)
    systemProperty("releaseApk", rootProject.file("../dist/MiCloner-v1.3.2.apk").absolutePath)
    // Small heap on purpose: the large-file test proves streaming (no whole-file buffering).
    maxHeapSize = "512m"
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Manual probe on real APKs (not part of :engine:test). REAL_APK_DIR / OUT_DIR env.
tasks.register<Test>("probeRealApk") {
    dependsOn(":clonestub:stubDex", ":clonestub:rtDex")
    systemProperty("rtDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-rt.dex").get().asFile.absolutePath)
    environment("ADS_APK_DIR", System.getenv("ADS_APK_DIR") ?: "")
    environment("ADS_OUT_DIR", System.getenv("ADS_OUT_DIR") ?: "")
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching("*RealApkProbe*") }
    systemProperty("stubDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-stub.dex").get().asFile.absolutePath)
    maxHeapSize = "2g"
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// v1.7.0 corpus run (research/15): CORPUS_LIST / OUT_DIR / MIXES / SHARD env. Not part of :engine:test.
tasks.register<Test>("corpus") {
    dependsOn(":clonestub:stubDex", ":clonestub:rtDex")
    systemProperty("rtDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-rt.dex").get().asFile.absolutePath)
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    filter { includeTestsMatching("*CorpusHarness*") }
    systemProperty("stubDex", project(":clonestub").layout.buildDirectory.file("stub/micloner-stub.dex").get().asFile.absolutePath)
    systemProperty("devicesJson", rootProject.file("app/src/main/assets/devices/devices.json").absolutePath)
    systemProperty("corpusDir", rootProject.file("../work/corpus").absolutePath)
    maxHeapSize = (System.getenv("CORPUS_HEAP") ?: "2600m")
    outputs.upToDateWhen { false }
    testLogging { events("passed", "failed", "skipped"); showStandardStreams = true; exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}
tasks.register("printTestCp") { doLast { println("CP=" + sourceSets["test"].runtimeClasspath.asPath) } }
