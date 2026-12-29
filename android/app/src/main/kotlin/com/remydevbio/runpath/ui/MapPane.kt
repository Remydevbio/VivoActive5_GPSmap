package com.remydevbio.runpath.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.view.Gravity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.remydevbio.runpath.core.P
import com.remydevbio.runpath.core.Plan
import com.remydevbio.runpath.net.Tiles
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.sources.GeoJsonSource

/** Free OpenStreetMap vector tiles, no account or key needed. */
private const val STYLE = "https://tiles.openfreemap.org/styles/liberty"
private const val ROUTE = "runpath-route"
private const val STOPS = "runpath-stops"

@Composable
fun MapPane(
    plan: Plan, editing: Boolean, selected: Int?, layer: MapLayer, focus: Flow<List<P>>, locate: Int, topPad: Dp, bottomPad: Dp,
    onTap: (P) -> Unit, onStop: (Int) -> Unit, onOffline: () -> Unit, modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val top = with(density) { topPad.roundToPx() }
    val bottom = with(density) { bottomPad.roundToPx() }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var layers by remember { mutableStateOf<MapLayers?>(null) }
    val nowPlan by rememberUpdatedState(plan)
    val tap by rememberUpdatedState(onTap)
    val stop by rememberUpdatedState(onStop)
    val offline by rememberUpdatedState(onOffline)

    val view = remember {
        MapLibre.getInstance(context)
        HttpRequestUtil.setOkHttpClient(Tiles.client)
        val start = CameraPosition.Builder().target(LatLng(46.6, 2.5)).zoom(4.5).build()
        MapView(context, MapLibreMapOptions.createFromAttributes(context).camera(start).logoEnabled(false)
            .attributionGravity(Gravity.BOTTOM or Gravity.START).compassFadesWhenFacingNorth(true)).apply {
            onCreate(null)
            // MapLibre tries again by itself when the connection is back.
            addOnDidFailLoadingMapListener { offline() }
            getMapAsync { m ->
                map = m
                m.addOnMapClickListener { at ->
                    val touch = m.projection.toScreenLocation(at)
                    val limit = 22 * resources.displayMetrics.density
                    // Later stops lie on top, so they are checked first.
                    val hit = nowPlan.stops.indices.reversed().firstOrNull { i ->
                        val s = m.projection.toScreenLocation(LatLng(nowPlan.stops[i].lat, nowPlan.stops[i].lon))
                        Math.hypot((s.x - touch.x).toDouble(), (s.y - touch.y).toDouble()) < limit
                    }
                    if (hit != null) stop(hit) else tap(P(at.latitude, at.longitude))
                    true
                }
                // Not the callback of setStyle: MapLibre forgets it when the first try is offline.
                addOnDidFinishLoadingStyleListener {
                    m.getStyle { s ->
                        if (s.getSource(ROUTE) == null) {
                            layers = MapLayers(s)
                            addLayers(s)
                        }
                        style = s
                    }
                }
                m.setStyle(Style.Builder().fromUri(STYLE))
            }
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val o = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(o)
        onDispose {
            lifecycle.removeObserver(o)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            view.onDestroy()
        }
    }
    AndroidView({ view }, modifier)

    LaunchedEffect(map, top, bottom) {
        map?.uiSettings?.apply {
            val side = (12 * view.resources.displayMetrics.density).toInt()
            setCompassMargins(0, top + side, side, 0)
            setAttributionMargins(side, 0, 0, bottom)
        }
    }
    LaunchedEffect(layers, layer) { layers?.show(layer) }
    LaunchedEffect(style, plan, editing, selected) {
        val s = style ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(ROUTE)?.setGeoJson(line(plan))
        s.getSourceAs<GeoJsonSource>(STOPS)?.setGeoJson(points(plan, editing, selected))
    }
    LaunchedEffect(map) {
        val m = map ?: return@LaunchedEffect
        focus.collect { pts ->
            if (pts.isEmpty()) return@collect
            val pad = (48 * view.resources.displayMetrics.density).toInt()
            val one = pts.all { it == pts[0] }
            m.easeCamera(
                if (one) CameraUpdateFactory.newLatLngZoom(LatLng(pts[0].lat, pts[0].lon), 15.0)
                else CameraUpdateFactory.newLatLngBounds(
                    LatLngBounds.Builder().includes(pts.map { LatLng(it.lat, it.lon) }).build(), pad, pad + top, pad, pad + bottom))
        }
    }
    LaunchedEffect(style, locate) {
        val s = style
        if (locate > 0 && s != null) showLocation(map!!, s, view)
    }
}

@SuppressLint("MissingPermission") // Only called after the permission was granted.
private fun showLocation(map: MapLibreMap, style: Style, view: MapView) = map.locationComponent.run {
    if (!isLocationComponentActivated) activateLocationComponent(LocationComponentActivationOptions.builder(view.context, style).build())
    isLocationComponentEnabled = true
    setCameraMode(CameraMode.TRACKING, 600L, 15.0, null, null, null)
}

private fun addLayers(s: Style) {
    s.addSource(GeoJsonSource(ROUTE))
    s.addSource(GeoJsonSource(STOPS))
    fun line(id: String, color: String, width: Float) = LineLayer(id, ROUTE).withProperties(
        lineColor(Color.parseColor(color)), lineWidth(width), lineCap(Property.LINE_CAP_ROUND), lineJoin(Property.LINE_JOIN_ROUND))
    s.addLayer(line("$ROUTE-edge", "#FFFFFF", 9f))
    s.addLayer(line(ROUTE, "#E8590C", 5.5f))
    fun stops(id: String, kind: String, color: String, radius: Float) = CircleLayer(id, STOPS).withProperties(
        circleColor(Color.parseColor(color)), circleRadius(radius), circleStrokeColor(Color.WHITE), circleStrokeWidth(2.5f))
        .withFilter(eq(get("kind"), literal(kind)))
    s.addLayer(stops("$STOPS-mid", "mid", "#E8590C", 5.5f))
    s.addLayer(stops("$STOPS-end", "end", "#C92A2A", 8f))
    s.addLayer(stops("$STOPS-start", "start", "#2B8A3E", 8f))
    s.addLayer(stops("$STOPS-selected", "selected", "#1971C2", 11f))
}

private fun coordinate(p: P) = JSONArray().put(p.lon).put(p.lat)

private fun line(plan: Plan): String = JSONObject().put("type", "FeatureCollection").put("features", JSONArray().apply {
    if (plan.legs.isNotEmpty()) put(JSONObject().put("type", "Feature").put("properties", JSONObject()).put("geometry",
        JSONObject().put("type", "LineString").put("coordinates", JSONArray().apply { plan.path().pts.forEach { put(coordinate(it)) } })))
}).toString()

/** While a route is only shown, just its start and end are marked. */
private fun points(plan: Plan, editing: Boolean, selected: Int?): String = JSONObject().put("type", "FeatureCollection").put("features", JSONArray().apply {
    plan.stops.forEachIndexed { i, p ->
        val kind = when (i) { selected -> "selected"; 0 -> "start"; plan.stops.lastIndex -> "end"; else -> "mid" }
        if (kind == "mid" && !editing) return@forEachIndexed
        put(JSONObject().put("type", "Feature").put("properties", JSONObject().put("kind", kind))
            .put("geometry", JSONObject().put("type", "Point").put("coordinates", coordinate(p))))
    }
}).toString()
