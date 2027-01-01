plugins {
    id("com.android.application")
}

// An application with :nfc alone: it must not need the compileSdk that :core brings.
android {
    namespace = "consumer.nfconly"
    compileSdk = 31

    defaultConfig {
        applicationId = "consumer.nfconly"
        minSdk =
            libs.versions.minSdk
                .get()
                .toInt()
    }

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

    // An old compileSdk is the point here, and this application goes nowhere.
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    val version = providers.gradleProperty("libraryVersion").get()
    implementation("io.github.antik21:payment-arrivals-nfc:$version")
}
