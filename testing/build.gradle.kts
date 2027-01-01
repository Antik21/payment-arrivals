import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
    alias(libs.plugins.dokka)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

java {
    withSourcesJar()
}

dokka {
    moduleName = "payment-arrivals-testing"
}

// Maven's way to say the same: a version in brackets is the only one allowed.
the<PublishingExtension>().publications.withType<MavenPublication>().configureEach {
    val exact = "[$version]"
    pom.withXml {
        val dependencies = asElement().getElementsByTagName("dependency")
        (0 until dependencies.length)
            .map { dependencies.item(it) as org.w3c.dom.Element }
            .filter { it.getElementsByTagName("artifactId").item(0).textContent == "payment-arrivals-core" }
            .forEach { it.getElementsByTagName("version").item(0).textContent = exact }
    }
}

lint {
    warningsAsErrors = true
    abortOnError = true
    checkTestSources = true
    disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
}

kotlin {
    explicitApi()
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
    coreLibrariesVersion =
        libs.versions.kotlinStdlib
            .get()
    compilerOptions {
        moduleName = "payment-arrivals-testing"
        languageVersion = KotlinVersion.fromVersion(libs.versions.kotlinLanguage.get())
        apiVersion = languageVersion
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

tasks.test {
    // StorageExampleTest compares the page with the compiled example.
    inputs.file(rootProject.file("docs/storage.md"))
}

dependencies {
    api(project(":core"))
    // :testing calls what no version promises to keep (ADR 0029), so a consumer must get the matching :core.
    constraints {
        api("io.github.antik21:payment-arrivals-core") {
            version { strictly(project.version.toString()) }
        }
    }

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.coroutines.test)
}
