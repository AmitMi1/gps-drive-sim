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
| 5 | GPS noise and test scenarios | built: device tests pass on a Galaxy S24 Ultra (Android 16), including each scenario. An average-speed zone was built and then removed to keep the app simple: apps that warn about average-speed zones measure them themselves |
| 6 | Redesign (one map screen with a bottom sheet, from a Claude Design handoff) | built: all 18 device tests pass on a Galaxy S24 Ultra (Android 16), including teleport. On the phone: the plan, drive and teleport sheets open and close by dragging or flicking the handle or the content, the car arrow and the info panels checked by hand |

## The screen

One screen: a full-screen map with one bottom sheet that changes with the drive. The car is a purple navigation puck
whose arrow points where it drives. The sheet is a drawer:
it follows the finger, from the handle or from anywhere in its content (pull down at the top of the
content to close it, push up to open it), and snaps open or collapsed when you let go. Fully open it takes at most 70% of the screen, so part of the
map always stays in view; longer content scrolls inside it. The round button at the top right picks the look: system default,
light or dark (the map itself stays light). Tapping the
handle also toggles it.

- **Setup** (until the app is the mock location app and has location permission): a checklist with one
  button per missing step. *Start drive* stays disabled.
- **Plan:** search, start and destination, *Connect them* (*Route by road* or *Straight line*), or
  *Import a GPX file instead*. Once there is a route, *Route ready* shows its length and *Clear*.
- **Drive:** collapsed, it shows speed now, distance left, time to arrive and progress. Drag it up for
  three tabs: **Drive** (target speed, acceleration, bends, fast-forward, update rate, accuracy),
  **Test** (GPS noise and scenarios) and **Status** (everything published, where it goes, and what other
  apps see). Pause, Stop and Restart stay pinned at the bottom. Back collapses the sheet.
- **Arrived:** totals, *Drive again* and *Stop*. Stop goes back to Plan and keeps the route.
- **Teleported:** see below.

The **MOCK GPS** pill on the map always says what is happening (idle, publishing, paused, signal gap,
blocked). With fast-forward on, a full-width banner says that speed and times are not real time. The
app follows the phone's light or dark mode.


## Choosing a route

Set the start and destination in any of three ways, then pick how to connect them:

- **Map tap:** choose *Map tap sets: Start* or *Destination* and tap the map. After the start is set, the
  next tap sets the destination. Map taps are ignored while driving.
- **Place search:** type a place and press *Search* (see the search policy below). Each result has
  *Set as start* and *Set as destination*.
- **Typed coordinates:** `latitude, longitude`, for example `32.0700, 34.7800`.

Then:

- **Route by road:** the route comes from an OSRM server.
- **Straight line:** goes directly from start to destination. Useful when routing fails or for off-road tests.
  It follows the great circle, with a point every 50 m and at most 20,000 points, so even a line across
  an ocean stays light.
- **Import a GPX file instead:** pick a `.gpx` file. Track points are used (all segments, in order), otherwise route
  points, otherwise waypoints. Elevations (`<ele>`) become the altitude of the fixes. Timestamps in the
  file are ignored: the drive is re-timed by the speed profile. Files over 50 MB or with more than 200,000
  points are refused with a message (split long tracks).

The selected route is saved and survives app restarts. Changing the start or destination clears a
road or straight-line route, so the way to connect the new points is chosen again; a GPX route stays.

### Saved routes, recent drives, GPX export

- **Save** on the route card keeps the route in *Saved routes*; saving the same route twice does not
  make a second copy.
- **Recent drives** lists the last 10 routes driven, newest first; driving one again moves it to the top.
- *Saved routes · Recent drives* opens both lists: *Use* makes a route the selected one (a road or
  straight-line route also sets its ends as start and destination), *Rename* and *Delete* (with a
  confirmation) for saved routes, *Save* for recent ones.
- **Share as GPX** writes the route as a GPX 1.1 track (with elevation when it has one) and opens the
  Android share sheet. Only the exported file is shared, through a FileProvider.

Routes are stored as small text files in the app's own storage. The route already selected before this
version is kept as it was.

### Routing server

