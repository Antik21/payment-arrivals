import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

android {
    namespace = "io.github.antik21.arrivals.sample"
    // Compose 1.13 requires the minor release 37.1.
    compileSdk {
        version =
            release(
                libs.versions.compileSdk
                    .get()
                    .toInt(),
            ) {
                minorApiLevel =
                    libs.versions.compileSdkMinor
                        .get()
                        .toInt()
            }
    }

    defaultConfig {
        applicationId = "io.github.antik21.arrivals.sample"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions.unitTests {
        // Robolectric, for the Room stores.
        isIncludeAndroidResources = true
        all { test ->
            // LocalPayer, the payer of a manual run against a local node.
            test.systemProperty("localPay", providers.gradleProperty("localPay").getOrElse(""))
            test.systemProperty(
                "localNode",
                providers.gradleProperty("localNode").getOrElse("http://127.0.0.1:8899"),
            )
            // Read by UnknownWordingTest.
            test.inputs.dir("src/main/res").withPathSensitivity(PathSensitivity.RELATIVE)
            // Read by MigrationTest.
            test.inputs.dir("schemas").withPathSensitivity(PathSensitivity.RELATIVE)
        }
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        checkTestSources = true
        // Versions are pinned on purpose, so a new release elsewhere must not break the build.
        disable += setOf("NewerVersionAvailable", "GradleDependency", "AndroidGradlePluginVersion")
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        allWarningsAsErrors = true
    }
}

dependencies {
    implementation(project(":core"))
    implementation(project(":nfc"))
    implementation(libs.web3.solana)
    implementation(libs.serialization.json)
    implementation(libs.wallet.adapter) {
        // Declared as a runtime dependency by mistake: it puts exported test activities into the release app.
        exclude(group = "androidx.test.ext")
    }
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.coroutines.android)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.viewmodel.navigation3)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.zxing.core)
    implementation(libs.graphics.shapes)
    debugImplementation(libs.compose.ui.tooling)
    // The activity that hosts a composable under test.
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(project(":testing"))
    testImplementation(libs.junit)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.compose.ui.test.junit4)
}
