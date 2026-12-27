package io.github.antik21.arrivals.sample

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/** "Could not check" must never read as "not paid". */
class UnknownWordingTest {
    @Test
    fun unknownIsNeverWordedAsUnpaid() {
        val document =
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/values/strings.xml"))
        val nodes = document.getElementsByTagName("string")
        val strings =
            (0 until nodes.length).associate {
                nodes
                    .item(it)
                    .attributes
                    .getNamedItem("name")
                    .nodeValue to nodes.item(it).textContent.lowercase()
            }
        val shown =
            listOf(
                "status_unknown",
                "status_unknown_about",
                "status_checking_about",
                "status_retrying",
                "request_may_be_paid",
                "details_transfers_unread",
            )

        assertEquals("could not check", strings.getValue("status_unknown"))
        for (name in shown) {
            for (claim in listOf("not paid", "unpaid", "no payment", "not received", "no transfers")) {
                assertFalse(claim in strings.getValue(name), "$name says \"$claim\"")
            }
        }
    }
}
