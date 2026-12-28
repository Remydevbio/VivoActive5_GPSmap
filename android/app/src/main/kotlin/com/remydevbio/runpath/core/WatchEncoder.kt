package com.remydevbio.runpath.core

import java.io.ByteArrayOutputStream
import java.util.Base64
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.roundToInt

/**
 * A line or area of OpenStreetMap. Lines: 0 path, 1 street, 2 main road, 3 water, 4 railway.
 * Areas: 5 building, 6 green, 7 lake; an outline without its repeated last point.
 */
class MapLine(val kind: Int, val pts: List<P>) {
    companion object { const val BUILDING = 5; const val GREEN = 6; const val LAKE = 7 }
}

/**
 * Makes the compact messages of docs/PROTOCOL.md. This is the same algorithm as
 * tools/gpx2watch.py; a unit test checks that both give identical bytes.
 */
object WatchEncoder {
    const val CORRIDOR = 300
    const val MAX_MAP = 44 * 1024
    private const val MAX_POINTS = 1000
    private const val CELL = 250
    private const val PART = 6000
    private const val MAX_PARTS = 12
    /** Areas are drawn first and must come first in a cell; streets go on top of water. */
    private val drawOrder = listOf(6, 7, 5, 3, 4, 0, 1, 2)
    /** When the map is too big, detail goes in this order; streets go last. */
    private val dropOrder = listOf(5, 4, 0, 6, 3, 7, 1, 2)
    /** Buildings kept while the map is too big: within this distance, of at least this many m2. */
    private val buildingSteps = listOf(200 to 0, 150 to 0, 150 to 100, 120 to 200, 120 to 400, 0 to 0)

    class TooBig : Exception()

    private class XY(val x: Double, val y: Double)

    private class Projection(pts: List<P>) {
        val lat7 = round((pts.minOf { it.lat } + pts.maxOf { it.lat }) / 2 * 1e7).toInt()
        val lon7 = round((pts.minOf { it.lon } + pts.maxOf { it.lon }) / 2 * 1e7).toInt()
        private val lat = lat7 / 1e7
        private val lon = lon7 / 1e7
        private val k = M_PER_DEG * cos(Math.toRadians(lat))
        operator fun invoke(p: P) = XY((p.lon - lon) * k, (p.lat - lat) * M_PER_DEG)
    }

    private fun b64(b: ByteArray) = Base64.getEncoder().encodeToString(b)

    fun cleanName(name: String) = name.replace(Regex("[^\\p{L}\\p{N}_ .,'()+-]"), "").trim().take(24).ifEmpty { "Route" }

    fun messages(id: Int, name: String, path: Leg, mapParts: List<String>): List<Map<String, Any>> {
        val proj = Projection(path.pts)
        val (pts, turns) = encodeRoute(path.pts.map { proj(it) }, path.turns.orEmpty())
        val raw = Bytes().apply { pts.forEach { i16(it.first); i16(it.second) } }
        val turnBytes = Bytes().apply { turns.forEach { i16(it.index); write(it.type + 8) } }
        val metres = pts.zipWithNext { a, b -> hypot((a.first - b.first).toDouble(), (a.second - b.second).toDouble()) }.sum()
        return buildList {
            add(mapOf("t" to "route", "v" to 1, "id" to id, "name" to cleanName(name), "len" to round(metres).toInt(),
                "lat" to proj.lat7, "lon" to proj.lon7, "pts" to b64(raw.toByteArray()),
                "turns" to b64(turnBytes.toByteArray()), "maps" to mapParts.size))
            mapParts.forEachIndexed { i, d -> add(mapOf("t" to "map", "id" to id, "i" to i, "d" to d)) }
            add(mapOf("t" to "end", "id" to id, "sel" to true))
        }
    }

