// One classpath for both plugins, and the Android one only when the application is built.
buildscript {
    repositories {
        google()
        mavenCentral()
    }
    dependencies {
        val kotlin = providers.gradleProperty("consumerKotlin").getOrElse(libs.versions.kotlin.get())
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:$kotlin")
        if (findProject(":android") != null) {
            classpath("com.android.tools.build:gradle:${libs.versions.agp.get()}")
        }
    }
}
