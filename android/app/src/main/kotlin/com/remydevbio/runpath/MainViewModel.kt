package com.remydevbio.runpath

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.remydevbio.runpath.core.Gpx
import com.remydevbio.runpath.core.Leg
import com.remydevbio.runpath.core.P
import com.remydevbio.runpath.core.Plan
import com.remydevbio.runpath.core.RouteStore
import com.remydevbio.runpath.core.Saved
import com.remydevbio.runpath.core.Transfer
import com.remydevbio.runpath.core.WatchEncoder
import com.remydevbio.runpath.core.WatchError
import com.remydevbio.runpath.core.WatchRoute
import com.remydevbio.runpath.core.freeName
import com.remydevbio.runpath.net.Osm
import com.remydevbio.runpath.net.Place
import com.remydevbio.runpath.ui.MapLayer
import com.remydevbio.runpath.watch.GarminLink
import java.io.IOException
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface Sending {
    data class Working(val text: String, val part: Float?) : Sending
    /** The street map could not be downloaded; the route can go with the map it had, or without one. */
    data class NoMap(val route: Saved) : Sending
    data class Failed(val text: String, val route: Saved) : Sending
    data class Done(val name: String) : Sending
}

sealed interface OnWatch {
    data object Unknown : OnWatch
    data object Loading : OnWatch
    data class Problem(val text: String) : OnWatch
    data class Routes(val list: List<WatchRoute>) : OnWatch
}

