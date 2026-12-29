package com.remydevbio.runpath.core

import java.io.InputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object Gpx {
    /** A GPX 1.1 track, which Garmin Connect, Strava and other apps can open. */
    fun write(name: String, pts: List<P>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"RunPath\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("<trk><name>").append(text(name)).append("</name><trkseg>\n")
        // Never the decimal comma of the phone's language.
        for (p in pts) append(String.format(Locale.ROOT, "<trkpt lat=\"%.7f\" lon=\"%.7f\"/>\n", p.lat, p.lon))
        append("</trkseg></trk>\n</gpx>\n")
    }

    /** A file name every phone and computer accepts. */
    fun fileName(name: String): String =
        name.map { if (it < ' ' || it in "\\/:*?\"<>|") '_' else it }.joinToString("").trim(' ', '.').ifEmpty { "Route" } + ".gpx"

    private fun text(s: String) = s.filter { it >= ' ' }.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** Name and points of the first track, route or list of waypoints; null if there is none. */
    fun read(input: InputStream): Pair<String?, List<P>>? {
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
        val builder = factory.newDocumentBuilder()
        // Never load anything a file points to.
        builder.setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) }
        val doc = builder.parse(input)
        fun all(tag: String) = doc.getElementsByTagNameNS("*", tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
        val name = all("name").firstOrNull()?.textContent?.trim()?.ifEmpty { null }
        for (tag in listOf("trkpt", "rtept", "wpt")) {
            val pts = all(tag).mapNotNull { e ->
                val lat = e.getAttribute("lat").toDoubleOrNull()
                val lon = e.getAttribute("lon").toDoubleOrNull()
                if (lat == null || lon == null || lat !in -85.0..85.0 || lon !in -180.0..180.0) null else P(lat, lon)
            }
            if (pts.size > 1) return name to pts
        }
        return null
    }
}
