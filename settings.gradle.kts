pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        // v1.5.0 #89: libsu (Apache-2.0, topjohnwu) is published on JitPack only; limited to that one group.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.topjohnwu.libsu") }
        }
    }
}
rootProject.name = "MiCloner"
include(":app", ":engine", ":installer", ":sandbox", ":data", ":clonestub", ":cloneloader")
