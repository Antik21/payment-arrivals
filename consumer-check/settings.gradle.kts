// A separate build: it sees the library only as a consumer does, through the Maven repository in ../build/repo.
pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        // -PfromCentral is for after a release: the same project against what Maven Central serves.
        if (!providers.gradleProperty("fromCentral").isPresent) {
            exclusiveContent {
                forRepository { maven { url = uri("../build/repo") } }
                filter { includeGroup("io.github.antik21") }
            }
        }
        google()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") { from(files("../gradle/libs.versions.toml")) }
    }
}

rootProject.name = "consumer-check"
include(":jvm")
// A compiler older than the Android plugin's own cannot build the application: check such a one on the JVM alone.
if (!providers.gradleProperty("jvmOnly").isPresent) include(":android", ":nfc-only")
