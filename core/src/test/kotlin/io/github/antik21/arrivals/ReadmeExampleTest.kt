package io.github.antik21.arrivals

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadmeExampleTest {
    @Test
    fun `the README shows the compiled quick start`() {
        assertEquals(withoutImports(compiled("QuickStart.kt")), shownIn("../README.md"))
    }

    @Test
    fun `the usage guide shows the compiled example`() {
        assertEquals(compiled("UsageExample.kt"), shownIn("../docs/usage.md"))
    }

    private fun withoutImports(code: String): String = code.substringAfterLast("\nimport ").substringAfter("\n\n")

    private fun shownIn(document: String): String =
        File(document).readText().substringAfter("\n```kotlin\n").substringBefore("\n```\n")

    private fun compiled(name: String): String =
        File("src/test/kotlin/io/github/antik21/arrivals/$name").readText().trimEnd()
}
