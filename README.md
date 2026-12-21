# GPS Drive Sim

An Android developer tool that simulates driving a route. It feeds a realistic moving location to the
whole device through Android's official mock location (test provider) API, for testing navigation and
driver-assistance apps without driving.

It is a testing tool. Every location it publishes is flagged as mock by the system, and the app does
nothing to hide that.

## Status

| Step | Scope | State |
|---|---|---|
| 1 | Plan and risks | done |
| 2 | Foreground service and mock provider, hard-coded straight route, location read-back test | done: tests pass on an Android 15 emulator (Google Play) and a Galaxy S24 Ultra (Android 16); a 4-minute drive with the screen off and the app in the background published every 1 Hz fix |
| 3 | OSRM routing, GPX import | done: tests pass on a Galaxy S24 Ultra (Android 16), including a real OSRM request; road route planned, saved across restart and driven from the app screen |
| 4 | Map UI, place search and speed controls | built: 12 device tests pass on a Galaxy S24 Ultra (Android 16), including live speed change, pause, restart, 5 Hz, and curve slowing at 10×; map, route and car-follow checked on screen, and another app (a speed-camera app) followed the drive. Place search, map taps and road routing from them checked by hand on the phone (Hebrew locale) |
| 5 | GPS noise, test scenarios and average-speed zones | built: 18 device tests pass on a Galaxy S24 Ultra (Android 16), including each scenario and a zone measured at 10×; zone card and map overlay not yet checked by hand |


## Choosing a route

Set the start and destination in any of three ways, then pick how to connect them:

- **Map tap:** choose *Map tap sets: Start* or *Destination* and tap the map. After the start is set, the
  next tap sets the destination. Map taps are ignored while driving.
- **Place search:** type a place and press *Search* (see the search policy below). Each result has
  *Set as start* and *Set as destination*.
- **Typed coordinates:** `latitude, longitude`, for example `32.0700, 34.7800`.

Then:

- **Route by road:** the route comes from an OSRM server.
- **Straight line:** same fields, *Straight line*. Useful when routing fails or for off-road tests.
- **Import GPX:** pick a `.gpx` file. Track points are used (all segments, in order), otherwise route
  points, otherwise waypoints. Elevations (`<ele>`) become the altitude of the fixes. Timestamps in the
  file are ignored: the drive is re-timed by the speed profile.

The selected route is saved and survives app restarts.

### Routing server

