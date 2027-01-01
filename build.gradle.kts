plugins {
    base
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.dokka) apply false
    alias(libs.plugins.binary.compatibility) apply false
    alias(libs.plugins.room) apply false
}

val ktlint =
    configurations.create("ktlint") {
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
            attribute(
                TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                objects.named(TargetJvmEnvironment.STANDARD_JVM),
            )
        }
    }

dependencies {
    add(ktlint.name, libs.ktlint.cli)
}

val kotlinFiles =
    fileTree(rootDir) {
        include("**/*.kt", "**/*.kts")
        exclude("**/build/**", "**/.gradle/**", "**/.kotlin/**")
    }

val ktlintArguments = listOf("**/*.kt", "**/*.kts", "!**/build/**")

val ktlintCheck =
    tasks.register<JavaExec>("ktlintCheck") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        classpath = ktlint
        mainClass = "io.github.ktlint.core.Main"
        args = ktlintArguments
        inputs.files(kotlinFiles, ".editorconfig")
        outputs.upToDateWhen { true }
        // ktlint walks the build directories too, and fails on a file that a clean deletes under it.
        mustRunAfter(allprojects.map { project -> project.tasks.matching { it.name == "clean" } })
    }

tasks.register<JavaExec>("ktlintFormat") {
    group = "formatting"
    classpath = ktlint
    mainClass = "io.github.ktlint.core.Main"
    args = listOf("--format") + ktlintArguments
}

val checkFileLength =
    tasks.register("checkFileLength") {
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        val files = kotlinFiles
        val root = rootDir
        inputs.files(files)
        outputs.upToDateWhen { true }
        doLast {
            val tooLong =
                files.files
                    .map { it to it.readLines().size }
                    .filter { (_, lines) -> lines > 400 }
            check(tooLong.isEmpty()) {
                tooLong.joinToString("\n") { (file, lines) -> "${file.relativeTo(root)}: $lines lines, limit 400" }
            }
        }
    }

tasks.check {
    dependsOn(ktlintCheck, checkFileLength)
}

// Module checks pull in the repository-wide ones, so `:core:build` alone cannot skip them.
subprojects {
    tasks.matching { it.name == "check" }.configureEach {
        dependsOn(ktlintCheck, checkFileLength)
    }
}
