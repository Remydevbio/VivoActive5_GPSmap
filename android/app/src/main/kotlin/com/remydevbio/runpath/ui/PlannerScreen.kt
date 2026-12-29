package com.remydevbio.runpath.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.remydevbio.runpath.MainViewModel
import com.remydevbio.runpath.OnWatch
import com.remydevbio.runpath.R
import com.remydevbio.runpath.Sending
import com.remydevbio.runpath.Ui
import com.remydevbio.runpath.core.Gpx
import com.remydevbio.runpath.core.Saved
import com.remydevbio.runpath.core.km

private enum class Ask { Save, Send, StartOver, Cancel }

@Composable
fun PlannerScreen(vm: MainViewModel) {
    val ui by vm.ui.collectAsState()
    val snack = remember { SnackbarHostState() }
    var routes by rememberSaveable { mutableStateOf(false) }
    var ask by rememberSaveable { mutableStateOf<Ask?>(null) }
    var locate by rememberSaveable { mutableIntStateOf(0) }
    var top by remember { mutableIntStateOf(0) }
    var bottom by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val context = LocalContext.current
    LaunchedEffect(Unit) { vm.messages.collect { snack.showSnackbar(it) } }
    val cancel: () -> Unit = { if (ui.unsaved) ask = Ask.Cancel else vm.cancelEditing() }
    BackHandler(ui.editing && ui.id != null) { cancel() }
    BackHandler(ui.selected != null) { vm.select(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { ok -> ok }) locate++ }
    fun locateMe() {
        val need = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (need.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) locate++ else permission.launch(need)
    }

    Box(Modifier.fillMaxSize()) {
        MapPane(ui.plan, ui.editing, ui.selected, ui.layer, vm.focus, locate, with(density) { top.toDp() }, with(density) { bottom.toDp() },
            vm::tap, { vm.select(it) }, vm::mapOffline, Modifier.fillMaxSize())

        Column(Modifier.statusBarsPadding().padding(12.dp).align(Alignment.TopCenter).widthIn(max = 560.dp).onSizeChanged { top = it.height }) {
            Search(vm, ui)
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).onSizeChanged { bottom = it.height }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.Bottom) {
                Box(Modifier.weight(1f)) {
                    Text(ui.layer.credit, Modifier.background(Color(0xCCFFFFFF), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                        color = Color(0xFF333333), style = MaterialTheme.typography.labelSmall)
                }
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    LayerButton(ui.layer, vm::layer)
                    RoundButton(R.drawable.ic_locate, "Show my location") { locateMe() }
                }
            }
            SnackbarHost(snack)
            Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 8.dp) {
                Controls(vm, ui, onRoutes = { routes = true }, onAsk = { ask = it }, onCancel = cancel)
            }
        }
    }

    if (routes) RoutesSheet(vm, ui) { routes = false }
    when (val a = ask) {
        Ask.Save -> SaveDialog(ui.name, overwrite = ui.id != null, { ask = null }) { name, asNew -> ask = null; vm.save(name, asNew) }
        Ask.Send -> SendNameDialog(ui.name, ui.simpleMap, vm::simpleMap, { ask = null }) { ask = null; vm.send(it) }
        Ask.StartOver -> Confirm("Start over?", "This drawing is not saved.", "Discard drawing", { ask = null }, "Keep drawing") { ask = null; vm.new() }
        Ask.Cancel -> Confirm("Discard your changes?", "The saved route stays as it was.", "Discard changes", { ask = null }, "Keep editing") { ask = null; vm.cancelEditing() }
        null -> Unit
    }
    ui.sending?.let { SendDialog(vm, it) }
}

