package com.remydevbio.runpath.net

import com.remydevbio.runpath.BuildConfig
import com.remydevbio.runpath.core.Leg
import com.remydevbio.runpath.core.MapLine
import com.remydevbio.runpath.core.P
import com.remydevbio.runpath.core.Turn
import com.remydevbio.runpath.core.WatchEncoder
import com.remydevbio.runpath.core.metres
import java.io.IOException
import java.io.InputStream
import java.io.Reader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

class Place(val name: String, val at: P)

/** The free OpenStreetMap services. They ask for a named app and at most one request per second. */
object Osm {
    private const val ROUTER = "https://routing.openstreetmap.de/routed-foot/route/v1/foot/"
    private const val SEARCH = "https://nominatim.openstreetmap.org/search"
    private val OVERPASS = listOf(
        "https://overpass-api.de/api/interpreter",
        "https://overpass.private.coffee/api/interpreter",
    )
    private val gate = Mutex()
    private var last = 0L

    /** The walking way between two points, with the turns at real junctions. */
    suspend fun walk(a: P, b: P): Leg = withContext(Dispatchers.IO) {
        pace()
        parseWalk(get("$ROUTER${ll(a)};${ll(b)}?overview=false&steps=true&geometries=geojson"), a, b)
    }

    suspend fun search(text: String): List<Place> = withContext(Dispatchers.IO) {
        pace()
        val a = JSONArray(get("$SEARCH?format=jsonv2&limit=6&q=" + URLEncoder.encode(text, "UTF-8")))
        (0 until a.length()).map { a.getJSONObject(it) }
            .map { Place(it.getString("display_name"), P(it.getString("lat").toDouble(), it.getString("lon").toDouble())) }
    }

    /** Streets, paths, water and railways around a route, and with [detail] also buildings and green areas. The free servers are often busy, so this retries. */
    suspend fun mapAround(path: List<P>, detail: Boolean): List<MapLine> = withContext(Dispatchers.IO) {
        val body = "data=" + URLEncoder.encode(mapQuery(path, detail), "UTF-8")
        var error = IOException("No map server answered")
        for ((n, server) in listOf(OVERPASS[0], OVERPASS[1], OVERPASS[0]).withIndex()) {
            if (n > 0) delay(3000L * n)
            try { return@withContext request(server, body) { parseMap(it.reader(), detail) } } catch (e: IOException) { error = e }
        }
        throw error
    }

    internal fun mapQuery(path: List<P>, detail: Boolean): String {
        // One point per 150 m is enough for a search radius of 650 m.
        val sparse = ArrayList<P>()
        path.forEachIndexed { i, p -> if (i == 0 || i == path.lastIndex || metres(sparse.last(), p) > 150) sparse += p }
        val line = sparse.joinToString(",") { "%.5f,%.5f".format(Locale.ROOT, it.lat, it.lon) }
        val around = "(around:${WatchEncoder.CORRIDOR + 350},$line)"
        val areas = arrayListOf("[natural=water]$around")
        if (detail) {
            // Buildings are many: only those next to the route.
            areas += "[building](around:180,$line)"
            for (key in listOf("natural", "landuse", "leisure")) areas += "[$key~'^(${greens.joinToString("|")})$']$around"
        }
        return "[out:json][timeout:60];(way[highway]$around;way[waterway~'^(river|canal|stream)$']$around;way[railway=rail]$around;" +
            areas.joinToString("") { "way$it;" } + ");out tags geom;(" + areas.joinToString("") { "rel$it;" } + ");out geom;"
    }

    internal fun parseWalk(json: String, a: P, b: P): Leg {
        val pts = arrayListOf<P>()
        val turns = ArrayList<Turn>()
        val legs = JSONObject(json).getJSONArray("routes").getJSONObject(0).getJSONArray("legs")
        val steps = legs.getJSONObject(0).getJSONArray("steps")
        for (i in 0 until steps.length()) {
            val step = steps.getJSONObject(i)
            val line = step.getJSONObject("geometry").getJSONArray("coordinates")
            for (k in 0 until line.length()) {
                val p = line.getJSONArray(k).let { P(it.getDouble(1), it.getDouble(0)) }
                if (k == 0 && pts.isNotEmpty()) {
                    turnOf(step.getJSONObject("maneuver"))?.let { turns += Turn(pts.lastIndex, it) }
                }
                if (pts.lastOrNull() != p) pts += p
            }
        }
        // No way near the points: a straight line is better than nothing.
        if (pts.size < 2) return Leg.straight(a, b)
        return Leg(pts, turns.filter { it.index in 1 until pts.lastIndex })
    }

    private fun turnOf(m: JSONObject): Int? {
        val type = m.optString("type")
        val t = when (m.optString("modifier")) {
            "slight right" -> 1; "right" -> 2; "sharp right" -> 3; "uturn" -> 4
            "slight left" -> -1; "left" -> -2; "sharp left" -> -3
            else -> return null
        }
        return when (type) {
            "depart", "arrive", "exit roundabout", "exit rotary", "notification" -> null
            // The road only changes its name or bends: worth a signal when the bend is real.
            "new name", "continue" -> t.takeIf { abs(it) >= 2 }
            else -> t
        }
    }

    private val main = setOf("motorway", "trunk", "primary", "secondary", "tertiary")
    private val street = setOf("unclassified", "residential", "living_street", "pedestrian", "road", "service")
    private val paths = setOf("footway", "path", "track", "cycleway", "steps", "bridleway")

