import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
}

group = "io.github.antik21.arrivals"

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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
}
