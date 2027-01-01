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
    moduleName = "payment-arrivals-core"
}

lint {
    warningsAsErrors = true
    abortOnError = true
    checkTestSources = true
    // Versions are pinned on purpose, so a new release elsewhere must not break the build.
    disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
    // Concerns SecureRandom before Android 4.4; the library's consumers start far above it.
    disable += "TrulyRandom"
}

kotlin {
    explicitApi()
    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
    coreLibrariesVersion =
        libs.versions.kotlinStdlib
            .get()
    compilerOptions {
        moduleName = "payment-arrivals-core"
        languageVersion = KotlinVersion.fromVersion(libs.versions.kotlinLanguage.get())
        apiVersion = languageVersion
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
        // Blocks JDK APIs newer than 17, which the bytecode target alone does not.
        freeCompilerArgs.add("-Xjdk-release=17")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
}

dependencies {
    api(libs.coroutines.core)
    api(libs.okhttp)
    implementation(libs.serialization.json)
    implementation(libs.web3.solana)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

tasks.test {
    // ReadmeExampleTest compares both documents with the compiled examples.
    inputs.files(rootProject.file("README.md"), rootProject.file("docs/usage.md"))
}

// Needs a Surfpool binary, so it stays out of `check`; see docs/test-plan.md.
val localNetworkTest: SourceSet = sourceSets.create("localNetworkTest")
kotlin.target.compilations.named(localNetworkTest.name) {
    associateWith(kotlin.target.compilations.getByName("main"))
    associateWith(kotlin.target.compilations.getByName("test"))
}
configurations.named(localNetworkTest.implementationConfigurationName) {
    extendsFrom(configurations.testImplementation.get())
}

tasks.register<Test>("localNetworkTest") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Runs the payment scenarios against a local Surfpool node."
    testClassesDirs = localNetworkTest.output.classesDirs
    classpath = localNetworkTest.runtimeClasspath
    val surfpool =
        providers.gradleProperty("surfpool").orElse(providers.environmentVariable("SURFPOOL")).orNull
    onlyIf {
        if (surfpool == null) logger.lifecycle("$path skipped: pass -Psurfpool=<binary> or set SURFPOOL.")
        surfpool != null
    }
    surfpool?.let { systemProperty("surfpool", it) }
    outputs.upToDateWhen { false }
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