    private val greens = listOf("wood", "scrub", "grassland", "heath", "forest", "meadow", "grass", "orchard", "vineyard", "cemetery",
        "village_green", "recreation_ground", "park", "garden", "pitch", "golf_course")

    private fun areaOf(tags: JSONObject): Int? = when {
        tags.optString("building", "no") != "no" -> MapLine.BUILDING
        tags.optString("natural") == "water" -> MapLine.LAKE
        listOf("natural", "landuse", "leisure").any { tags.optString(it) in greens } -> MapLine.GREEN
        else -> null
    }

    private fun points(g: JSONArray?): List<P> =
        if (g == null) emptyList() else (0 until g.length()).mapNotNull { k -> g.optJSONObject(k)?.let { P(it.getDouble("lat"), it.getDouble("lon")) } }

    /** Closed outlines of a way or multipolygon, without the repeated last point. */
    private fun rings(w: JSONObject): List<List<P>> {
        if (w.optString("type") != "relation") {
            val g = points(w.optJSONArray("geometry"))
            return if (g.size > 3 && g.first() == g.last()) listOf(g.dropLast(1)) else emptyList()
        }
        val members = w.optJSONArray("members") ?: return emptyList()
        val parts = (0 until members.length()).map { members.getJSONObject(it) }.filter { it.optString("role") == "outer" }
            .map { points(it.optJSONArray("geometry")) }.filter { it.size > 1 }.toMutableList()
        val out = ArrayList<List<P>>()
        while (parts.isNotEmpty()) {
            var cur = parts.removeAt(0)
            while (cur.first() != cur.last()) {
                val i = parts.indexOfFirst { it.first() == cur.last() || it.last() == cur.last() }
                if (i < 0) break
                val p = parts.removeAt(i)
                cur = cur + if (p.first() == cur.last()) p.drop(1) else p.dropLast(1).asReversed()
            }
            if (cur.size > 3 && cur.first() == cur.last()) out += cur.dropLast(1)
        }
        return out
    }

    internal fun kindOf(tags: JSONObject): Int? {
        val h = tags.optString("highway").removeSuffix("_link")
        return when {
            h == "service" && tags.optString("service") in setOf("parking_aisle", "driveway") -> null
            h == "footway" && tags.optString("footway") in setOf("sidewalk", "crossing") -> null
            h in paths -> 0
            h in street -> 1
            h in main -> 2
            h.isNotEmpty() -> null
            tags.has("waterway") || tags.optString("natural") == "water" -> 3
            tags.optString("railway") == "rail" -> 4
            else -> null
        }
    }

    /**
     * Reads one element at a time: the answer for a long route through a city is over
     * 15 MB, too much to hold in a phone's memory as one JSON tree.
     */
    internal fun parseMap(json: Reader, detail: Boolean): List<MapLine> {
        val out = ArrayList<MapLine>()
        val rest = StringBuilder()      // everything except the elements
        val item = StringBuilder()
        var depth = 0
        var list = false                // inside the "elements" array
        var text = false
        var escaped = false
        val buf = CharArray(1 shl 16)
        while (true) {
            val n = json.read(buf)
            if (n < 0) break
            for (i in 0 until n) {
                val ch = buf[i]
                val before = depth
                if (text) {
                    if (escaped) escaped = false else if (ch == '\\') escaped = true else if (ch == '"') text = false
                } else when (ch) {
                    '"' -> text = true
                    '{', '[' -> { depth++; if (before == 1) list = ch == '[' }
                    '}', ']' -> depth--
                }
                if (list && max(before, depth) > 2) {
                    item.append(ch)
                    if (depth == 2) { out += lines(JSONObject(item.toString()), detail); item.setLength(0) }
                } else if (!list || before != depth) rest.append(ch)
                if (depth == 1) list = false
            }
        }
        // Overpass reports a timeout as a normal answer with a remark and missing data.
        if (JSONObject(rest.toString()).optString("remark").contains("error")) throw IOException("The map server ran out of time")
        return out
    }

    private fun lines(w: JSONObject, detail: Boolean): List<MapLine> {
        val tags = w.optJSONObject("tags") ?: return emptyList()
        val area = areaOf(tags)
        val outlines = if (area == null) emptyList() else rings(w)
        if (area != null && outlines.isNotEmpty()) {
            return if (area == MapLine.LAKE || detail) outlines.map { MapLine(area, it) } else emptyList()
        }
        val kind = kindOf(tags) ?: return emptyList()
        return if (w.has("geometry")) listOf(MapLine(kind, points(w.optJSONArray("geometry")))) else emptyList()
    }

    private fun ll(p: P) = "%.6f,%.6f".format(Locale.ROOT, p.lon, p.lat)

    private suspend fun pace() = gate.withLock {
        delay((last + 1000 - System.currentTimeMillis()).coerceIn(0, 1000))
        last = System.currentTimeMillis()
    }

    private fun get(url: String) = request(url, null) { it.readBytes().decodeToString() }

    private fun <T> request(url: String, body: String?, read: (InputStream) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 10_000
            c.readTimeout = if (body == null) 15_000 else 70_000
            c.setRequestProperty("User-Agent", "RunPath-Android/${BuildConfig.VERSION_NAME}")
            if (body != null) {
                c.doOutput = true
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            if (c.responseCode != 200) throw IOException("Server answered ${c.responseCode}")
            return c.inputStream.use(read)
        } finally {
            c.disconnect()
        }
    }
}
