package com.remydevbio.runpath.core

import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/**
 * A route kept on the phone. [map] is the street map already made for the watch, so sending
 * again works offline; [detail] tells whether it has buildings and green areas.
 */
data class Saved(val id: Int, val name: String, val plan: Plan, val map: List<String>? = null, val detail: Boolean = false)

/** [name], or with a number added when a route already has it. Names on the watch have 24 characters at most. */
fun freeName(name: String, taken: Collection<String>): String =
    if (name !in taken) name
    else generateSequence(2) { it + 1 }.map { n -> " $n".let { name.take(24 - it.length).trimEnd() + it } }.first { it !in taken }

/** One small JSON file per route, only in the app's private storage. */
class RouteStore(private val dir: File) {
    init { dir.mkdirs() }

    fun all(): List<Saved> = dir.listFiles { f -> f.name.matches(Regex("\\d+\\.json")) }.orEmpty()
        .sortedByDescending { it.lastModified() }.mapNotNull(::read)

    fun save(r: Saved) = write(File(dir, "${r.id}.json"), r)
    fun delete(id: Int) { File(dir, "$id.json").delete() }

    /** The unfinished drawing, so nothing is lost when Android closes the app. */
    var draft: Saved?
        get() = read(File(dir, "draft.json"))
        set(v) { File(dir, "draft.json").let { if (v == null) it.delete() else write(it, v) } }

    private fun write(f: File, r: Saved) {
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeText(toJson(r).toString())
        if (!tmp.renameTo(f)) throw java.io.IOException("Could not save the route")
    }

    private fun read(f: File): Saved? = try { fromJson(JSONObject(f.readText())) } catch (_: Exception) { null }

    companion object {
        private fun flat(pts: List<P>) = JSONArray().apply { pts.forEach { put(Math.round(it.lat * 1e7)); put(Math.round(it.lon * 1e7)) } }
        private fun points(a: JSONArray) = (0 until a.length() / 2).map { P(a.getLong(2 * it) / 1e7, a.getLong(2 * it + 1) / 1e7) }

        fun toJson(r: Saved) = JSONObject().put("id", r.id).put("name", r.name).put("stops", flat(r.plan.stops))
            .put("legs", JSONArray().apply {
                r.plan.legs.forEach { l ->
                    put(JSONObject().put("pts", flat(l.pts)).apply {
                        l.turns?.let { t -> put("turns", JSONArray().apply { t.forEach { put(it.index); put(it.type) } }) }
                    })
                }
            }).apply { r.map?.let { put("map", JSONArray(it)).put("detail", r.detail) } }

        fun fromJson(o: JSONObject): Saved {
            val legs = o.getJSONArray("legs")
            val map = o.optJSONArray("map")
            return Saved(o.getInt("id"), o.getString("name"), Plan(points(o.getJSONArray("stops")), (0 until legs.length()).map { i ->
                val l = legs.getJSONObject(i)
                val t = l.optJSONArray("turns")
                Leg(points(l.getJSONArray("pts")), t?.let { (0 until it.length() / 2).map { k -> Turn(it.getInt(2 * k), it.getInt(2 * k + 1)) } })
            }), map?.let { (0 until it.length()).map { i -> it.getString(i) } }, o.optBoolean("detail"))
        }
    }
}
