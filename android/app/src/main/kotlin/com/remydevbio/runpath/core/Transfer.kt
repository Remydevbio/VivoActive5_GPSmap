package com.remydevbio.runpath.core

import kotlinx.coroutines.TimeoutCancellationException

/** Sends one message and waits for the watch's reply to it. */
interface Link {
    suspend fun ask(msg: Map<String, Any>): Map<*, *>
}

class WatchError(message: String) : Exception(message)

class WatchRoute(val id: Int, val name: String, val metres: Int, val recorded: Boolean, val selected: Boolean)

/** Protocol rules on the phone side: one message at a time, lost replies are asked again. */
class Transfer(private val link: Link) {
    suspend fun send(messages: List<Map<String, Any>>, progress: (Int, Int) -> Unit) {
        var restarts = 0
        var i = 0
        while (i < messages.size) {
            progress(i, messages.size)
            val r = ask(messages[i])
            if (r["ok"] == true) { i++; continue }
            val err = r["err"].toString()
            // Another transfer interfered, or a repeated "end" was already done: begin again once.
            if (err in listOf("order", "missing") && restarts++ == 0) { i = 0; continue }
            throw WatchError(when (err) {
                "version" -> "RunPath on the watch has another version. Update both apps."
                "store" -> "The watch has no space left for this route. Delete one on the watch first."
                else -> "The watch refused the route ($err)."
            })
        }
        progress(messages.size, messages.size)
    }

    suspend fun list(): List<WatchRoute> {
        val r = ask(mapOf("t" to "list"))
        if (r["ok"] != true) throw WatchError("The watch could not list its routes.")
        val sel = (r["sel"] as? Number)?.toInt()
        return (r["routes"] as? List<*>).orEmpty().mapNotNull { e ->
            val v = e as? List<*> ?: return@mapNotNull null
            val id = (v.getOrNull(0) as? Number)?.toInt() ?: return@mapNotNull null
            WatchRoute(id, v.getOrNull(1).toString(), (v.getOrNull(2) as? Number)?.toInt() ?: 0, v.getOrNull(3) == true, id == sel)
        }
    }

    suspend fun delete(id: Int) {
        if (ask(mapOf("t" to "del", "id" to id))["ok"] != true) throw WatchError("The watch could not delete the route.")
    }

    /** Every message can be repeated safely, so a lost reply costs only time. */
    private suspend fun ask(msg: Map<String, Any>): Map<*, *> {
        repeat(2) { try { return link.ask(msg) } catch (_: TimeoutCancellationException) { } }
        throw WatchError("The watch does not answer. Check that RunPath is installed on it and that it is close to the phone.")
    }
}