    /** Street map around the route as base64 parts. */
    fun mapParts(path: List<P>, lines: List<MapLine>, maxBytes: Int = MAX_MAP): List<String> {
        val proj = Projection(path)
        val route = encodeRoute(path.map { proj(it) }, emptyList()).first.map { XY(it.first.toDouble(), it.second.toDouble()) }
        val near = cellsNear(route)
        val cells = LinkedHashMap<Cell, MutableList<Line>>()
        for (l in lines) {
            if (l.pts.size < 2) continue
            if (l.kind >= MapLine.BUILDING) { addArea(cells, near, l.kind, l.pts.map { proj(it) }); continue }
            for ((c, part) in splitCells(simplify(l.pts.map { proj(it) }, 2.5))) {
                if (c !in near) continue
                val q = ArrayList<Pair<Int, Int>>()
                for (p in part) {
                    val v = local(p.x - c.x * CELL) to local(p.y - c.y * CELL)
                    if (q.isEmpty() || v != q.last()) q += v
                }
                if (q.size > 1) cells.getOrPut(c) { ArrayList() } += Line(l.kind, q)
            }
        }
        return pack(cells, near, maxBytes).map(::b64)
    }

    private fun addArea(cells: MutableMap<Cell, MutableList<Line>>, near: Map<Cell, Double>, kind: Int, ring: List<XY>) {
        val (least, tol0) = when (kind) { MapLine.BUILDING -> 30 to 1.2; MapLine.GREEN -> 300 to 3.0; else -> 60 to 2.5 }
        if (surface(ring) < least) return
        val xs = floor(ring.minOf { it.x } / CELL).toInt()..floor(ring.maxOf { it.x } / CELL).toInt()
        val ys = floor(ring.minOf { it.y } / CELL).toInt()..floor(ring.maxOf { it.y } / CELL).toInt()
        for ((c, d) in near) {
            if (c.x !in xs || c.y !in ys || (kind == MapLine.BUILDING && d > 260)) continue
            val part = clip(ring, c)
            if (part.size < 3 || surface(part) < 20) continue
            var tol = tol0
            var q: ArrayList<Pair<Int, Int>>
            while (true) {
                q = ArrayList()
                for (p in simplify(part + part.first(), tol).dropLast(1)) {
                    val v = local(p.x - c.x * CELL) to local(p.y - c.y * CELL)
                    if (q.isEmpty() || v != q.last()) q += v
                }
                if (q.size <= 31) break
                tol *= 1.4
            }
            if (q.size > 2) cells.getOrPut(c) { ArrayList() } += Line(kind, q)
        }
    }

    private fun surface(p: List<XY>): Double {
        var s = 0.0
        for (i in p.indices) { val a = p[i]; val b = p[(i + 1) % p.size]; s += a.x * b.y - b.x * a.y }
        return abs(s) / 2
    }

