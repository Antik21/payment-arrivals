package io.github.antik21.arrivals.nfc

import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertEquals

/** What the system reads before any code of the library runs. */
class ManifestTest {
    private val manifest = parse("src/main/AndroidManifest.xml")
    private val hce = parse("src/main/res/xml/arrivals_nfc_apdu_service.xml")

    // Unit tests run in the module directory.
    private fun parse(path: String): Element =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File(path))
            .documentElement

    private fun Element.all(tag: String): List<Element> {
        val nodes = getElementsByTagName(tag)
        return List(nodes.length) { nodes.item(it) as Element }
    }

    private fun Element.android(name: String): String = getAttributeNS(ANDROID, name)

    @Test
    fun `only the system can bind the exported service`() {
        val service = manifest.all("service").single()

        assertEquals(".PaymentTagService", service.android("name"))
        assertEquals("true", service.android("exported"))
        assertEquals("android.permission.BIND_NFC_SERVICE", service.android("permission"))
        assertEquals(
            "android.nfc.cardemulation.action.HOST_APDU_SERVICE",
            service.all("action").single().android("name"),
        )
        val metaData = service.all("meta-data").single()
        assertEquals("android.nfc.cardemulation.host_apdu_service", metaData.android("name"))
        assertEquals("@xml/arrivals_nfc_apdu_service", metaData.android("resource"))
    }

    @Test
    fun `NFC hardware is not required to install`() {
        val features = manifest.all("uses-feature").associate { it.android("name") to it.android("required") }

        assertEquals(mapOf("android.hardware.nfc" to "false", "android.hardware.nfc.hce" to "false"), features)
    }

    @Test
    fun `the service needs an unlocked device`() {
        assertEquals("true", hce.android("requireDeviceUnlock"))
    }

    @Test
    fun `one group in category other registers the NDEF application the tag answers`() {
        val group = hce.all("aid-group").single()
        val aid = group.all("aid-filter").single().android("name")

        assertEquals("other", group.android("category"))
        assertEquals("D2760000850101", aid)
        val select = hex("00A4040007" + aid)
        assertEquals("9000", Type4Tag { NdefFile.EMPTY }.process(select).status())
    }

    private companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
    }
}
