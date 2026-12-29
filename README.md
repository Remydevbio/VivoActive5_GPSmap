# RunPath: map and directions for the vívoactive 5

Draw a running route on your Android phone, send it to your Garmin vívoactive 5, and
follow it on a map **inside Garmin's own Run activity**. The phone can stay at home.

<table>
  <tr>
    <td align="center"><img src="docs/images/phone-route.png" width="230" alt="Android app with a route drawn on OpenStreetMap"></td>
    <td align="center"><img src="docs/images/watch-map.png" width="300" alt="Watch showing the route, a park, a lake and buildings"></td>
  </tr>
  <tr>
    <td align="center"><b>1. Draw it on the phone</b></td>
    <td align="center"><b>2. Follow it on the watch</b></td>
  </tr>
</table>

> **Status: early version.** Used on a real watch for the first time with 0.2.0; what that run
> showed is fixed in 0.4.0, which is tested with Garmin's simulator and an Android emulator so far.
> Try it on a short, familiar route first.

## What it does

- **Map on the watch** with streets, paths, water, buildings and parks, and five zoom levels.
- **The map points where you run.** It follows your movement, not the watch's compass, so
  swinging your arms does not turn it.
- **Next turn** with its distance, your **current pace**, and the distance left.
- **Off-route warning** with the way back.
- **Vibration:** left = one long, right = two short, off route = three.
- **Change route while running:** go your own way without warnings, and the changed route is
  saved.
- **New path:** run freely, and the run is saved as a route to follow later.
- **GPX import and export** on the phone.
- **Up to 12 routes** on the watch, 5 of them recorded on the watch itself.
- **Garmin records your run as usual.** RunPath is one more data screen.

## Tutorial