    /** The part of an outline inside one cell (Sutherland-Hodgman). */
    private fun clip(ring: List<XY>, c: Cell): List<XY> {
        var poly = ring
        for (side in 0..3) {
            val alongX = side < 2
            val lim = ((if (alongX) c.x else c.y) * CELL + (if (side % 2 == 1) CELL else 0)).toDouble()
            val sign = if (side % 2 == 1) -1 else 1
            val out = ArrayList<XY>()
            for (i in poly.indices) {
                val a = poly[i]
                val b = poly[(i + 1) % poly.size]
                val u = if (alongX) a.x else a.y
                val v = if (alongX) b.x else b.y
                val inA = (u - lim) * sign >= 0
                if (inA) out += a
                if (inA != (v - lim) * sign >= 0) {
                    val f = (lim - u) / (v - u)
                    out += XY(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y))
                }
            }
            poly = out
            if (poly.size < 3) return emptyList()
        }
        return poly
    }

    private fun local(v: Double) = round(v).toInt().coerceIn(0, CELL)

    private fun segDist(p: XY, a: XY, b: XY): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val l2 = dx * dx + dy * dy
        val f = if (l2 == 0.0) 0.0 else max(0.0, min(1.0, ((p.x - a.x) * dx + (p.y - a.y) * dy) / l2))
        return hypot(p.x - a.x - f * dx, p.y - a.y - f * dy)
    }

    /**
     * Douglas-Peucker in one pass: for each point the largest tolerance at which it
     * is still needed (0 below [floor]), so trying other tolerances costs nothing.
     */
    private fun importance(pts: List<XY>, floor: Double, fixed: Collection<Int>): DoubleArray {
        val need = DoubleArray(pts.size)
        val ends = (fixed + 0 + pts.lastIndex).toSortedSet().toList()
        ends.forEach { need[it] = Double.MAX_VALUE }
        val stack = ArrayDeque(ends.zipWithNext { a, b -> Triple(a, b, Double.MAX_VALUE) })
        while (stack.isNotEmpty()) {
            val (a, b, above) = stack.removeLast()
            var best = floor
            var at = -1
            for (i in a + 1 until b) {
                val d = segDist(pts[i], pts[a], pts[b])
                if (d > best) { best = d; at = i }
            }
            if (at >= 0) {
                val n = min(above, best)
                need[at] = n
                stack += Triple(a, at, n)
                stack += Triple(at, b, n)
            }
        }
        return need
    }

    private fun simplify(pts: List<XY>, tol: Double) = importance(pts, tol, emptyList()).let { n -> pts.filterIndexed { i, _ -> n[i] > tol } }

    /** At most 1000 whole-metre points. Points with a turn are always kept. */
    private fun encodeRoute(xy: List<XY>, turns: List<Turn>): Pair<List<Pair<Int, Int>>, List<Turn>> {
        val used = turns.distinctBy { it.index }.take(MAX_POINTS / 2)
        val fixed = used.map { it.index }
        var tol = 2.0
        val need = importance(xy, tol, fixed)
        while (need.count { it > tol } > MAX_POINTS) tol *= 1.08
        val keep = xy.indices.filter { need[it] > tol }
        val out = ArrayList<Pair<Int, Int>>()
        val at = HashMap<Int, Int>()
        for (i in keep) {
            val p = round(xy[i].x).toInt() to round(xy[i].y).toInt()
            if (max(abs(p.first), abs(p.second)) > 32000) throw TooBig()
            if (out.isEmpty() || p != out.last()) out += p
            at[i] = out.lastIndex
        }
        return out to used.map { Turn(at.getValue(it.index), it.type) }.distinctBy { it.index }
    }

    private data class Cell(val x: Int, val y: Int)
    private class Line(val kind: Int, val pts: List<Pair<Int, Int>>)

    /** Cells within the corridor, with their distance to the route. */
    private fun cellsNear(route: List<XY>): Map<Cell, Double> {
        val near = LinkedHashMap<Cell, Double>()
        val reach = ceil(CORRIDOR.toDouble() / CELL).toInt() + 1
        for ((a, b) in route.zipWithNext()) {
            val steps = max(1, floor(hypot(a.x - b.x, a.y - b.y) / 50).toInt())
            for (s in 0..steps) {
                val x = a.x + s.toDouble() / steps * (b.x - a.x)
                val y = a.y + s.toDouble() / steps * (b.y - a.y)
                val cx = floor(x / CELL).toInt()
                val cy = floor(y / CELL).toInt()
                for (i in -reach..reach) for (j in -reach..reach) {
                    val c = Cell(cx + i, cy + j)
                    val d = hypot((c.x + .5) * CELL - x, (c.y + .5) * CELL - y)
                    near[c] = min(near[c] ?: 1e9, d)
                }
            }
        }
        return near.filterValues { it < CORRIDOR + CELL * .7 }
    }

    /** Cuts a line at the cell borders. */
    private fun splitCells(line: List<XY>): List<Pair<Cell, List<XY>>> {
        val out = ArrayList<Pair<Cell, List<XY>>>()
        var cur = ArrayList<XY>()
        var cell: Cell? = null
        for ((a, b) in line.zipWithNext()) {
            val cuts = sortedSetOf(0.0, 1.0)
            for ((p, q) in listOf(a.x to b.x, a.y to b.y)) {
                if (p == q) continue
                for (g in floor(min(p, q) / CELL).toInt() + 1 until ceil(max(p, q) / CELL).toInt()) cuts += (g * CELL - p) / (q - p)
            }
            for ((f, g) in cuts.toList().zipWithNext()) {
                val p = XY(a.x + f * (b.x - a.x), a.y + f * (b.y - a.y))
                val q = XY(a.x + g * (b.x - a.x), a.y + g * (b.y - a.y))
                val c = Cell(floor((p.x + q.x) / 2 / CELL).toInt(), floor((p.y + q.y) / 2 / CELL).toInt())
                if (c != cell) {
                    if (cur.size > 1) out += cell!! to cur
                    cur = arrayListOf(p)
                    cell = c
                }
                cur += q
            }
        }
        if (cur.size > 1) out += cell!! to cur
        return out
    }

    private fun encodeCell(c: Cell, lines: List<Line>): ByteArray {
        val body = Bytes()
        for (l in lines.sortedBy { drawOrder.indexOf(it.kind) }) {
            if (l.kind >= MapLine.BUILDING) {
                body.write((l.kind shl 5) or l.pts.size)
                l.pts.forEach { body.write(it.first); body.write(it.second) }
                continue
            }
            var i = 0
            while (i < l.pts.size - 1) {
                val part = l.pts.subList(i, min(i + 31, l.pts.size))
                body.write((l.kind shl 5) or part.size)
                part.forEach { body.write(it.first); body.write(it.second) }
                i += 30
            }
        }
        return Bytes().apply { i16(c.x); i16(c.y); i16(body.size()); write(body.toByteArray()) }.toByteArray()
    }

    /** A cell bigger than one message is trimmed to its most useful lines. */
    private fun fitCell(c: Cell, all: List<Line>): ByteArray {
        var lines = all.sortedWith(compareBy({ -dropOrder.indexOf(it.kind) }, { -it.pts.size }))
        while (true) {
            val b = encodeCell(c, lines)
            if (b.size <= PART) return b
            lines = lines.dropLast(1)
        }
    }

    /** Drops far-away detail until the map fits, then groups cells into messages. */
    private fun pack(start: Map<Cell, List<Line>>, near: Map<Cell, Double>, maxBytes: Int): List<ByteArray> {
        var cells = start
        fun enc() = cells.filterValues { it.isNotEmpty() }.mapValues { (c, l) -> fitCell(c, l) }
        var out = enc()
        for ((limit, least) in buildingSteps) {
            if (out.values.sumOf { it.size } <= maxBytes) break
            cells = cells.mapValues { (c, v) ->
                v.filter { l -> l.kind != MapLine.BUILDING || near.getValue(c) < limit && surface(l.pts.map { XY(it.first.toDouble(), it.second.toDouble()) }) >= least }
            }
            out = enc()
        }
        for (limit in listOf(300, 200, 120)) for (k in dropOrder.subList(1, 6)) {
            if (out.values.sumOf { it.size } <= maxBytes) break
            cells = cells.mapValues { (c, v) -> v.filter { it.kind != k || near.getValue(c) < limit } }
            out = enc()
        }
        val order = out.keys.sortedBy { near.getValue(it) }.toMutableList()
        while (order.sumOf { out.getValue(it).size } > maxBytes) order.removeAt(order.lastIndex)
        val parts = ArrayList<Bytes>()
        for (c in order.sortedWith(compareBy({ it.x }, { it.y }))) {
            val b = out.getValue(c)
            if (parts.isEmpty() || parts.last().size() + b.size > PART) parts += Bytes()
            parts.last().write(b)
        }
        return parts.take(MAX_PARTS).map { it.toByteArray() }
    }

    private class Bytes : ByteArrayOutputStream() {
        fun i16(v: Int) { write(v shr 8 and 255); write(v and 255) }
    }
}

fun km(m: Double): String = if (m < 1000) "${m.roundToInt()} m" else String.format(java.util.Locale.getDefault(), "%.2f km", m / 1000)