data class Ui(
    val plan: Plan = Plan(),
    /** Taps on the map change the route. Off while a saved route is only shown. */
    val editing: Boolean = true,
    /** The route as it was when editing began. */
    val before: Plan = Plan(),
    /** The saved route on screen; null for a new drawing. */
    val id: Int? = null,
    val name: String = "",
    val map: List<String>? = null,
    val detail: Boolean = false,
    /** Leave buildings and green areas out of the map for the watch. */
    val simpleMap: Boolean = false,
    val selected: Int? = null,
    val followPaths: Boolean = true,
    val routing: Boolean = false,
    val canUndo: Boolean = false,
    val saved: List<Saved> = emptyList(),
    val places: List<Place>? = null,
    val sending: Sending? = null,
    val onWatch: OnWatch = OnWatch.Unknown,
    val layer: MapLayer = MapLayer.Streets,
) {
    val unsaved get() = editing && plan != before
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val store = RouteStore(app.filesDir.resolve("routes"))
    private val link = GarminLink(app)
    private val transfer = Transfer(link)
    val watch = link.state
    private val settings = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    val ui = MutableStateFlow(Ui(
        simpleMap = settings.getBoolean("simpleMap", false),
        layer = MapLayer.entries.firstOrNull { it.name == settings.getString("layer", null) } ?: MapLayer.Streets,
    ))
    val messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** Points the map should show; a single point is centred. */
    val focus = MutableSharedFlow<List<P>>(replay = 1)

    private val edits = Mutex()   // keeps quick taps in order
    private val history = ArrayDeque<Plan>()
    private var sendJob: Job? = null

    init {
        viewModelScope.launch {
            edits.withLock {
                val (draft, all) = withContext(Dispatchers.IO) { store.draft to store.all() }
                ui.update { it.copy(saved = all) }
                if (draft == null) return@withLock
                val own = all.firstOrNull { it.id == draft.id }
                if (own != null && own.plan == draft.plan) show(own)
                else {
                    show(draft)
                    ui.update { it.copy(id = own?.id, editing = true, before = own?.plan ?: Plan()) }
                }
                zoomTo(draft.plan)
            }
        }
    }

    override fun onCleared() = link.stop()

    // Drawing

    private fun edit(change: suspend (Plan) -> Plan?) = viewModelScope.launch {
        edits.withLock {
            if (!ui.value.editing) return@withLock
            val old = ui.value.plan
            ui.update { it.copy(routing = true) }
            val new = change(old)
            ui.update { it.copy(routing = false) }
            if (new == null || new == old) return@withLock
            history.addLast(old)
            if (history.size > 50) history.removeFirst()
            setPlan(new)
        }
    }

    private suspend fun setPlan(p: Plan) {
        ui.update { it.copy(plan = p, map = null, canUndo = history.isNotEmpty(), selected = null) }
        saveDraft()
    }

    private suspend fun saveDraft() {
        val u = ui.value
        withContext(Dispatchers.IO) {
            try { store.draft = if (u.plan.stops.isEmpty()) null else Saved(u.id ?: 0, u.name, u.plan, u.map, u.detail) } catch (_: IOException) { }
        }
    }

    private suspend fun leg(a: P, b: P): Leg {
        if (!ui.value.followPaths) return Leg.straight(a, b)
        return try {
            Osm.walk(a, b)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            messages.emit("No route from the server: a straight line was used. Undo to try again.")
            Leg.straight(a, b)
        }
    }

    /** Snapped legs start and end on a path, so the stop markers move there too. */
    private fun plan(stops: List<P>, legs: List<Leg>): Plan =
        if (legs.isEmpty()) Plan(stops) else Plan(legs.map { it.pts.first() } + legs.last().pts.last(), legs)

    fun tap(p: P) {
        val sel = ui.value.selected
        if (sel != null) { move(sel, p); return }
        edit { old ->
            if (old.stops.isEmpty()) Plan(listOf(p))
            else plan(old.stops + p, old.legs + leg(old.stops.last(), p))
        }
    }

    fun select(i: Int?) = ui.update { if (it.editing) it.copy(selected = i) else it }

    private fun move(i: Int, p: P) = edit { old ->
        if (i !in old.stops.indices) return@edit null
        val stops = old.stops.toMutableList().also { it[i] = p }
        val legs = old.legs.toMutableList()
        if (i > 0) legs[i - 1] = leg(stops[i - 1], p)
        if (i < legs.size) legs[i] = leg(p, stops[i + 1])
        plan(stops, legs)
    }

    fun removeStop(i: Int) = edit { old ->
        if (i !in old.stops.indices) return@edit null
        val stops = old.stops.toMutableList().also { it.removeAt(i) }
        val legs = old.legs.toMutableList()
        when {
            legs.isEmpty() -> Unit
            i == 0 -> legs.removeAt(0)
            i == old.stops.lastIndex -> legs.removeAt(legs.lastIndex)
            else -> { legs.removeAt(i); legs[i - 1] = leg(old.stops[i - 1], old.stops[i + 1]) }
        }
        plan(stops, legs)
    }

    fun closeLoop() = edit { old ->
        if (!old.ready || old.closed) null else plan(old.stops + old.stops.first(), old.legs + leg(old.stops.last(), old.stops.first()))
    }

    fun outAndBack() = edit { old -> if (old.ready) old.outAndBack() else null }

    fun undo() = viewModelScope.launch {
        edits.withLock { history.removeLastOrNull()?.let { setPlan(it) } }
    }

    fun followPaths(on: Boolean) = ui.update { it.copy(followPaths = on) }

    fun new() = viewModelScope.launch {
        edits.withLock {
            blank()
            saveDraft()
        }
    }

    private fun blank() {
        history.clear()
        ui.update { it.copy(plan = Plan(), editing = true, before = Plan(), id = null, name = "", map = null, canUndo = false, selected = null) }
    }

    /** Lets the user change the saved route on screen. The file stays as it is until [save]. */
    fun startEditing() = viewModelScope.launch {
        edits.withLock {
            ui.update { if (it.editing) it else it.plan.editable().let { p -> it.copy(plan = p, before = p, editing = true) } }
        }
    }

    /** Back to the saved route. */
    fun cancelEditing() = viewModelScope.launch {
        edits.withLock {
            val u = ui.value
            u.saved.firstOrNull { it.id == u.id }?.let { show(it) } ?: blank()
            saveDraft()
        }
    }

    // Saved routes

    private fun show(r: Saved) {
        history.clear()
        ui.update { it.copy(plan = r.plan, editing = false, id = r.id, name = r.name, map = r.map, detail = r.detail, canUndo = false, selected = null) }
    }

    private fun zoomTo(p: Plan) { focus.tryEmit(p.path().pts.ifEmpty { p.stops }) }

    fun open(r: Saved) = viewModelScope.launch { edits.withLock { show(r); zoomTo(r.plan); saveDraft() } }

    fun save(name: String, asNew: Boolean) = viewModelScope.launch { store(name, asNew) }

    /** Writes over the saved route on screen, or makes another one with [asNew]. */
    private suspend fun store(name: String, asNew: Boolean = false): Saved? = edits.withLock {
        val u = ui.value
        if (!u.plan.ready) return@withLock null
        val clean = WatchEncoder.cleanName(name)
        val r = if (asNew || u.id == null) Saved(newId(u.saved), freeName(clean, u.saved.map { it.name }), u.plan, u.map, u.detail)
            else Saved(u.id, clean, u.plan, u.map, u.detail)
        if (!keep(r)) return@withLock null
        // The file has rounded coordinates; showing those keeps screen and file equal.
        val kept = ui.value.saved.firstOrNull { it.id == r.id } ?: r
        show(kept)
        saveDraft()
        kept
    }

    private suspend fun keep(r: Saved): Boolean = try {
        val all = withContext(Dispatchers.IO) { store.save(r); store.all() }
        ui.update { it.copy(saved = all) }
        true
    } catch (_: IOException) {
        messages.emit("The route could not be saved. Is the phone's storage full?")
        false
    }

    private fun newId(taken: List<Saved>): Int = generateSequence { Random.nextInt(1, 1_000_000_000) }.first { n -> taken.none { it.id == n } }

    fun delete(r: Saved) = viewModelScope.launch {
        edits.withLock {
            val all = withContext(Dispatchers.IO) { store.delete(r.id); store.all() }
            ui.update { it.copy(saved = all) }
            if (ui.value.id != r.id) return@withLock
            // Changes in progress stay on screen as a new drawing.
            if (ui.value.unsaved) ui.update { it.copy(id = null, before = Plan()) } else blank()
            saveDraft()
        }
    }

    fun importGpx(uri: Uri) = viewModelScope.launch {
        val found = withContext(Dispatchers.IO) {
            try { getApplication<Application>().contentResolver.openInputStream(uri)?.use { Gpx.read(it) } } catch (_: Exception) { null }
        }
        if (found == null) { messages.emit("No route found in this file."); return@launch }
        val (name, pts) = found
        val r = Saved(newId(ui.value.saved), WatchEncoder.cleanName(name ?: "Imported"), Plan(listOf(pts.first(), pts.last()), listOf(Leg(pts, null))))
        if (keep(r)) open(r)
    }

    /** Writes the saved route on screen to the file the user chose. */
    fun exportGpx(uri: Uri) = viewModelScope.launch {
        // Android may have closed the app behind the file screen: wait until the route is loaded again.
        val u = edits.withLock { ui.value }
        val done = u.plan.ready && withContext(Dispatchers.IO) {
            try {
                // "wt" also empties a longer file that is written over.
                getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!
                    .use { it.write(Gpx.write(u.name, u.plan.path().pts).toByteArray()) }
                true
            } catch (_: Exception) { false }
        }
        messages.emit(if (done) "${u.name} was exported as GPX." else "The file could not be written. Try another folder.")
    }

    fun search(text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        try {
            val found = Osm.search(text.trim())
            if (found.isEmpty()) messages.emit("Nothing found.") else ui.update { it.copy(places = found) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            messages.emit("Search needs an internet connection.")
        }
    }

    fun layer(l: MapLayer) {
        settings.edit().putString("layer", l.name).apply()
        ui.update { it.copy(layer = l) }
    }

    fun mapOffline() { messages.tryEmit("The map needs an internet connection.") }

    fun closeSearch() = ui.update { it.copy(places = null) }

    // Watch

    fun simpleMap(on: Boolean) {
        settings.edit().putBoolean("simpleMap", on).apply()
        ui.update { it.copy(simpleMap = on) }
    }

    fun connect() = link.start()

    fun send(name: String) {
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch { store(name)?.let { deliver(it, withMap = true) } }
    }

    fun sendAgain(r: Saved, withMap: Boolean) {
        sendJob?.cancel()
        sendJob = viewModelScope.launch { deliver(r, withMap) }
    }

    fun closeSending() { sendJob?.cancel(); ui.update { it.copy(sending = null) } }

    private suspend fun deliver(route: Saved, withMap: Boolean) {
        var r = route
        val say = { s: Sending -> ui.update { it.copy(sending = s) } }
        link.start()
        try {
            val path = r.plan.path()
            val detail = !ui.value.simpleMap
            if (withMap && (r.map == null || r.detail != detail)) {
                say(Sending.Working("Preparing the street map", null))
                val parts = try {
                    withContext(Dispatchers.Default) { WatchEncoder.mapParts(path.pts, Osm.mapAround(path.pts, detail)) }
                } catch (e: IOException) {
                    say(Sending.NoMap(r)); return
                } catch (e: org.json.JSONException) {
                    say(Sending.NoMap(r)); return
                }
                r = r.copy(map = parts, detail = detail)
                keep(r)
                // Only if the same drawing is still open.
                ui.update { if (it.id == r.id && it.plan == r.plan) it.copy(map = parts, detail = detail) else it }
                saveDraft()
            }
            val msgs = withContext(Dispatchers.Default) { WatchEncoder.messages(r.id, r.name, path, r.map.orEmpty()) }
            transfer.send(msgs) { i, n -> say(Sending.Working("Sending to the watch", i.toFloat() / n)) }
            say(Sending.Done(r.name))
        } catch (e: WatchError) {
            say(Sending.Failed(e.message!!, r))
        } catch (_: WatchEncoder.TooBig) {
            say(Sending.Failed("This route is more than 64 km across. Split it into parts.", r))
        }
    }

    fun loadWatch() = viewModelScope.launch { onWatch { } }
    fun deleteOnWatch(id: Int) = viewModelScope.launch { onWatch { transfer.delete(id) } }

    private suspend fun onWatch(first: suspend () -> Unit) {
        ui.update { it.copy(onWatch = OnWatch.Loading) }
        link.start()
        val s = try { first(); OnWatch.Routes(transfer.list()) } catch (e: WatchError) { OnWatch.Problem(e.message!!) }
        ui.update { it.copy(onWatch = s) }
    }
}
