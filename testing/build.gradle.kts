import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.android.lint)
}

group = "io.github.antik21.arrivals"

lint {
    warningsAsErrors = true
    abortOnError = true
    checkTestSources = true
    disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
}

kotlin {
    explicitApi()
    compilerOptions {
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

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.coroutines.test)
}
