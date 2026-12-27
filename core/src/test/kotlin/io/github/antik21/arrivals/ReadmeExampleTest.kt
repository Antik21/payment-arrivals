package io.github.antik21.arrivals

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class ReadmeExampleTest {
    @Test
    fun `the README shows the compiled example`() {
        val shown = File("../README.md").readText().substringAfter("\n```kotlin\n").substringBefore("\n```\n")
        val compiled = File("src/test/kotlin/io/github/antik21/arrivals/UsageExample.kt").readText()

        assertEquals(compiled.trimEnd(), shown)
    }
}