**Download:**
[RunPath.prg](https://github.com/Remydevbio/VivoActive5_GPSmap/raw/main/downloads/RunPath.prg) 0.4.0 for the watch and
[RunPath.apk](https://github.com/Remydevbio/VivoActive5_GPSmap/raw/main/downloads/RunPath.apk) 0.4.0 for the phone (21 MB).

[1. Watch app](#1-install-the-watch-app) ·
[2. Android app](#2-install-the-android-app) ·
[3. Draw a route](#3-draw-a-route) ·
[4. Send it](#4-send-it-to-the-watch) ·
[5. Run](#5-run)

### 1. Install the watch app

1. Connect the watch to your computer by USB and copy `RunPath.prg` to its `GARMIN/APPS`
   folder. Then disconnect the watch.
2. On the watch, open **Run**, then its settings > **Data Screens**. Add a screen with
   **one field** and choose **Connect IQ > RunPath**.
3. Optional: allow RunPath under Run settings > **Alerts > Connect IQ**. You then see
   turns while another data screen is in front.

### 2. Install the Android app

You need Android 8 or later, and the **Garmin Connect** app paired to your watch.

1. Open `RunPath.apk` on the phone.
2. Android asks you to allow installing from that source. Allow it, then tap **Install**.

### 3. Draw a route

<table>
  <tr>
    <td align="center"><img src="docs/images/phone-start.png" width="230" alt="Unfinished route with a green start point"></td>
    <td align="center"><img src="docs/images/phone-route.png" width="230" alt="Finished loop"></td>
    <td align="center"><img src="docs/images/phone-send.png" width="230" alt="Send window with a name and the Simple map switch"></td>
  </tr>
  <tr>
    <td align="center">Tap your points</td>
    <td align="center">Close the loop</td>
    <td align="center">Name it and send it</td>
  </tr>
</table>

1. Find your area with the search field or the location button.
2. Tap the map where you want to start, then tap the next points. With **Follow paths**
   on, the route follows real paths and streets. Turn it off for straight lines.
3. Finish with **Close loop**, or with **There and back** to return the same way.

Tap a point to move or remove it. **Undo** goes back one step, **Start over** clears the
drawing. **Save** keeps the route on the phone.

#### Open, edit or make another route

<table>
  <tr>
    <td align="center"><img src="docs/images/phone-saved.png" width="230" alt="Saved route with the buttons New route, Edit and Send to watch"></td>
    <td align="center"><img src="docs/images/phone-edit.png" width="230" alt="The same route in edit mode with all its points"></td>
    <td align="center"><img src="docs/images/phone-save.png" width="230" alt="Save window with Save as new route and Overwrite saved route"></td>
  </tr>
  <tr>
    <td align="center">A saved route is only shown</td>
    <td align="center">Tap <b>Edit</b> to change it</td>
    <td align="center">Save as new, or overwrite</td>
  </tr>
</table>

- **New route** starts with an empty map. Your saved routes stay in the list.
- A saved or imported route does not change when you tap the map. Tap **Edit** first.
  **Cancel** brings the saved route back.

#### Your routes and GPX files

<table>
  <tr>
    <td align="center"><img src="docs/images/phone-list.png" width="230" alt="List of saved routes with Import GPX and New route"></td>
    <td align="center"><img src="docs/images/phone-export.png" width="230" alt="Android's save screen with the file name Park loop.gpx"></td>
  </tr>
  <tr>
    <td align="center">The list button</td>
    <td align="center">Choose where to save the GPX file</td>
  </tr>
</table>

- **Open:** tap the list button, then a route. The bin deletes it from the phone only.
- **Import GPX:** tap the list button, then **Import GPX**.
- **Export GPX:** open a saved route, tap **Export GPX** and choose a folder. GPX is the usual
  format for sharing routes between running apps.
- **On the watch:** at the bottom of the list, **Show** lists the routes on your watch, and you
  can delete them there. Routes recorded on the watch cannot be copied to the phone yet.

#### Choose the map

<table>
  <tr>
    <td align="center"><img src="docs/images/phone-layers.png" width="190" alt="Menu with Streets, Terrain, Cycling and Satellite"></td>
    <td align="center"><img src="docs/images/phone-terrain.png" width="190" alt="Terrain map"></td>
    <td align="center"><img src="docs/images/phone-cycling.png" width="190" alt="Cycling map"></td>
    <td align="center"><img src="docs/images/phone-satellite.png" width="190" alt="Aerial photo of the Tuileries in Paris with street names and a route"></td>
  </tr>
  <tr>
    <td align="center">The layers button</td>
    <td align="center">Terrain</td>
    <td align="center">Cycling</td>
    <td align="center">Satellite (Paris)</td>
  </tr>
</table>

| Map | Good for |
|---|---|
| Streets | everyday use, the fastest |
| Terrain | height lines and trails |
| Cycling | cycle ways and path surfaces |
| Satellite | aerial photos with street names: sharp in France, blurred in other countries |

This choice is only for the phone. The watch always gets its own light street map.

### 4. Send it to the watch

1. Tap **Send to watch** and give the route a name.
2. Turn on **Simple map** if you want a faster transfer. It leaves out buildings and parks.
3. Keep the watch close until the phone says **On the watch**.

This step needs internet on the phone, to download the map around your route. The run
itself needs neither the phone nor internet.

### 5. Run

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-chooser.png" width="220" alt="Route chooser"></td>
    <td align="center"><img src="docs/images/watch-map.png" width="220" alt="Map with the next turn"></td>
    <td align="center"><img src="docs/images/watch-off-route.png" width="220" alt="Red off-route warning"></td>
  </tr>
  <tr>
    <td align="center">Choose the route</td>
    <td align="center">Follow the orange line</td>
    <td align="center">Off route: the red line leads back</td>
  </tr>
</table>

1. Open **Run** and go to the RunPath screen. The route chooser is open.
2. Pick a route with the arrows, then tap **Tap here to go**.
3. Start the run as always. The top shows the next turn, the bottom your current pace and
   the distance left.

| Where | Tap | Result |
|---|---|---|
| Route chooser | left / right arrow | previous / next route, or **New path** |
| Route chooser | the map | reverse the route |
| Route chooser | bottom text | go (it also closes 20 seconds after the start) |
| Map | top (**•••**) | menu: change route, other route |
| Map | right half (**+**) | zoom in |
| Map | left half (**−**) | zoom out |

Distance and pace are in kilometres or miles, as set on the watch.

#### Run a route the other way round

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-chooser.png" width="220" alt="Park loop with arrows in the drawn direction"></td>
    <td align="center"><img src="docs/images/watch-reversed.png" width="220" alt="Park loop reversed, with the arrows the other way"></td>
  </tr>
  <tr>
    <td align="center">As drawn</td>
    <td align="center">Reversed</td>
  </tr>
</table>

In the route chooser, tap the map. Tap it again to turn it back. The arrows show the direction.

#### Record a new path

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-new-path.png" width="220" alt="New path in the route chooser"></td>
    <td align="center"><img src="docs/images/watch-new-path-run.png" width="220" alt="Running a new path: the way behind the runner is orange"></td>
    <td align="center"><img src="docs/images/watch-recorded.png" width="220" alt="The recorded run in the route chooser, with its date and time"></td>
  </tr>
  <tr>
    <td align="center">Choose <b>New path</b></td>
    <td align="center">Run where you like</td>
    <td align="center">Follow it next time</td>
  </tr>
</table>

1. In the route chooser, tap an arrow until you see **New path**, then **Tap here to go**.
2. Run. The map shows your way behind you, your pace and the distance. There are no streets
   here, because the street map comes with a route from the phone.
3. When you stop the run, it is saved as a route with its date and time. It must be at least
   100 m long.

The watch keeps your last 5 recorded runs. A new one replaces the oldest.

#### Change your route on the way

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-menu.png" width="220" alt="Menu with Change route, Other route and Back to map"></td>
    <td align="center"><img src="docs/images/watch-my-way.png" width="220" alt="My way: the run in orange, the old route dimmed"></td>
    <td align="center"><img src="docs/images/watch-follow.png" width="220" alt="Menu with Follow route, Other route and Back to map"></td>
  </tr>
  <tr>
    <td align="center">Tap the top of the map</td>
    <td align="center">Your way in orange, the old route dimmed</td>
    <td align="center">Tap the top again to go back</td>
  </tr>
</table>

1. Tap the top of the map, then **Change route**. Turns and off-route warnings stop, and the
   map shows the way you take.
2. To go back to the planned route, tap the top again, then **Follow route**.
3. When you stop the run, the way you really ran is saved on the watch as a new route,
   from start to finish. The planned route stays as it was.

**Other route** opens the route chooser, also for a **New path**.

## Zoom

The map gets simpler as you zoom out, so it stays readable.

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-zoom-40.png" width="150" alt="Zoom 40 m"></td>
    <td align="center"><img src="docs/images/watch-zoom-80.png" width="150" alt="Zoom 80 m"></td>
    <td align="center"><img src="docs/images/watch-zoom-150.png" width="150" alt="Zoom 150 m"></td>
    <td align="center"><img src="docs/images/watch-zoom-300.png" width="150" alt="Zoom 300 m"></td>
    <td align="center"><img src="docs/images/watch-zoom-700.png" width="150" alt="Zoom 700 m"></td>
  </tr>
  <tr>
    <td align="center"><b>40 m</b></td>
    <td align="center"><b>80 m</b></td>
    <td align="center"><b>150 m</b> (start)</td>
    <td align="center"><b>300 m</b></td>
    <td align="center"><b>700 m</b></td>
  </tr>
  <tr>
    <td align="center" colspan="3">everything</td>
    <td align="center">no buildings or small paths</td>
    <td align="center">main roads, water, green areas</td>
  </tr>
</table>

In a dense city the watch draws streets first and may leave out some buildings.

## Simple map

<table>
  <tr>
    <td align="center"><img src="docs/images/watch-zoom-150.png" width="220" alt="Detailed map"></td>
    <td align="center"><img src="docs/images/watch-simple.png" width="220" alt="Simple map"></td>
  </tr>
  <tr>
    <td align="center">Detailed</td>
    <td align="center">Simple</td>
  </tr>
</table>

Choose it on the phone when you send a route, or on the watch in the Run settings, under
the RunPath field. The same menu has north up, vibration and deleting routes. Some
watches may not show this menu; then use the switch on the phone.

## If something does not work

| Problem | Try |
|---|---|
| "Install the Garmin Connect app…" | Install Garmin Connect and pair the watch there first. |
| The watch does not answer | Keep it close, check that Garmin Connect is connected, then **Try again**. |
| "Street map not available" | The free map servers are busy. Wait a minute and try again, or send without streets. |
| RunPath is not in the list on the watch | Check that the file is in `GARMIN/APPS`, then restart the watch. |
| The map does not turn at once | It needs a few metres of running to know your direction. Standing still, it does not turn. |
| "Cannot open this route" on the watch | The watch tries again every second. If it stays, choose another route, or send this one again from the phone. |
| No position on the map | Wait outdoors until Garmin shows a GPS signal. |

## Battery

RunPath is built to be light; its real battery use has not been measured yet.

- It uses the GPS position that the Run activity already has. It never turns on GPS, the
  backlight or Bluetooth itself.
- The map is redrawn only after you moved about 6 pixels or changed direction.
- Thin lines on black suit the AMOLED screen.

## Privacy

No account, no tracking, no server of our own. The phone app asks free public
services for maps, routes and search results; [this table](android/README.md#privacy)
shows what each one receives. The watch app sends nothing to the internet.

## Routes from a computer

Without the Android app, put GPX files in `routes/` and build them into the watch app.
Git ignores your routes, so they are not published by accident.

```bash
python3 tools/gpx2watch.py routes/loop.gpx --fetch-map --bundle mine
scripts/build.sh device
```

`--fetch-map` sends the area of your route to the public Overpass server. Leave it out
for a route without streets, or use `--osm file.json` with saved data. `--simple` makes
a simple map.

## Build it yourself

**Watch:** you need Linux, Java, OpenSSL and the
[Garmin Connect IQ SDK](https://developer.garmin.com/connect-iq/sdk/) with the
vívoactive 5 device files (choose them in Garmin's SDK Manager).

```bash
git clone https://github.com/Remydevbio/VivoActive5_GPSmap.git
cd VivoActive5_GPSmap
scripts/build.sh device    # creates bin/RunPath.prg
```

The first build creates your own signing key in `.private/`. If the SDK is not found,
set `CONNECTIQ_SDK` to its folder.

**Phone:** you need JDK 21 and the Android SDK (platform 37.2).

```bash
cd android
./gradlew assembleDebug    # creates app/build/outputs/apk/debug/app-debug.apk
```

Android does not install your own build over the downloaded app, because the signing keys
differ. Uninstall one first; this deletes the routes saved on the phone. For a signed
release, see [android/README.md](android/README.md#build).

## Development

```bash
scripts/simulator.sh       # Garmin simulator (--headless: no window)
scripts/test.sh            # watch unit tests, needs the simulator running
cd android && ./gradlew testDebugUnitTest lintDebug
```

| Folder | Content |
|---|---|
| `source/`, `resources/` | watch app (Monkey C) |
| `android/` | [Android app](android/README.md) (Kotlin, Jetpack Compose) |
| `downloads/` | the finished apps |
| `docs/PROTOCOL.md` | [messages between phone and watch](docs/PROTOCOL.md) |
| `tools/gpx2watch.py` | GPX to watch converter |
| `tests/`, `bundled/test/` | watch tests and their route in a public park |

Keep `.private/`: an update needs the same signing key. Never publish that folder.

## Licence and credits

RunPath is free to use, change and share under the [MIT licence](LICENSE). Libraries and
map data have [their own terms](THIRD_PARTY.md).

Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors, ODbL.
Tiles by OpenFreeMap, OpenTopoMap and CyclOSM, photos by IGN and EOX, routing by
FOSSGIS e.V.; [details](THIRD_PARTY.md). The pictures show routes in the Vondelpark,
Amsterdam, and the Tuileries, Paris. This project is not affiliated with Garmin.
