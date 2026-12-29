package com.remydevbio.runpath.ui

import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Layer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.textColor
import org.maplibre.android.style.layers.PropertyFactory.textFont
import org.maplibre.android.style.layers.PropertyFactory.textHaloBlur
import org.maplibre.android.style.layers.PropertyFactory.textHaloColor
import org.maplibre.android.style.layers.PropertyFactory.textHaloWidth
import org.maplibre.android.style.layers.PropertyFactory.textSize
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.PropertyValue
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet

private const val OSM = "© OpenStreetMap contributors"

/** The maps to choose from. All are free and need no account; [credit] must stay visible on the map. */
enum class MapLayer(val title: String, val note: String, val credit: String) {
    Streets("Streets", "Clear and fast", OSM),
    Terrain("Terrain", "Height lines and trails", "$OSM, SRTM | Map: © OpenTopoMap (CC-BY-SA)"),
    Cycling("Cycling", "Cycle ways and path surfaces", "$OSM | Map: CyclOSM, hosted by OpenStreetMap France"),
    Satellite("Satellite", "Sharp in France, blurred elsewhere",
        "© IGN | EOxCloudless https://cloudless.eox.at by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2025) | $OSM"),
}

private const val OSM_LINK = "<a href=\"https://www.openstreetmap.org/copyright\">© OpenStreetMap contributors</a>"

/** Where IGN has aerial photos: west, south, east, north. Elsewhere its server only answers "not found". */
private val FRANCE = listOf(
    floatArrayOf(-5.3f, 41.3f, 9.7f, 51.2f),
    floatArrayOf(-61.9f, 14.3f, -60.7f, 16.6f),   // Guadeloupe, Martinique
    floatArrayOf(-54.7f, 2.1f, -51.6f, 5.9f),     // French Guiana
    floatArrayOf(55.1f, -21.5f, 55.9f, -20.8f),   // Réunion
    floatArrayOf(44.9f, -13.1f, 45.4f, -12.6f),   // Mayotte
)

/**
 * Adds the other maps to the street style. Only what [show] makes visible is downloaded.
 * The style is never replaced, so the route and the location dot stay in place.
 */
class MapLayers(private val style: Style) {
    private val streets: List<Layer> = style.layers.filter { it.visibility.value != Property.NONE }
    private val own = HashMap<MapLayer, List<Layer>>()

    /** How each kind of name looks on the street map, to put it back after Satellite. Road numbers keep their own sign. */
    private val names: Map<SymbolLayer, Array<PropertyValue<*>>>

    init {
        // Satellite pictures go under the names, which stay readable on them.
        var below = style.layers.last { it !is SymbolLayer }.id
        val photos = arrayListOf(raster("eox", 0, 14, "<a href=\"https://cloudless.eox.at\">EOxCloudless by EOX IT Services GmbH (Contains modified Copernicus Sentinel data 2025)</a>, CC BY-NC-SA 4.0",
            "https://tiles.maps.eox.at/wmts/1.0.0/s2cloudless-2025_3857/default/g/{z}/{y}/{x}.jpg"))
        FRANCE.forEachIndexed { i, box ->
            photos += raster("ign$i", 13, 19, "<a href=\"https://cartes.gouv.fr\">© IGN</a>",
                "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal" +
                    "&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}&FORMAT=image/jpeg", box = box)
        }
        photos.forEach { style.addLayerAbove(it, below); below = it.id }
        val texts = streets.filterIsInstance<SymbolLayer>().filter { "shield" !in it.id && "arrow" !in it.id }
        // Street names are pale and have no outline in this style.
        texts.filter(::isStreet).forEach { it.setProperties(textColor("#444444"), textHaloColor("#FFFFFF"), textHaloWidth(1.5f)) }
        names = texts.associateWith { l ->
            val size = l.textSize
            arrayOf(
                textColor(l.textColor.value), textHaloColor(l.textHaloColor.value),
                textHaloWidth(l.textHaloWidth.value), textHaloBlur(l.textHaloBlur.value),
                textFont(l.textFont.value), if (size.isExpression) textSize(size.expression) else textSize(size.value),
            )
        }
        own[MapLayer.Satellite] = photos
        own[MapLayer.Terrain] = listOf(raster("topo", 0, 17, "$OSM_LINK, SRTM, <a href=\"https://opentopomap.org\">© OpenTopoMap</a> (CC-BY-SA)",
            *servers("https://%s.tile.opentopomap.org/{z}/{x}/{y}.png")))
        own[MapLayer.Cycling] = listOf(raster("cyclosm", 0, 19, "$OSM_LINK, <a href=\"https://www.cyclosm.org\">CyclOSM</a>, <a href=\"https://www.openstreetmap.fr\">OpenStreetMap France</a>",
            *servers("https://%s.tile-cyclosm.openstreetmap.fr/cyclosm/{z}/{x}/{y}.png")))
        (own.getValue(MapLayer.Terrain) + own.getValue(MapLayer.Cycling)).forEach(style::addLayer)
    }

    fun show(layer: MapLayer) {
        streets.forEach { visible(it, layer == MapLayer.Streets || layer == MapLayer.Satellite && it is SymbolLayer) }
        own.forEach { (kind, list) -> list.forEach { visible(it, kind == layer) } }
        names.forEach { (l, asOnStreets) ->
            l.setProperties(*asOnStreets)
            if (layer == MapLayer.Satellite) onPhoto(l)
        }
    }

    /** White with a black outline: the only pair that reads on dark trees, grey roofs and pale fields alike. */
    private fun onPhoto(l: SymbolLayer) {
        l.setProperties(textColor("#FFFFFF"), textHaloColor("#000000"), textHaloWidth(1.5f), textHaloBlur(0f))
        if (isStreet(l)) l.setProperties(textFont(arrayOf("Noto Sans Bold")), textSize(14f))
    }

    private fun isStreet(l: Layer) = l.id.startsWith("highway-name")

    private fun visible(l: Layer, on: Boolean) = l.setProperties(visibility(if (on) Property.VISIBLE else Property.NONE))

    private fun servers(url: String) = listOf("a", "b", "c").map { url.replace("%s", it) }.toTypedArray()

    private fun raster(id: String, minZoom: Int, maxZoom: Int, credit: String, vararg urls: String, box: FloatArray? = null): RasterLayer {
        val tiles = TileSet("2.2.0", *urls).apply {
            setMinZoom(minZoom.toFloat())
            setMaxZoom(maxZoom.toFloat())
            attribution = credit
            box?.let { setBounds(it[0], it[1], it[2], it[3]) }
        }
        style.addSource(RasterSource("runpath-$id", tiles, 256))
        return RasterLayer("runpath-$id", "runpath-$id").apply { visible(this, false) }
    }
}
