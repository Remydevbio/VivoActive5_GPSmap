package com.remydevbio.runpath.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.remydevbio.runpath.MainViewModel
import com.remydevbio.runpath.OnWatch
import com.remydevbio.runpath.R
import com.remydevbio.runpath.Sending
import com.remydevbio.runpath.Ui
import com.remydevbio.runpath.core.Saved
import com.remydevbio.runpath.core.km

private enum class Ask { Save, Send, Discard }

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
    BackHandler(ui.selected != null) { vm.select(null) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.any { ok -> ok }) locate++ }
    fun locateMe() {
        val need = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        if (need.any { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) locate++ else permission.launch(need)
    }

    Box(Modifier.fillMaxSize()) {
        MapPane(ui.plan, ui.selected, vm.focus, locate, with(density) { top.toDp() }, with(density) { bottom.toDp() },
            vm::tap, { vm.select(it) }, vm::mapOffline, Modifier.fillMaxSize())

        Column(Modifier.statusBarsPadding().padding(12.dp).align(Alignment.TopCenter).widthIn(max = 560.dp).onSizeChanged { top = it.height }) {
            Search(vm, ui)
        }
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 560.dp).onSizeChanged { bottom = it.height }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                Text("© OpenStreetMap contributors", Modifier.background(Color(0xCCFFFFFF), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
                    color = Color(0xFF333333), style = MaterialTheme.typography.labelSmall)
                RoundButton(R.drawable.ic_locate, "Show my location") { locateMe() }
            }
            SnackbarHost(snack)
            Surface(shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), shadowElevation = 8.dp) {
                Controls(vm, ui, onRoutes = { routes = true }, onAsk = { ask = it })
            }
        }
    }

    if (routes) RoutesSheet(vm, ui) { routes = false }
    when (val a = ask) {
        Ask.Save, Ask.Send -> NameDialog(ui.name, if (a == Ask.Send) "Send to watch" else "Save", { ask = null },
            extra = { if (a == Ask.Send) SimpleMap(ui.simpleMap, vm::simpleMap) }) {
            ask = null
            if (a == Ask.Send) vm.send(it) else vm.save(it)
        }
        Ask.Discard -> Confirm("Start a new route?", "The current drawing is not saved.", "Discard", { ask = null }) { ask = null; vm.new() }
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
private fun Controls(vm: MainViewModel, ui: Ui, onRoutes: () -> Unit, onAsk: (Ask) -> Unit) {
    val plan = ui.plan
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
                Text(if (plan.legs.isEmpty()) "New route" else km(plan.metres), style = MaterialTheme.typography.headlineSmall)
                Text(when {
                    plan.stops.isEmpty() -> "Tap the map where you want to start."
                    plan.legs.isEmpty() -> "Tap the next point of your route."
                    ui.name.isNotEmpty() -> ui.name
                    else -> "Tap to go on, or tap a point to change it."
                }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (ui.routing) CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 3.dp)
            IconButton(onRoutes) { Icon(painterResource(R.drawable.ic_list), "My routes") }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(ui.followPaths, { vm.followPaths(!ui.followPaths) }, { Text("Follow paths") })
            IconText(R.drawable.ic_undo, "Undo", ui.canUndo) { vm.undo() }
            IconText(R.drawable.ic_loop, "Close loop", plan.ready && !plan.closed) { vm.closeLoop() }
            IconText(R.drawable.ic_back, "There and back", plan.ready && !plan.closed) { vm.outAndBack() }
            IconText(R.drawable.ic_close, "New", plan.stops.isNotEmpty()) {
                if (ui.saved.any { it.id == ui.id && it.plan == plan }) vm.new() else onAsk(Ask.Discard)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton({ onAsk(Ask.Save) }, Modifier.weight(1f), enabled = plan.ready && !ui.routing) { Text("Save") }
            Button({ vm.connect(); onAsk(Ask.Send) }, Modifier.weight(1.4f), enabled = plan.ready && !ui.routing) { Text("Send to watch") }
        }
    }
}

@Composable
private fun IconText(@DrawableRes icon: Int, text: String, enabled: Boolean, onClick: () -> Unit) = TextButton(onClick, enabled = enabled) {
    Icon(painterResource(icon), null, Modifier.size(20.dp))
    Text(text, Modifier.padding(start = 6.dp))
}

@Composable
private fun RoundButton(@DrawableRes icon: Int, label: String, onClick: () -> Unit) =
    Surface(onClick, shape = RoundedCornerShape(50), shadowElevation = 4.dp) { Icon(painterResource(icon), label, Modifier.padding(14.dp)) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RoutesSheet(vm: MainViewModel, ui: Ui, close: () -> Unit) {
    var delete by remember { mutableStateOf<Saved?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) { vm.importGpx(it); close() } }
    ModalBottomSheet(close) {
        LazyColumn(Modifier.padding(horizontal = 20.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("My routes", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton({ pick.launch(arrayOf("*/*")) }) { Text("Import GPX") }
                }
                if (ui.saved.isEmpty()) Text("Saved routes appear here.", Modifier.padding(vertical = 12.dp))
            }
            items(ui.saved, key = { it.id }) { r ->
                RouteRow(r.name, km(r.plan.metres), "Delete ${r.name}", { vm.open(r); close() }) { delete = r }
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
private fun NameDialog(name: String, action: String, cancel: () -> Unit, extra: @Composable () -> Unit, ok: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(name) }
    AlertDialog(cancel, title = { Text("Name of the route") },
        text = {
            Column {
                OutlinedTextField(text, { text = it.take(24) }, singleLine = true, placeholder = { Text("Morning loop") })
                extra()
            }
        },
        confirmButton = { Button({ ok(text) }) { Text(action) } },
        dismissButton = { TextButton(cancel) { Text("Cancel") } })
}

@Composable
private fun Confirm(title: String, text: String, action: String, cancel: () -> Unit, ok: () -> Unit) =
    AlertDialog(cancel, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(ok) { Text(action) } }, dismissButton = { TextButton(cancel) { Text("Cancel") } })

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
