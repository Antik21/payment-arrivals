import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension
import org.jetbrains.kotlin.gradle.plugin.getKotlinPluginVersion

plugins {
    application
}

apply(plugin = "org.jetbrains.kotlin.jvm")

// A floor is checked only if the asked compiler is the one in use: a dependency could have raised it.
providers.gradleProperty("consumerKotlin").orNull?.let { check(getKotlinPluginVersion() == it) }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

configure<KotlinJvmProjectExtension> {
    compilerOptions.jvmTarget = JvmTarget.JVM_17
    sourceSets.getByName("main").kotlin.srcDir("../shared")
}

application {
    mainClass = "consumer.MainKt"
}

val r8 = configurations.create("r8")

dependencies {
    val version = providers.gradleProperty("libraryVersion").get()
    "implementation"("io.github.antik21:payment-arrivals-core:$version")
    "implementation"("io.github.antik21:payment-arrivals-testing:$version")
    r8("com.android.tools:r8:${libs.versions.r8.get()}")
}

// The rules a shrinker is expected to take from the jars; the command-line R8 is handed them explicitly.
val libraryRules =
    tasks.register("libraryRules") {
        val jars = configurations.runtimeClasspath
        val rules = layout.buildDirectory.file("r8/library-rules.pro")
        inputs.files(jars)
        outputs.file(rules)
        doLast {
            val found =
                jars.get().files.flatMap { jar ->
                    zipTree(jar)
                        .matching { include("META-INF/proguard/**", "META-INF/com.android.tools/r8/**") }
                        .files
                        .map { "# ${jar.name}: ${it.name}\n${it.readText()}" }
                }
            rules.get().asFile.writeText(found.joinToString("\n"))
        }
    }

// Full-mode R8 writing class files, so that what it leaves can be run without a device.
val shrunkJar = layout.buildDirectory.file("r8/shrunk.jar")
val shrink =
    tasks.register<JavaExec>("shrink") {
        val program = files(tasks.jar, configurations.runtimeClasspath)
        val rules = libraryRules.map { it.outputs.files.singleFile }
        val mapping = layout.buildDirectory.file("r8/mapping.txt")
        val jdk = javaLauncher.map { it.metadata.installationPath.asFile.absolutePath }
        inputs.files(program, rules, "r8-rules.pro")
        outputs.files(shrunkJar, mapping)
        classpath = r8
        mainClass = "com.android.tools.r8.R8"
        argumentProviders.add {
            listOf("--classfile", "--release", "--output", shrunkJar.get().asFile.path) +
                listOf("--lib", jdk.get(), "--pg-map-output", mapping.get().asFile.path) +
                listOf("--pg-conf", file("r8-rules.pro").path, "--pg-conf", rules.get().path) +
                program.files.map { it.path }
        }
    }

val runShrunk =
    tasks.register<JavaExec>("runShrunk") {
        classpath = files(shrunkJar)
        mainClass = "consumer.MainKt"
        dependsOn(shrink)
    }

tasks.check {
    dependsOn(tasks.run, runShrunk)
}
