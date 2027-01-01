import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
}

android {
    namespace = "consumer.app"
    // The lowest that works: OkHttp's Android artifact asks for it.
    compileSdk =
        libs.versions.compileSdk
            .get()
            .toInt()

    defaultConfig {
        applicationId = "consumer.app"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
        targetSdk =
            libs.versions.targetSdk
                .get()
                .toInt()
    }

    // No rules of its own: what the libraries need has to arrive with them.
    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.named("main") { kotlin.directories.add("../shared") }
}

kotlin {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
}

dependencies {
    val version = providers.gradleProperty("libraryVersion").get()
    implementation("io.github.antik21:payment-arrivals-core:$version")
    implementation("io.github.antik21:payment-arrivals-nfc:$version")
}

// The service of :nfc is named only in its manifest: R8 must keep it under that name without a rule of ours.
val checkNfcKept =
    tasks.register("checkNfcKept") {
        val mapping = layout.buildDirectory.file("outputs/mapping/release/mapping.txt")
        dependsOn("minifyReleaseWithR8")
        doLast {
            val service = "io.github.antik21.arrivals.nfc.PaymentTagService"
            check(
                mapping
                    .get()
                    .asFile
                    .readLines()
                    .any { it == "$service -> $service:" },
            ) {
                "$service was removed or renamed by R8"
            }
        }
    }

tasks.named("check") {
    dependsOn(checkNfcKept)
}
