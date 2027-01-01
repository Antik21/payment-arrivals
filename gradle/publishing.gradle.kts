// Shared by the published modules. No remote repository: docs/releasing.md has the upload, done by the owner.
apply(plugin = "maven-publish")
apply(plugin = "signing")

val artifact = "payment-arrivals-$name"
val projectUrl = "https://github.com/Antik21/payment-arrivals"
val summary =
    mapOf(
        "core" to "Solana Pay requests, payment detection, reconciliation and refunds for apps that receive payments",
        "nfc" to "Read-only NFC tag emulation that offers a Solana Pay request URI",
        "testing" to "Test helpers for applications that use payment-arrivals-core",
    ).getValue(name)
val android = plugins.hasPlugin("com.android.library")

// Maven Central requires this classifier; the content is Dokka HTML, the Kotlin form of the documentation.
val javadocJar =
    tasks.register<Jar>("javadocJar") {
        archiveClassifier = "javadoc"
        from(tasks.named("dokkaGeneratePublicationHtml"))
    }

configure<PublishingExtension> {
    repositories {
        maven {
            name = "buildDirectory"
            url = uri(rootProject.layout.buildDirectory.dir("repo"))
        }
    }
    publications {
        register<MavenPublication>("release") {
            artifactId = artifact
            artifact(javadocJar)
            pom {
                name = artifact
                description = summary
                url = projectUrl
                licenses {
                    license {
                        name = "The Apache License, Version 2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0.txt"
                    }
                }
                developers {
                    developer {
                        id = "Antik21"
                        name = "Antik21"
                        url = "https://github.com/Antik21"
                    }
                }
                scm {
                    url = projectUrl
                    connection = "scm:git:$projectUrl.git"
                    developerConnection = "scm:git:ssh://git@github.com/Antik21/payment-arrivals.git"
                }
            }
        }
    }
}

afterEvaluate {
    configure<PublishingExtension> {
        publications.named<MavenPublication>("release") {
            from(components[if (android) "release" else "java"])
        }
    }
}

// Signing exists only when a key comes from outside, as ORG_GRADLE_PROJECT_signingKey.
val signingKey = providers.gradleProperty("signingKey").orNull
if (!signingKey.isNullOrBlank()) {
    configure<SigningExtension> {
        useInMemoryPgpKeys(
            // The release script passes an empty id when the owner gave none; Gradle takes only null for that.
            providers.gradleProperty("signingKeyId").orNull?.takeIf { it.isNotBlank() },
            signingKey,
            // Without a password argument Gradle makes no signatory at all, so a key without one gets "".
            providers.gradleProperty("signingPassword").getOrElse(""),
        )
        sign(the<PublishingExtension>().publications)
    }
}