The default is the public OSRM demo server, `https://router.project-osrm.org`. Its
[usage policy](https://github.com/Project-OSRM/osrm-backend/wiki/Api-usage-policy) forbids excessive use, asks for
an identifying User-Agent, and asks apps to show attribution for OSRM and OpenStreetMap data (ODbL); it gives no
uptime guarantee. The app spaces requests at least 1.1 s apart (a conservative choice; the policy names no fixed
rate), sends its own User-Agent, shows the attribution under road routes, and after an HTTP 429 waits for the
server's Retry-After before trying again.

To self-host, run OSRM (for example the `osrm/osrm-backend` Docker image with an extract from
[Geofabrik](https://download.geofabrik.de/)) and enter its URL, such as `http://192.168.0.10:5000`, in the
*Routing server URL* field (under *Advanced: routing server* in the plan sheet). Plain `http://` is allowed, since a
server on your own network rarely has a certificate; such requests are not encrypted. Errors are shown in plain words with buttons to fall back to a straight line or a
GPX file.

### Map

The map is MapLibre with the free [OpenFreeMap](https://openfreemap.org) "liberty" style (OpenStreetMap
data, no API key). The attribution button in the map corner credits OpenFreeMap, OpenMapTiles and
OpenStreetMap. It shows the route, the start (green), the destination (red) and the car as an arrow pointing where it
drives. *Follow car* keeps the camera on the car while driving, in the part of the map the sheet does not
cover. The MapLibre logo and attribution sit at the top right, so the sheet never hides them.

### Place search and the Nominatim usage policy

Place search uses the public [Nominatim](https://nominatim.openstreetmap.org) server of the OpenStreetMap
Foundation. Read its [usage policy](https://operations.osmfoundation.org/policies/nominatim/) before
relying on it. In short: at most 1 request per second for the whole app, an identifying User-Agent,
visible attribution, no heavy or bulk use, and **no search-as-you-type**. The app sends a request only
when you press *Search*, keeps requests at least 1.1 s apart, sends its own User-Agent and shows
"© OpenStreetMap contributors" under the results. For more searches, run your own Nominatim server;
the search URL is stored in the app settings (`search_base_url`) but there is no field for it yet.

## Teleport (no drive)

The simplest use: put the phone at one spot and keep it there. Set a start point (map tap, search or
coordinates) and press *Teleport* under *Just teleport*; no route is needed. The phone then reports that
spot, standing still (speed 0, no bearing), at the update rate and accuracy you set, until you press
*Stop teleport*. Tap the map while teleported to jump to another spot at once. GPS noise and the
signal gap, accuracy drop and position jump scenarios work here too (standstill does not apply).
The notification shows the coordinates and has a Stop button.

## Driving controls

All of these apply while driving; the service picks them up on its next update. Before a drive, the
line above *Start drive* shows what it will start with (for example `50 km/h · Normal · 1 Hz · 5 m`);
*Change* opens the same speed, acceleration, bend, rate and accuracy settings. After a place is chosen
from the search results, the search box is cleared.

- **Start drive, Pause/Resume, Stop, Restart.** Paused, the car stands still at its position and fixes
  keep coming (speed 0), like a real receiver; a signal gap or accuracy drop started before or during
  the pause runs its course in real time. Restart drives the route again from the start. The
  notification shows speed and distance left (title), what is happening (text), and Pause/Resume and Stop
  buttons.
- **Target speed:** −5 / +5 buttons and a slider, 0–250 km/h. The car speeds up or brakes toward it and
  stops smoothly at the destination.
- **Acceleration:** *Normal* (default; 2 m/s², 0–100 km/h in about 15 s), *Quick* (4 m/s², about 8 s,
  firmer braking) or *Instant* (the speed jumps to the target, and drops at once for bends and at the
  destination; for testing, not realistic). Normal and Quick ease off over the last ~10 km/h below the
  target; braking never eases off, so the car still stops before bends and at the destination.
- **Slow down for bends** (on by default): the speed is capped where the route bends, so the sideways
  acceleration stays under 2.5 m/s²; the car brakes before the bend.
- **Fast-forward** (time multiplier) 1×, 2×, 5×, 10× (default 1×, never saved). Above 1× a banner is shown: the car
  covers ground faster than the speed it reports, so positions and speeds no longer match.
- **Update rate** 1–5 Hz, **reported accuracy** 1–50 m (default 1 Hz, 5 m).

The *Status* tab shows position, speed, heading, distance driven and left, driving time, time to
destination (at the current settings, in real time), and the speed of a bend ahead.

## Help in the app

Section titles and settings that need more than a label have a small **i** button that opens a short
explanation in plain words (what it does, typical values, what it does not do). The setup step for the
mock location app explains how to turn on Developer options, and *Map tap sets* explains coordinates.

## GPS noise and test scenarios

- **GPS noise** (off by default): a slider from 0 to 20 m. The error drifts slowly (correlated over
  about 10 s), like a real receiver's, instead of jumping at every fix. Speed and bearing stay exact.
- **Scenarios**, triggered while driving, one at a time (*End it* stops the active one; the others can
  be triggered again once it is over):
  - **Signal gap:** no fixes for N seconds; the car keeps driving, so the next fix is further on.
  - **Accuracy drop:** for N seconds the reported accuracy is M metres and the position error
    grows to match.
  - **Position jump:** a single fix M metres to the right of the road, with normal accuracy (an
    outlier), then back on the road.
  - **Standstill:** the car brakes normally (2 m/s²), stands still for N seconds, then drives on.

Scenario times are drive time, so the time multiplier speeds them up too. Every fix is still
flagged as mock: noise and scenarios change positions and accuracy, never the mock flag.

## Setup on the phone or emulator

1. **Enable Developer options:** Settings > About phone > tap *Build number* seven times.
2. **Select the mock location app:** Settings > System > Developer options > *Select mock location app* >
   **GPS Drive Sim**. The app's setup checklist has a button to that screen when it is not selected.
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
  `GpsJitter` and `ScenarioEngine` (noise and test scenarios),
  `Route` (sample a polyline by distance), `SpeedProfile` (acceleration ~2 m/s², braking to stop at the
  destination), `Simulator` (time-based: a late tick never makes the car drift).
- `app/` – Android: `RoutePlanner` and `RouteStore` (build, select and save the route),
  `SimulationService` (foreground service, partial wake lock, 1 Hz loop),
  `MockLocationPublisher` (GPS + network test providers), `FusedMockPublisher` (Google fused provider
  mock mode), `SimControls` (live speed, pause, restart and output settings), and the instrumented test.
  The UI: `ui/theme` (colours and type from the design), `ui/components` (pill, banners, playback bar,
  metrics), `PlanSheet`, `DriveSheet`, `SetupSheet` and `MainLayout` (pure Compose, state in and callbacks
  out), `MainScreen` (Android wiring: permissions, routing, the service) and `RouteMap` (MapLibre).

## Known limits

- **If the app is killed** (force stop, crash, or the system ends it) while driving, Android keeps
  reporting the last simulated location, since the app had no chance to remove its test providers.
  Opening the app again removes them; restarting the phone does too. If the app is uninstalled
  after such a kill, nothing is left to remove them: restart the phone.
- **Location off:** with the phone's Location switch off, no app receives any location, mock ones
  included. The drive still runs; the app shows a warning with a button to the Location settings.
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
  no noise).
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