@Composable
private fun Search(vm: MainViewModel, ui: Ui) {
    var text by rememberSaveable { mutableStateOf("") }
    val focus = LocalFocusManager.current
    Surface(shape = RoundedCornerShape(28.dp), shadowElevation = 4.dp) {
        Column {
            TextField(
                text, { text = it }, Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text("Search a street or town") },
                leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                trailingIcon = {
                    if (text.isNotEmpty() || ui.places != null) IconButton({ text = ""; vm.closeSearch(); focus.clearFocus() }) {
                        Icon(painterResource(R.drawable.ic_close), "Clear search")
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); vm.search(text) }),
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            )
            ui.places?.forEach { p ->
                Text(p.name, Modifier.fillMaxWidth().clickable { vm.focus.tryEmit(listOf(p.at)); vm.closeSearch() }.padding(16.dp, 12.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun Controls(vm: MainViewModel, ui: Ui, onRoutes: () -> Unit, onAsk: (Ask) -> Unit, onCancel: () -> Unit) {
    val plan = ui.plan
    // Android does not know the GPX type and would name a second file "Loop.gpx (1)" instead of "Loop (1).gpx".
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { if (it != null) vm.exportGpx(it) }
    Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val sel = ui.selected
        if (sel != null) {
            Text(if (sel == 0) "Start point" else "Point ${sel + 1}", style = MaterialTheme.typography.titleLarge)
            Text("Tap the map to move it.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ vm.removeStop(sel) }) { Text("Remove point") }
                TextButton({ vm.select(null) }) { Text("Cancel") }
            }
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(when {
                    !ui.editing -> ui.name
                    ui.id != null -> "Edit ${ui.name}"
                    else -> "New route"
                }, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val length = if (plan.legs.isEmpty()) "" else km(plan.metres)
                Text(when {
                    !ui.editing -> length
                    plan.stops.isEmpty() -> "Tap the map where you want to start."
                    plan.legs.isEmpty() -> "Tap the next point of your route."
                    else -> "$length. Tap to go on, or tap a point to change it."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (ui.routing) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            IconButton(onRoutes) { Icon(painterResource(R.drawable.ic_list), "My routes") }
        }
        if (!ui.editing) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ vm.new() }, Modifier.weight(1f)) { IconLabel(R.drawable.ic_add, "New route") }
                OutlinedButton({ vm.startEditing() }, Modifier.weight(1f)) { IconLabel(R.drawable.ic_edit, "Edit") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ export.launch(Gpx.fileName(ui.name)) }, Modifier.weight(1f), enabled = plan.ready) { IconLabel(R.drawable.ic_export, "Export GPX") }
                Button({ vm.connect(); onAsk(Ask.Send) }, Modifier.weight(1f), enabled = plan.ready) { Text("Send to watch") }
            }
            return@Column
        }
        // Wraps instead of scrolling, so no action is hidden.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            FilterChip(ui.followPaths, { vm.followPaths(!ui.followPaths) }, { Text("Follow paths") })
            IconText(R.drawable.ic_undo, "Undo", ui.canUndo) { vm.undo() }
            IconText(R.drawable.ic_loop, "Close loop", plan.ready && !plan.closed) { vm.closeLoop() }
            IconText(R.drawable.ic_back, "There and back", plan.ready && !plan.closed) { vm.outAndBack() }
            if (ui.id == null) IconText(R.drawable.ic_delete, "Start over", plan.stops.isNotEmpty()) { onAsk(Ask.StartOver) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (ui.id != null) {
                OutlinedButton(onCancel, Modifier.weight(1f)) { Text("Cancel") }
                Button({ onAsk(Ask.Save) }, Modifier.weight(1f), enabled = plan.ready && !ui.routing) { Text("Save") }
                return@Row
            }
            OutlinedButton({ onAsk(Ask.Save) }, Modifier.weight(1f), enabled = plan.ready && !ui.routing) { Text("Save") }
            Button({ vm.connect(); onAsk(Ask.Send) }, Modifier.weight(1.4f), enabled = plan.ready && !ui.routing) { Text("Send to watch") }
        }
    }
}

@Composable
private fun IconText(@DrawableRes icon: Int, text: String, enabled: Boolean, onClick: () -> Unit) = TextButton(onClick, enabled = enabled) { IconLabel(icon, text) }

@Composable
private fun IconLabel(@DrawableRes icon: Int, text: String) {
    Icon(painterResource(icon), null, Modifier.size(20.dp))
    Text(text, Modifier.padding(start = 6.dp))
}

@Composable
private fun LayerButton(now: MapLayer, choose: (MapLayer) -> Unit) = Box {
    var open by remember { mutableStateOf(false) }
    RoundButton(R.drawable.ic_layers, "Choose the map") { open = true }
    DropdownMenu(open, { open = false }) {
        MapLayer.entries.forEach { l ->
            DropdownMenuItem(
                { Column { Text(l.title); Text(l.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                { open = false; choose(l) }, Modifier.semantics { selected = l == now },
                trailingIcon = { if (l == now) Icon(painterResource(R.drawable.ic_check), null) })
        }
    }
}

@Composable
private fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) =
    Surface(onClick, shape = RoundedCornerShape(50), shadowElevation = 4.dp) { Icon(painterResource(icon), label, Modifier.padding(14.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutesSheet(vm: MainViewModel, ui: Ui, close: () -> Unit) {
    var delete by remember { mutableStateOf<Saved?>(null) }
    // What to do after the user agreed to lose unsaved work.
    var leave by remember { mutableStateOf<(() -> Unit)?>(null) }
    fun go(action: () -> Unit) { if (ui.unsaved) leave = action else action() }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { vm.importGpx(it); close() } }
    ModalBottomSheet(close) {
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("My routes", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ go { pick.launch(arrayOf("*/*")) } }) { Text("Import GPX") }
                    TextButton({ go { vm.new(); close() } }) { Text("New route") }
                }
                if (ui.saved.isEmpty()) Text("Saved routes appear here.", Modifier.padding(vertical = 12.dp))
            }
            items(ui.saved, key = { it.id }) { r ->
                RouteRow(r.name, km(r.plan.metres), "Delete ${r.name}", { go { vm.open(r); close() } }) { delete = r }
            }
            item {
                HorizontalDivider(Modifier.padding(vertical = 12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("On the watch", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ vm.loadWatch() }, enabled = ui.onWatch != OnWatch.Loading) { Text(if (ui.onWatch == OnWatch.Unknown) "Show" else "Refresh") }
                }
                when (val w = ui.onWatch) {
                    OnWatch.Unknown -> Unit
                    OnWatch.Loading -> LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                    is OnWatch.Problem -> Text(w.text, Modifier.padding(vertical = 12.dp))
                    is OnWatch.Routes -> Column {
                        if (w.list.isEmpty()) Text("No routes on the watch.", Modifier.padding(vertical = 12.dp))
                        w.list.forEach { r ->
                            val note = listOfNotNull(km(r.metres.toDouble()), "recorded on the watch".takeIf { r.recorded }, "selected".takeIf { r.selected })
                            RouteRow(r.name, note.joinToString(", "), "Delete ${r.name} from the watch", null) { vm.deleteOnWatch(r.id) }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    leave?.let { action ->
        Confirm("Discard your changes?", "The route on the map has changes that are not saved.", "Discard changes", { leave = null }, "Keep editing") { leave = null; action() }
    }
    delete?.let { r ->
        Confirm("Delete ${r.name}?", "It stays on the watch if you sent it there.", "Delete", { delete = null }) { delete = null; vm.delete(r) }
    }
}

@Composable
private fun RouteRow(name: String, note: String, deleteLabel: String, open: (() -> Unit)?, delete: () -> Unit) =
    Row(Modifier.fillMaxWidth().then(if (open != null) Modifier.clickable(onClick = open) else Modifier).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(note, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(delete) { Icon(painterResource(R.drawable.ic_delete), deleteLabel) }
    }

@Composable
private fun SimpleMap(on: Boolean, change: (Boolean) -> Unit) =
    Row(Modifier.fillMaxWidth().toggleable(on, role = Role.Switch, onValueChange = change).padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text("Simple map", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            Text("No buildings or parks. Faster to send.", style = MaterialTheme.typography.bodyMedium)
        }
        Switch(on, null)
    }

@Composable
private fun NameField(text: String, change: (String) -> Unit) =
    OutlinedTextField(text, { change(it.take(24)) }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Name of the route") }, placeholder = { Text("Morning loop") })

@Composable
private fun SendNameDialog(name: String, simple: Boolean, onSimple: (Boolean) -> Unit, cancel: () -> Unit, ok: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(cancel, title = { Text("Send to watch") },
        text = {
            Column {
                NameField(text) { text = it }
                SimpleMap(simple, onSimple)
            }
        },
        confirmButton = { Button({ ok(text) }) { Text("Send to watch") } },
        dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

/** [ok] gets the name, and true to keep the old route and make another one. */
@Composable
private fun SaveDialog(name: String, overwrite: Boolean, cancel: () -> Unit, ok: (String, Boolean) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(cancel, title = { Text("Save route") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NameField(text) { text = it }
                if (overwrite) {
                    Button({ ok(text, true) }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Save as new route") }
                    OutlinedButton({ ok(text, false) }, Modifier.fillMaxWidth()) { Text("Overwrite saved route") }
                }
            }
        },
        confirmButton = { if (overwrite) TextButton(cancel) { Text("Cancel") } else Button({ ok(text, true) }) { Text("Save") } },
        dismissButton = { if (!overwrite) TextButton(cancel) { Text("Cancel") } })
}

@Composable
private fun Confirm(title: String, text: String, action: String, cancel: () -> Unit, back: String = "Cancel", ok: () -> Unit) =
    AlertDialog(cancel, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(ok) { Text(action) } }, dismissButton = { TextButton(cancel) { Text(back) } })

@Composable
private fun SendDialog(vm: MainViewModel, s: Sending) {
    val view = LocalView.current
    val working = s is Sending.Working
    LaunchedEffect(working) { view.keepScreenOn = working }
    val close = { vm.closeSending() }
    when (s) {
        is Sending.Working -> AlertDialog({}, title = { Text(s.text) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (s.part == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else LinearProgressIndicator({ s.part }, Modifier.fillMaxWidth())
                    Text(if (s.part == null) "Downloading the map from OpenStreetMap." else "Keep the watch close to the phone.")
                }
            }, confirmButton = { TextButton(close) { Text("Cancel") } })
        is Sending.NoMap -> AlertDialog(close, title = { Text("Street map not available") },
            text = {
                Text("The free map servers are busy or you are offline. The route is saved. You can try again, or send it " +
                    if (s.route.map == null) "without streets." else "with the map from last time.")
            },
            confirmButton = { Button({ vm.sendAgain(s.route, true) }) { Text("Try again") } },
            dismissButton = { TextButton({ vm.sendAgain(s.route, false) }) { Text(if (s.route.map == null) "Send without streets" else "Send last map") } })
        is Sending.Failed -> AlertDialog(close, title = { Text("Not sent") }, text = { Text(s.text) },
            confirmButton = { Button({ vm.sendAgain(s.route, s.route.map != null) }) { Text("Try again") } },
            dismissButton = { TextButton(close) { Text("Close") } })
        is Sending.Done -> AlertDialog(close, title = { Text("On the watch") },
            text = { Text("${s.name} is selected in RunPath. You can leave the phone at home.") },
            confirmButton = { Button(close) { Text("OK") } })
    }
}
