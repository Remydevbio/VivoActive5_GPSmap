# RunPath for Android

Draw a running route on OpenStreetMap and send it, with its street map and turn
directions, to RunPath on a vívoactive 5. The phone is not needed during the run.

## Use

The [tutorial](../README.md#3-draw-a-route) shows these steps with pictures.

1. Find your area with the search field or the location button.
2. Tap the start, then the next points. The route follows real paths and streets;
   turn **Follow paths** off to draw straight lines.
3. **Close loop** leads back to the start; **There and back** returns the same way.
   Tap a point to move or remove it. **Undo** goes back one step, **Start over** clears
   the drawing.
4. **Send to watch**, give it a name, choose whether you want a **Simple map** (no
   buildings or parks, faster to send), and keep the watch close until it says "On the watch".

The list button opens saved routes, imports a GPX file, and shows or deletes the
routes on the watch.

A saved route is only shown: taps on the map do not change it. **Edit** unlocks it, and
**Save** then asks whether to save a new route or overwrite the old one. **New route**
starts with an empty map. **Export GPX** writes the saved route to a file you choose.

The layers button changes the map on the phone: Streets, Terrain, Cycling or Satellite.

Needs Android 8 or later and the Garmin Connect app, paired with a watch that has RunPath.

## Privacy

There is no account and no tracking. Routes stay on the phone. These free services
receive only what they need for their job:

| Service | Receives | When |
|---|---|---|
| tiles.openfreemap.org | the map area on screen | the map is shown |
| tile.opentopomap.org | the map area on screen | Terrain is chosen |
| tile-cyclosm.openstreetmap.fr | the map area on screen | Cycling is chosen |
| tiles.maps.eox.at, data.geopf.fr (IGN) | the map area on screen | Satellite is chosen |
| routing.openstreetmap.de | two neighbouring points | a point is added, with Follow paths on |
| nominatim.openstreetmap.org | the search text | you search |
| overpass-api.de, overpass.private.coffee | points along the route | first send of a route, or after changing Simple map |

Most are run by volunteers for light use. A public release with many users would
need its own servers. OpenStreetMap France and EOX allow only free, non-commercial apps.

## Build

Needs JDK 21 and the Android SDK (platform 37.2).

    ./gradlew assembleRelease                  # app/build/outputs/apk/release/app-release.apk
    ./gradlew testDebugUnitTest lintDebug

The release is signed when `../.private/android.jks` and `../.private/android.properties`
(`password=...`, key alias `runpath`) exist. Keep both: Android accepts an update only
with the same key.

Test against Garmin's simulator, which needs no real watch:

    ./gradlew assembleDebug -PgarminSimulator
    adb forward tcp:7381 tcp:7381

Open **Send to watch** in the app first, then choose adb Connection > Start in the
simulator. In this mode the app does not wait for replies, because the simulator of
SDK 9.1 and 9.2 for Linux crashes when a watch app sends one.

## Code

| Part | Job |
|---|---|
| `core/Plan.kt` | stops, legs, length and turns of the drawing |
| `core/WatchEncoder.kt` | the compact messages; same bytes as `tools/gpx2watch.py` |
| `core/Transfer.kt` | one message at a time, repeats lost ones |
| `net/Osm.kt` | routing, search and street data |
| `ui/MapLayers.kt` | the maps to choose from, with their credits |
| `watch/GarminLink.kt` | Garmin's Connect IQ Mobile SDK |

Map data © OpenStreetMap contributors (ODbL). Routing by FOSSGIS e.V. Tiles by OpenFreeMap.
