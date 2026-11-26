package com.meridian.data.remote

import com.meridian.data.remote.epg.XmlTvEvent
import com.meridian.data.remote.epg.XmlTvParser
import com.meridian.data.remote.epg.XmlTvTime
import java.io.ByteArrayOutputStream
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.util.zip.GZIPOutputStream
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.kxml2.io.KXmlParser

class XmlTvTest {
    private val hour = 3_600_000L
    private val fourPmUtc = ZonedDateTime.of(2026, 11, 25, 16, 0, 0, 0, ZoneOffset.UTC).toInstant().toEpochMilli()
    private val parser = XmlTvParser { KXmlParser() }

    private val document = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE tv SYSTEM "xmltv.dtd">
        <tv generator-info-name="test">
          <channel id="Kan11.il">
            <display-name lang="he">כאן 11</display-name>
            <display-name>Kan 11</display-name>
            <icon src="http://img/kan.png"/>
          </channel>
          <channel id="other"><display-name>Other</display-name></channel>
          <programme start="20261125180000 +0200" stop="20261125190000 +0200" channel="Kan11.il">
            <title lang="he">חדשות &amp; עוד</title>
            <desc lang="he">תיאור התוכנית</desc>
            <category>News</category>
            <rating><value>PG</value></rating>
          </programme>
          <programme start="20261125190000 +0200" channel="Kan11.il"><title>No stop</title></programme>
          <programme start="20261125180000 +0200" stop="20261125190000 +0200" channel="other"><title>Skipped</title></programme>
          <programme start="bad" stop="20261125190000" channel="Kan11.il"><title>Bad start</title></programme>
          <programme start="20261125200000 +0200" stop="20261125210000 +0200" channel="Kan11.il"><desc>No title</desc></programme>
        </tv>
    """.trimIndent().toByteArray(Charsets.UTF_8)

    private val expected = listOf(
        XmlTvEvent.Channel("Kan11.il", listOf("כאן 11", "Kan 11")),
        XmlTvEvent.Channel("other", listOf("Other")),
        XmlTvEvent.Programme("Kan11.il", fourPmUtc, fourPmUtc + hour, "חדשות & עוד", "תיאור התוכנית"),
        XmlTvEvent.Programme("Kan11.il", fourPmUtc + hour, fourPmUtc + 2 * hour, "No stop", null),
    )

    @Test
    fun `channels and wanted programmes are read with hebrew text intact`() {
        val events = parser.parse(document.inputStream()) { it == "Kan11.il" }.toList()

        assertEquals(expected, events)
    }

    @Test
    fun `all programmes are read when nothing is filtered`() {
        val titles = parser.parse(document.inputStream()).filterIsInstance<XmlTvEvent.Programme>().map { it.title }.toList()

        assertEquals(listOf("חדשות & עוד", "No stop", "Skipped"), titles)
    }

    @Test
    fun `gzip compressed guides are detected by content`() {
        val compressed = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(document) } }.toByteArray()

        assertEquals(expected, parser.parse(compressed.inputStream()) { it == "Kan11.il" }.toList())
    }

    @Test
    fun `timestamps honor their utc offset`() {
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125180000 +0200"))
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125110000 -0500"))
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125180000 +02:00"))
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125213000+0530"))
    }

    @Test
    fun `timestamps without an offset are utc and may be shortened`() {
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125160000"))
        assertEquals(fourPmUtc, XmlTvTime.parse(" 20261125160000 UTC "))
        assertEquals(fourPmUtc, XmlTvTime.parse("20261125160000Z"))
        assertEquals(fourPmUtc, XmlTvTime.parse("202611251600"))
        assertEquals(fourPmUtc - 16 * hour, XmlTvTime.parse("20261125"))
    }

    @Test
    fun `malformed timestamps are rejected`() {
        assertNull(XmlTvTime.parse(null))
        assertNull(XmlTvTime.parse(""))
        assertNull(XmlTvTime.parse("2026"))
        assertNull(XmlTvTime.parse("20261325000000"))
        assertNull(XmlTvTime.parse("20261125250000"))
        assertNull(XmlTvTime.parse("20261125160000 +99"))
    }
}
