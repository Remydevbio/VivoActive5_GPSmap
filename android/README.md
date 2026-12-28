# RunPath for Android

Draw a running route on OpenStreetMap and send it, with its street map and turn
directions, to RunPath on a vívoactive 5. The phone is not needed during the run.

## Use

1. Find your area with the search field or the location button.
2. Tap the start, then the next points. The route follows real paths and streets;
   turn **Follow paths** off to draw straight lines.
3. **Close loop** leads back to the start; **There and back** returns the same way.
   Tap a point to move or remove it. **Undo** goes back one step.
4. **Send to watch**, give it a name, choose whether you want a **Simple map** (no
   buildings or parks, faster to send), and keep the watch close until it says "On the watch".

The list button opens saved routes, imports a GPX file, and shows or deletes the
routes on the watch.

Needs Android 8 or later and the Garmin Connect app, paired with a watch that has RunPath.

## Privacy

There is no account and no tracking. Routes stay on the phone. These free services
receive only what they need for their job:

| Service | Receives | When |
|---|---|---|
| tiles.openfreemap.org | the map area on screen | the map is shown |
| routing.openstreetmap.de | two neighbouring points | a point is added, with Follow paths on |
| nominatim.openstreetmap.org | the search text | you search |
| overpass-api.de, overpass.private.coffee | points along the route | first send of a route, or after changing Simple map |

They are run by volunteers for light use. A public release with many users would
need its own servers.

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
| `watch/GarminLink.kt` | Garmin's Connect IQ Mobile SDK |

Map data © OpenStreetMap contributors (ODbL). Routing by FOSSGIS e.V. Tiles by OpenFreeMap.