The default is the public OSRM demo server, `https://router.project-osrm.org`. Its
[usage policy](https://github.com/Project-OSRM/osrm-backend/wiki/Api-usage-policy) forbids excessive use, asks for
an identifying User-Agent, and asks apps to show attribution for OSRM and OpenStreetMap data (ODbL); it gives no
uptime guarantee. The app spaces requests at least 1.1 s apart (a conservative choice; the policy names no fixed
rate), sends its own User-Agent, shows the attribution under road routes, and after an HTTP 429 waits for the
server's Retry-After before trying again.

To self-host, run OSRM (for example the `osrm/osrm-backend` Docker image with an extract from
[Geofabrik](https://download.geofabrik.de/)) and enter its URL, such as `http://192.168.0.10:5000`, in the
*OSRM server URL* field. Errors are shown in plain words with buttons to fall back to a straight line or a
GPX file.

### Map

The map is MapLibre with the free [OpenFreeMap](https://openfreemap.org) "liberty" style (OpenStreetMap
data, no API key). The attribution button in the map corner credits OpenFreeMap, OpenMapTiles and
OpenStreetMap. It shows the route, the start (green), the destination (red) and the car (blue).
*Follow car* keeps the camera on the car while driving.

### Place search and the Nominatim usage policy

Place search uses the public [Nominatim](https://nominatim.openstreetmap.org) server of the OpenStreetMap
Foundation. Read its [usage policy](https://operations.osmfoundation.org/policies/nominatim/) before
relying on it. In short: at most 1 request per second for the whole app, an identifying User-Agent,
visible attribution, no heavy or bulk use, and **no search-as-you-type**. The app sends a request only
when you press *Search*, keeps requests at least 1.1 s apart, sends its own User-Agent and shows
"© OpenStreetMap contributors" under the results. For more searches, run your own Nominatim server;
the search URL is stored in the app settings (`search_base_url`) but there is no field for it yet.

## Driving controls

All of these apply while driving; the service picks them up on its next update.

- **Start, Pause/Resume, Stop, Restart.** Paused, the car stands still at its position and fixes keep
  coming (speed 0), like a real receiver. Restart drives the route again from the start. The
  notification has Pause/Resume and Stop buttons.
- **Target speed:** −5 / +5 buttons and a slider, 0–250 km/h. The car accelerates and brakes at about
  2 m/s² toward it and stops smoothly at the destination.
- **Slow down in curves** (on by default): the speed is capped where the route bends, so the sideways
  acceleration stays under 2.5 m/s²; the car brakes before the bend.
- **Time multiplier** 1×, 2×, 5×, 10× (default 1×, never saved). Above 1× a red warning is shown: the car
  covers ground faster than the speed it reports, so positions and speeds no longer match.
- **Update rate** 1–5 Hz, **reported accuracy** 1–50 m (default 1 Hz, 5 m).

The status card shows position, speed, distance done and left, driving time, ETA (at the current
settings, in real time), and the speed limit of a bend ahead.

## GPS noise and test scenarios

- **GPS noise** (off by default): a slider from 0 to 20 m. The error drifts slowly (correlated over
  about 10 s), like a real receiver's, instead of jumping at every fix. Speed and bearing stay exact.
- **Scenarios**, triggered while driving, one at a time (a new one replaces the active one; *Cancel*
  ends it):
  - **Signal gap:** no fixes for N seconds; the car keeps driving, so the next fix is further on.
  - **Accuracy degradation:** for N seconds the reported accuracy is M metres and the position error
    grows to match.
  - **Position jump:** a single fix M metres to the right of the road, with normal accuracy (an
    outlier), then back on the road.
  - **Standstill:** the car brakes normally (2 m/s²), stands still for N seconds, then drives on.

Scenario times are drive time, so the time multiplier speeds them up too. Every fix is still
flagged as mock: noise and scenarios change positions and accuracy, never the mock flag.

## Average-speed zone

A stretch of the route with an average speed limit, like a pair of section-control cameras. Set its
start and end in km along the route (or choose *Map tap sets: Zone start / Zone end* and tap near the
route; taps snap to it) and the limit in km/h. The zone is drawn in orange on the map and saved; it
is cleared when another route is chosen.

While driving, the zone card shows the distance to the zone, then inside it the distance and time so
far, the average speed, and the highest speed you can drive for the rest of the zone and still finish
at the limit. At the end it shows the final average and whether it was over the limit. Entry and exit
times are interpolated between fixes, so the result does not depend on the update rate. A zone set
after the car has passed its start is not measured on that drive.

## Setup on the phone or emulator

1. **Enable Developer options:** Settings > About phone > tap *Build number* seven times.
2. **Select the mock location app:** Settings > System > Developer options > *Select mock location app* >
   **GPS Drive Sim**. The app shows a red card with a button to that screen when it is not selected.
3. **Turn location on** (quick settings). Test providers deliver nothing while device location is off.
4. **Grant permissions** when the app asks: location (needed for the location foreground service on
   Android 14+) and notifications (for the Stop button in the notification).
5. **Battery optimisation:** Settings > Apps > GPS Drive Sim > Battery > *Unrestricted*. Some phone makers
   (Xiaomi, Samsung, Huawei, OnePlus) also need the app allowed in their own battery or "auto-start"
   settings, or they stop background services regardless. See <https://dontkillmyapp.com>.

## Build and test

Requirements: Android Studio (recent), JDK 17 or newer, Android SDK platform 37 (compile) – the app targets API 36.

```bash
./gradlew :core:test                  # pure-Kotlin unit tests: geodesy, routes, speed profile, OSRM client, GPX
./gradlew :app:connectedDebugAndroidTest   # on a connected device or running emulator
./gradlew :app:installDebug
```

The instrumented test selects GPS Drive Sim as the mock location app by itself (`appops`), starts the
service and reads the fixes back through `LocationManager` (GPS and network) and Google's fused
location provider (skipped when Google Play services is missing). It leaves GPS Drive Sim selected
as the mock location app.

For the emulator, use a system image *with Google APIs* or *Google Play* to also cover the fused
provider test.

## Project layout

- `core/` – plain Kotlin, no Android imports: `OsrmRouter` (rate-limited OSRM client with error mapping),
  `GpxParser` (GPX 1.0/1.1; DTDs and external entities refused), `Polyline`, `Coordinates`,
  `Geo` (distance, bearing, great-circle interpolation),
  `NominatimGeocoder` (rate-limited place search), `CurveSpeedLimits` (speed cap from route bends),
  `GpsJitter` and `ScenarioEngine` (noise and test scenarios), `ZoneTracker` (average-speed zones),
  `Route` (sample a polyline by distance), `SpeedProfile` (acceleration ~2 m/s², braking to stop at the
  destination), `Simulator` (time-based: a late tick never makes the car drift).
- `app/` – Android: `RoutePlanner` and `RouteStore` (build, select and save the route),
  `SimulationService` (foreground service, partial wake lock, 1 Hz loop),
  `MockLocationPublisher` (GPS + network test providers), `FusedMockPublisher` (Google fused provider
  mock mode), `SimControls` (live speed, pause, restart and output settings), a Compose screen with a
  MapLibre map (`RouteMap`), route input with place search, drive controls, scenario and zone cards,
  and the instrumented test.

## Known limits

- **Apps can detect mock locations and some reject them**, by design (banking, some games, some fleet
  apps). This tool does not try to get around that.
- **Fused location:** many apps read Google Play's fused provider. The app also feeds it through
  `FusedLocationProviderClient.setMockMode`, which needs Google Play services. Without it, apps reading
  fused location may not see the drive.
- **Only one mock location app** can be active on a device at a time. Choosing another app stops the
  drive with an error.
- **Altitude:** OSRM routes carry no elevation, so road and straight-line drives use a fixed 30 m. GPX
  elevations are used when the file has them.
- **The device test `routesByRoadThroughTheOsrmServer`** sends one real request to the public demo server.
- **The device tests reset the drive settings** to their defaults (50 km/h, 1 Hz, 5 m, curves on,
  no noise) and clear the saved average-speed zone.
- **A zone is measured along the route**, not by GPS position: noise and position jumps do not change
  its result, as a real section-control system with exact camera times would not either.
- **The map needs a network connection** for its tiles; the drive itself does not.
- **Endpoint markers** show the typed start and destination, not the ends of an imported GPX track.
- **Stopping:** when the drive reaches the end of the route the app keeps reporting the final position
  (standing still), like a real receiver, until you press Stop.
- **Wireless debugging** (adb over Wi-Fi) disconnects when the phone's screen turns off. The drive keeps
  running; reconnect after waking the phone. Use USB to watch a screen-off run live.
- **Doze:** the screen-off check so far lasted 4 minutes. Deep Doze only starts after a longer idle period,
  so long screen-off drives are not verified yet.
- **Process death:** if Android kills the app, the drive stops. Resume support comes in a later step.
- Library versions were picked in December 2026 without access to Google's Maven repository from the
  build machine; Android Studio may suggest newer AndroidX versions, which are safe to accept.
