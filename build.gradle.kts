plugins {
    id("com.android.application") version "9.5.3" apply false
    id("com.android.library") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("org.jetbrains.kotlin.jvm") version "2.4.21" apply false
}

// Sandbox only (overnight 2026-12-07): build outputs outside the project tree to keep the workspace small.
// Opt-in with -Pmicloner.tmpBuild=true; CI and normal builds keep the default build/ dirs.
if ((findProperty("micloner.tmpBuild") ?: "false") == "true") {
    allprojects {
        layout.buildDirectory.set(file("/tmp/mcbuild/${project.name}"))
        tasks.withType<Test>().configureEach { workingDir = file("/tmp/mcbuild/wd-${project.name}").also { it.mkdirs() } }
    }
}
