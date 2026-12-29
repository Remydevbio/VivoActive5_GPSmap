package com.remydevbio.runpath.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

data class P(val lat: Double, val lon: Double)

const val M_PER_DEG = 111194.93

fun metres(a: P, b: P): Double =
    hypot((b.lon - a.lon) * M_PER_DEG * cos(Math.toRadians((a.lat + b.lat) / 2)), (b.lat - a.lat) * M_PER_DEG)

fun length(pts: List<P>): Double = pts.zipWithNext(::metres).sum()

/** Turn types of docs/PROTOCOL.md: 1 slight, 2 normal, 3 sharp, 4 U-turn; negative = left. */
data class Turn(val index: Int, val type: Int)

/** The way between two stops. [turns] is null when they are unknown (imported tracks). */
data class Leg(val pts: List<P>, val turns: List<Turn>?) {
    val metres = length(pts)

    fun reversed() = Leg(
        pts.reversed(),
        turns?.reversed()?.map { Turn(pts.lastIndex - it.index, if (abs(it.type) == 4) it.type else -it.type) },
    )

    /** Pieces of about [gap] metres that keep every point. Only for legs without turns. */
    fun split(gap: Double): List<Leg> {
        val out = ArrayList<Leg>()
        var from = 0
        var run = 0.0
        for (i in 1 until pts.lastIndex) {
            run += metres(pts[i - 1], pts[i])
            if (run >= gap && length(pts.subList(i, pts.size)) > gap / 2) { out += Leg(pts.subList(from, i + 1).toList(), null); from = i; run = 0.0 }
        }
        return out + Leg(pts.subList(from, pts.size).toList(), null)
    }

    companion object {
        fun straight(a: P, b: P) = Leg(listOf(a, b), emptyList())
    }
}

/** The route being drawn: stops placed by the user, joined by legs (always stops - 1). */
data class Plan(val stops: List<P> = emptyList(), val legs: List<Leg> = emptyList()) {
    val metres = legs.sumOf { it.metres }
    val ready get() = legs.isNotEmpty() && metres > 20
    val closed get() = legs.isNotEmpty() && metres(stops.first(), stops.last()) < 15

    fun outAndBack() = Plan(stops + stops.dropLast(1).reversed(), legs + legs.reversed().map { it.reversed() })

    /** Imported tracks are one long leg; stops along the way let the user change a part of them. */
    fun editable(): Plan {
        val gap = maxOf(400.0, metres / 40)
        val cut = legs.flatMap { if (it.turns == null) it.split(gap) else listOf(it) }
        return if (cut.size == legs.size) this else Plan(cut.map { it.pts.first() } + stops.last(), cut)
    }

    /** All points in one line, with junction turns and the turns made at the stops. */
    fun path(): Leg {
        val pts = ArrayList<P>()
        val turns = ArrayList<Turn>()
        for (leg in legs) {
            // Shared points are written once.
            val skip = if (pts.isNotEmpty() && metres(pts.last(), leg.pts.first()) < 1.0) 1 else 0
            val base = pts.size - skip
            pts += leg.pts.drop(skip)
            if (base > 0 && base < pts.lastIndex) turnType(angleAt(pts, base)).let { if (it != 0) turns += Turn(base, it) }
            leg.turns?.forEach { if (base + it.index in 1 until pts.lastIndex) turns += Turn(base + it.index, it.type) }
        }
        return Leg(pts, if (legs.any { it.turns == null }) null else turns)
    }
}

/** Direction change at a point in degrees, right positive, measured over about 12 m each side. */
fun angleAt(pts: List<P>, i: Int): Double {
    var a = i - 1
    while (a > 0 && metres(pts[a], pts[i]) < 12) a--
    var b = i + 1
    while (b < pts.lastIndex && metres(pts[i], pts[b]) < 12) b++
    return (bearing(pts[i], pts[b]) - bearing(pts[a], pts[i]) + 540).mod(360.0) - 180
}

private fun bearing(a: P, b: P) =
    atan2((b.lon - a.lon) * cos(Math.toRadians(a.lat)), b.lat - a.lat) * 180 / PI

/** Same limits as Turn.classify on the watch. */
fun turnType(deg: Double): Int {
    val t = when (val a = abs(deg)) {
        in 0.0..<40.0 -> 0
        else -> if (a < 60) 1 else if (a < 120) 2 else if (a < 160) 3 else 4
    }
    return if (deg < 0) -t else t
}
