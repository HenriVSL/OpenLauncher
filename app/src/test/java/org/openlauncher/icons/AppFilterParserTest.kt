package org.openlauncher.icons

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants

class AppFilterParserTest {

    /** Real XML → start tags, via the JDK's StAX parser (android's XmlPullParser isn't on the JVM). */
    private fun tags(xml: String): Sequence<XmlTag> {
        val r = XMLInputFactory.newInstance().createXMLStreamReader(StringReader(xml))
        val out = ArrayList<XmlTag>()
        while (r.hasNext()) {
            if (r.next() == XMLStreamConstants.START_ELEMENT) {
                val attrs = (0 until r.attributeCount).associate { r.getAttributeLocalName(it) to r.getAttributeValue(it) }
                out += XmlTag(r.localName, attrs)
            }
        }
        return out.asSequence()
    }

    private val sample = """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <iconback img1="iconback_a" img2="iconback_b" />
            <iconmask img1="iconmask" />
            <iconupon img1="iconupon" />
            <scale factor="0.75" />
            <!-- comment -->
            <item component="ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main}" drawable="chrome" />
            <item component="ComponentInfo{org.example/.MainActivity}" drawable="example" />
            <item component="ComponentInfo{com.android.chrome/com.google.android.apps.chrome.Main}" drawable="chrome_alt" />
            <item component="ComponentInfo{broken}" drawable="nope" />
            <item component=":LAUNCHER_ACTION_APP_DRAWER" drawable="drawer" />
            <item component="ComponentInfo{com.a/com.a.B}" drawable="" />
            <calendar component="ComponentInfo{com.cal/com.cal.Main}" prefix="cal_" />
        </resources>
    """.trimIndent()

    @Test
    fun parsesComponentsAndPackDecorations() {
        val f = AppFilterParser.parse(tags(sample))
        assertEquals("chrome", f.drawableFor("com.android.chrome", "com.google.android.apps.chrome.Main"))
        assertEquals("example", f.drawableFor("org.example", "org.example.MainActivity"))
        assertEquals(listOf("iconback_a", "iconback_b"), f.iconBacks)
        assertEquals("iconmask", f.iconMask)
        assertEquals("iconupon", f.iconUpon)
        assertEquals(0.75f, f.scale, 0.0001f)
    }

    @Test
    fun firstMappingWinsAndJunkIsSkipped() {
        val f = AppFilterParser.parse(tags(sample))
        assertEquals(2, f.components.size)
        assertEquals(listOf("chrome", "example"), f.drawables)
        assertNull(f.drawableFor("com.a", "com.a.B"))
    }

    @Test
    fun parseComponentHandlesVariants() {
        assertEquals("a.b/a.b.C", AppFilterParser.parseComponent("ComponentInfo{a.b/a.b.C}"))
        assertEquals("a.b/a.b.C", AppFilterParser.parseComponent("ComponentInfo{a.b/.C}"))
        assertEquals("a.b/a.b.C", AppFilterParser.parseComponent("  ComponentInfo{ a.b / a.b.C }  "))
        assertNull(AppFilterParser.parseComponent("ComponentInfo{a.b}"))
        assertNull(AppFilterParser.parseComponent("ComponentInfo{/C}"))
        assertNull(AppFilterParser.parseComponent("ComponentInfo{a.b/}"))
        assertNull(AppFilterParser.parseComponent("a.b/a.b.C"))
        assertNull(AppFilterParser.parseComponent(""))
    }

    @Test
    fun badScaleFallsBackToOne() {
        val f = AppFilterParser.parse(sequenceOf(XmlTag("scale", mapOf("factor" to "abc"))))
        assertEquals(1f, f.scale, 0f)
        val g = AppFilterParser.parse(sequenceOf(XmlTag("scale", mapOf("factor" to "-2"))))
        assertEquals(1f, g.scale, 0f)
    }

    @Test
    fun emptyDocumentGivesEmptyFilter() {
        val f = AppFilterParser.parse(tags("<resources/>"))
        assertEquals(AppFilter.EMPTY, f)
    }
}
