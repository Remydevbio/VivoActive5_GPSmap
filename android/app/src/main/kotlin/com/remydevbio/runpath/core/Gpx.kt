package com.remydevbio.runpath.core

import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object Gpx {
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
