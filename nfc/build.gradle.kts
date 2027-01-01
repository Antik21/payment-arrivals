import kotlinx.validation.KotlinApiBuildTask
import kotlinx.validation.KotlinApiCompareTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinJvmCompile

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.dokka)
}

apply(from = rootProject.file("gradle/publishing.gradle.kts"))

dokka {
    moduleName = "payment-arrivals-nfc"
}

android {
    namespace = "io.github.antik21.arrivals.nfc"
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()
    resourcePrefix = "arrivals_nfc_"

    defaultConfig {
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        // Nothing here needs more; the lowest that consumer-check builds an application against.
        aarMetadata.minCompileSdk = 31
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }

    testOptions.unitTests {
        // Lets the service be constructed on the JVM.
        isReturnDefaultValues = true
        all { test ->
            // Read by ManifestTest.
            test.inputs.dir("src/main").withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }

    lint {
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        warningsAsErrors = true
        abortOnError = true
        checkTestSources = true
        // Versions are pinned on purpose, so a new release elsewhere must not break the build.
        disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
    }
}

kotlin {
    explicitApi()
    coreLibrariesVersion =
        libs.versions.kotlinStdlib
            .get()
    compilerOptions {
        moduleName = "payment-arrivals-nfc"
        languageVersion = KotlinVersion.fromVersion(libs.versions.kotlinLanguage.get())
        apiVersion = languageVersion
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

// The Kotlin plugin's abiValidation() is not wired to AGP's built-in Kotlin (docs/adr/0035): same task names by hand.
val abiTools = configurations.create("abiTools")

val abiDump =
    tasks.register<KotlinApiBuildTask>("dumpReleaseAbi") {
        runtimeClasspath.from(abiTools)
        inputClassesDirs.from(
            tasks.named<KotlinJvmCompile>("compileReleaseKotlin").flatMap { it.destinationDirectory },
        )
        outputApiFile = layout.buildDirectory.file("abi/nfc.api")
    }

val checkKotlinAbi =
    tasks.register<KotlinApiCompareTask>("checkKotlinAbi") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        projectApiFile.set(layout.projectDirectory.file("api/nfc.api"))
        generatedApiFile.set(abiDump.flatMap { it.outputApiFile })
    }

tasks.register<Copy>("updateKotlinAbi") {
    from(abiDump)
    into("api")
}

tasks.named("check") {
    dependsOn(checkKotlinAbi)
}

dependencies {
    abiTools(libs.asm)
    abiTools(libs.asm.tree)
    abiTools(libs.kotlin.metadata)

    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
