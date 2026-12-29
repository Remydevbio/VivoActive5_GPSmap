package com.remydevbio.runpath

import com.remydevbio.runpath.core.Gpx
import com.remydevbio.runpath.core.Leg
import com.remydevbio.runpath.core.Link
import com.remydevbio.runpath.core.P
import com.remydevbio.runpath.core.Plan
import com.remydevbio.runpath.core.RouteStore
import com.remydevbio.runpath.core.Saved
import com.remydevbio.runpath.core.Transfer
import com.remydevbio.runpath.core.Turn
import com.remydevbio.runpath.core.WatchEncoder
import com.remydevbio.runpath.core.WatchError
import com.remydevbio.runpath.core.freeName
import com.remydevbio.runpath.core.metres
import com.remydevbio.runpath.net.Osm
import com.remydevbio.runpath.net.Tiles
import java.util.Base64
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun res(name: String) = javaClass.getResourceAsStream("/$name")!!
    private fun text(name: String) = res(name).readBytes().decodeToString()

    private val a = P(52.3600, 4.8700)
    private val north = P(52.3650, 4.8700)
    private val east = P(52.3650, 4.8780)

    /** The Python converter was checked against the watch; the app must send the same bytes. */
    private fun sameAsPython(file: String, maxBytes: Int, detail: Boolean) {
        val (name, pts) = Gpx.read(res("park.gpx"))!!
        val want = JSONArray(text(file))
        val parts = WatchEncoder.mapParts(pts, Osm.parseMap(res("park_osm.json").reader(), detail), maxBytes)
        val got = WatchEncoder.messages(want.getJSONObject(0).getInt("id"), name!!, Leg(pts, null), parts)
        assertEquals(want.length(), got.size)
        got.forEachIndexed { i, m ->
            val w = want.getJSONObject(i)
            assertEquals("message $i", w.keys().asSequence().associateWith { w.get(it) }, m)
        }
    }

    @Test fun fullMapMatchesPython() = sameAsPython("park_full.json", 44 * 1024, true)
    @Test fun simpleMapMatchesPython() = sameAsPython("park_simple.json", 44 * 1024, false)
    @Test fun reducedMapMatchesPython() = sameAsPython("park_small.json", 5 * 1024, true)

    @Test fun walkKeepsJunctionTurns() {
        val leg = Osm.parseWalk(text("walk.json"), a, north)
        assertEquals(886.0, leg.metres, 10.0)
        // right, slight right at a fork, right, left, right
        assertEquals(listOf(2, 1, 2, -2, 2), leg.turns!!.map { it.type })
    }

    @Test fun turnsPointAtTheRightPlaceAfterSimplifying() {
        val leg = Osm.parseWalk(text("walk.json"), a, north)
        val m = WatchEncoder.messages(5, "x", leg, emptyList())[0]
        val pts = Base64.getDecoder().decode(m["pts"] as String)
        val turns = Base64.getDecoder().decode(m["turns"] as String)
        assertEquals(5 * 3, turns.size)
        fun i16(b: ByteArray, i: Int) = (b[i].toInt() shl 8) or (b[i + 1].toInt() and 255)
        leg.turns!!.forEachIndexed { k, t ->
            val at = i16(turns, 3 * k) * 4
            val p = P((m["lat"] as Int) / 1e7 + i16(pts, at + 2) / 111194.93,
                (m["lon"] as Int) / 1e7 + i16(pts, at) / (111194.93 * Math.cos(Math.toRadians((m["lat"] as Int) / 1e7))))
            assertTrue("turn $k", com.remydevbio.runpath.core.metres(p, leg.pts[t.index]) < 1.5)
            assertEquals(t.type, turns[3 * k + 2].toInt() - 8)
        }
    }

    @Test fun stopsBecomeTurns() {
        val plan = Plan(listOf(a, north, east), listOf(Leg.straight(a, north), Leg.straight(north, east)))
        assertEquals(listOf(Turn(1, 2)), plan.path().turns)
        // There and back: turn right, turn round, then the same corner to the left.
        val back = plan.outAndBack()
        assertEquals(listOf(Turn(1, 2), Turn(2, 4), Turn(3, -2)), back.path().turns!!.map { if (it.type == -4) it.copy(type = 4) else it })
        assertEquals(plan.metres * 2, back.metres, 0.1)
        assertTrue(back.closed)
        assertEquals(back.legs.size + 1, back.stops.size)
    }

    @Test fun reversedLegMirrorsTurns() {
        val leg = Leg(listOf(a, north, east, P(52.37, 4.88)), listOf(Turn(1, 2), Turn(2, -1)))
        assertEquals(listOf(Turn(1, 1), Turn(2, -2)), leg.reversed().turns)
    }

    @Test fun importedTrackLeavesTurnsToTheWatch() {
        val plan = Plan(listOf(a, east), listOf(Leg(listOf(a, north, east), null)))
        assertNull(plan.path().turns)
        assertEquals("", WatchEncoder.messages(1, "x", plan.path(), emptyList())[0]["turns"])
    }

    @Test fun importedTrackCanBeEditedInParts() {
        val park = Gpx.read(res("park.gpx"))!!.second
        val long = (0..500).map { P(52.0 + it * 0.00009, 4.0 + (it % 2) * 0.00001) }
        for ((pts, count) in listOf(park to 2..2, long to 12..13)) {
            val plan = Plan(listOf(pts.first(), pts.last()), listOf(Leg(pts, null)))
            val parts = plan.editable()
            assertTrue("${parts.legs.size} parts", parts.legs.size in count)
            assertEquals(parts.legs.size + 1, parts.stops.size)
            parts.legs.forEachIndexed { i, l -> assertEquals(parts.stops[i], l.pts.first()); assertEquals(parts.stops[i + 1], l.pts.last()) }
            // The line itself must not change, and doing it twice must not cut again.
            assertEquals(plan.path(), parts.path())
            assertEquals(plan.metres, parts.metres, 0.01)
            assertEquals(parts, parts.editable())
        }
        // Routes drawn in the app keep the user's own points.
        val drawn = Plan(listOf(a, north), listOf(Leg.straight(a, north)))
        assertEquals(drawn, drawn.editable())
    }

    @Test fun newRoutesGetTheirOwnName() {
        assertEquals("Park", freeName("Park", listOf("Lake")))
        assertEquals("Park 3", freeName("Park", listOf("Park", "Park 2")))
        val long = "x".repeat(24)
        assertEquals("x".repeat(22) + " 2", freeName(long, listOf(long)))
    }

    /** After saving, the screen shows what the file holds; it must stay equal when read again. */
    @Test fun roundingToTheFileHappensOnce() {
        val s = Saved(3, "x", Plan(listOf(P(52.123456789, 4.987654321), P(-0.123456789, -4.98765432199)), listOf(Leg(listOf(P(52.123456789, 4.987654321), P(-0.123456789, -4.98765432199)), null))))
        val once = RouteStore.fromJson(RouteStore.toJson(s))
        assertEquals(once, RouteStore.fromJson(RouteStore.toJson(once)))
    }

    @Test fun whiteBorderPicturesAreDropped() {
        assertTrue(Tiles.isBlank("data.geopf.fr", 1651))
        assertEquals(false, Tiles.isBlank("data.geopf.fr", 8662))
        assertEquals(false, Tiles.isBlank("data.geopf.fr", -1))
        assertEquals(false, Tiles.isBlank("a.tile.opentopomap.org", 900))
    }

    @Test fun longRoutesAreLimited() {
        val zigzag = (0 until 6000).map { P(52.0 + it * 0.00005, 4.0 + (it % 2) * 0.0003) }
        val m = WatchEncoder.messages(1, "x", Leg(zigzag, null), emptyList())[0]
        assertTrue(Base64.getDecoder().decode(m["pts"] as String).size in 8..4000)
        assertThrows(WatchEncoder.TooBig::class.java) {
            WatchEncoder.messages(1, "x", Leg(listOf(P(50.0, 4.0), P(51.0, 4.0)), null), emptyList())
        }
    }

    @Test fun namesFitTheWatch() {
        assertEquals("Forêt d'été", WatchEncoder.cleanName(" Forêt \"d'été\" ").replace("  ", " "))
        assertEquals("Route", WatchEncoder.cleanName("<>"))
        assertEquals(24, WatchEncoder.cleanName("x".repeat(40)).length)
    }

    @Test fun savedRoutesSurviveARestart() {
        val dir = tmp.newFolder()
        val plan = Plan(listOf(a, east), listOf(Leg(listOf(a, north, east), listOf(Turn(1, 2)))))
        RouteStore(dir).run { save(Saved(7, "One", plan, listOf("AAA="), true)); draft = Saved(0, "", Plan(listOf(a))) }
        val again = RouteStore(dir)
        assertEquals(listOf(Saved(7, "One", plan, listOf("AAA="), true)), again.all())
        assertEquals(listOf(a), again.draft!!.plan.stops)
        java.io.File(dir, "8.json").writeText("{broken")
        assertEquals(1, again.all().size)
        again.delete(7)
        assertTrue(again.all().isEmpty())
    }

    /** A map saved by version 0.1.0 had streets only. */
    @Test fun olderSavedMapsAreSimple() {
        val o = RouteStore.toJson(Saved(7, "One", Plan(listOf(a, east), listOf(Leg.straight(a, east))), listOf("AAA="), true))
        o.remove("detail")
        assertEquals(false, RouteStore.fromJson(o).detail)
    }

    @Test fun outlinesInPiecesAreJoined() {
        fun pts(vararg p: Pair<Int, Int>) = p.joinToString(",", "[", "]") { "{\"lat\":${it.first},\"lon\":${it.second}}" }
        val json = """{"elements":[{"type":"relation","tags":{"landuse":"forest"},"members":[
            {"type":"way","role":"outer","geometry":${pts(0 to 0, 0 to 1, 1 to 1)}},
            {"type":"way","role":"inner","geometry":${pts(5 to 5, 5 to 6, 6 to 6, 5 to 5)}},
            {"type":"way","role":"outer","geometry":${pts(0 to 0, 1 to 0, 1 to 1)}}]},
            {"type":"way","tags":{"building":"no"},"geometry":${pts(0 to 0, 0 to 1, 1 to 1, 0 to 0)}}]}"""
        val got = Osm.parseMap(json.reader(), true).single()
        assertEquals(6, got.kind)
        assertEquals(listOf(P(0.0, 0.0), P(0.0, 1.0), P(1.0, 1.0), P(1.0, 0.0)), got.pts)
        assertTrue(Osm.parseMap(json.reader(), false).isEmpty())
    }

    @Test fun oddTextAndCutOffAnswersAreHandled() {
        val json = """{"a":{"b":[1,{"c":2}]},"elements":[
            {"type":"way","tags":{"highway":"path","name":"a \" } ] {"},"geometry":[{"lat":1,"lon":2},null,{"lat":1,"lon":3}]}],"z":[]}"""
        assertEquals(listOf(P(1.0, 2.0), P(1.0, 3.0)), Osm.parseMap(json.reader(), true).single().pts)
        assertTrue(Osm.parseMap("""{"elements":[]}""".reader(), true).isEmpty())
        assertThrows(org.json.JSONException::class.java) { Osm.parseMap(json.dropLast(30).reader(), true) }
    }

    @Test fun exportedGpxComesBackTheSame() {
        val (_, pts) = Gpx.read(res("park.gpx"))!!
        val old = java.util.Locale.getDefault()
        try {
            java.util.Locale.setDefault(java.util.Locale.FRANCE)
            val (name, back) = Gpx.read(Gpx.write("Tom & <Jo>'s \"loop\" é", pts).byteInputStream())!!
            assertEquals("Tom & <Jo>'s \"loop\" é", name)
            assertEquals(pts.size, back.size)
            pts.zip(back).forEach { (a, b) -> assertTrue(metres(a, b) < 0.02) }
        } finally {
            java.util.Locale.setDefault(old)
        }
        assertEquals("a_b_c.gpx", Gpx.fileName("a/b:c"))
        assertEquals("Route.gpx", Gpx.fileName(" .. "))
    }

    @Test fun badGpxIsRefused() {
        assertNull(Gpx.read("<gpx><trk/></gpx>".byteInputStream()))
        assertNotNull(Gpx.read("<gpx><rte><rtept lat='1' lon='2'/><rtept lat='1.1' lon='2'/></rte></gpx>".byteInputStream()))
    }

    @Test fun busyMapServerIsAnError() {
        assertThrows(java.io.IOException::class.java) { Osm.parseMap("""{"elements":[],"remark":"runtime error: timed out"}""".reader(), true) }
    }

    /** Follows source/Receiver.mc. [lose] drops the reply to that message number. */
    private class FakeWatch(val lose: Set<Int> = emptySet(), val full: Boolean = false) : Link {
        var asked = 0
        var tmpId: Any? = null
        var maps = 0
        val got = HashSet<Any?>()
        val saved = LinkedHashMap<Any?, Any?>()
        override suspend fun ask(msg: Map<String, Any>): Map<*, *> {
            val r = reply(msg)
            if (asked++ in lose) withTimeout(1) { kotlinx.coroutines.awaitCancellation() }
            return r
        }
        private fun ok(m: Map<String, Any>) = mapOf("t" to m["t"], "id" to m["id"], "ok" to true)
        private fun fail(m: Map<String, Any>, e: String) = mapOf("t" to m["t"], "ok" to false, "err" to e)
        private fun reply(m: Map<String, Any>): Map<*, *> = when (m["t"]) {
            "route" -> if (full) fail(m, "store") else { tmpId = m["id"]; maps = m["maps"] as Int; got.clear(); ok(m) }
            "map" -> if (tmpId != m["id"]) fail(m, "order") else { got += m["i"]; ok(m) }
            "end" -> if (tmpId != m["id"]) fail(m, "order") else if (got.size != maps) fail(m, "missing")
                else { saved[m["id"]] = true; tmpId = null; ok(m) }
            "list" -> mapOf("t" to "list", "ok" to true, "sel" to 7, "routes" to saved.keys.map { listOf(it, "One", 4200, false) })
            else -> { saved.remove(m["id"]); ok(m) }
        }
    }

    private val sample = WatchEncoder.messages(7, "One", Leg(listOf(a, north), emptyList()), listOf("AA==", "AA==", "AA=="))

    @Test fun transferArrivesWhicheverReplyIsLost() = runBlocking {
        for (lost in listOf(emptySet(), setOf(0), setOf(2), setOf(4))) {
            val w = FakeWatch(lose = lost)
            var last = 0 to 0
            Transfer(w).send(sample) { i, n -> last = i to n }
            assertEquals("lost $lost", setOf<Any?>(7), w.saved.keys)
            assertEquals(5 to 5, last)
        }
        val w = FakeWatch().also { Transfer(it).send(sample) { _, _ -> } }
        val r = Transfer(w).list().single()
        assertEquals(listOf(7, "One", 4200, true), listOf(r.id, r.name, r.metres, r.selected))
        Transfer(w).delete(7)
        assertTrue(w.saved.isEmpty())
    }

    @Test fun watchProblemsAreReported() {
        val full = assertThrows(WatchError::class.java) { runBlocking { Transfer(FakeWatch(full = true)).send(sample) { _, _ -> } } }
        assertTrue(full.message!!.contains("no space"))
        val silent = assertThrows(WatchError::class.java) { runBlocking { Transfer(FakeWatch(lose = (0..9).toSet())).send(sample) { _, _ -> } } }
        assertTrue(silent.message!!.contains("does not answer"))
    }
}
