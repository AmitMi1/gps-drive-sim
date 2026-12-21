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
| 4 | Map UI and speed controls | not started |
| 5 | Test scenarios and average-speed zones | not started |

The current build drives the chosen route at a fixed 50 km/h. Speed controls and the map come in step 4.

## Choosing a route

- **Route by road:** type the start and destination as `latitude, longitude` (for example
  `32.0700, 34.7800`) and tap *Route by road*. The route comes from an OSRM server.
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
  `Route` (sample a polyline by distance), `SpeedProfile` (acceleration ~2 m/s², braking to stop at the
  destination), `Simulator` (time-based: a late tick never makes the car drift).
- `app/` – Android: `RoutePlanner` and `RouteStore` (build, select and save the route),
  `SimulationService` (foreground service, partial wake lock, 1 Hz loop),
  `MockLocationPublisher` (GPS + network test providers), `FusedMockPublisher` (Google fused provider
  mock mode), a Compose status screen, and the instrumented test.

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
- **Stopping:** when the drive reaches the end of the route the app keeps reporting the final position
  (standing still), like a real receiver, until you press Stop.
- **Wireless debugging** (adb over Wi-Fi) disconnects when the phone's screen turns off. The drive keeps
  running; reconnect after waking the phone. Use USB to watch a screen-off run live.
- **Doze:** the screen-off check so far lasted 4 minutes. Deep Doze only starts after a longer idle period,
  so long screen-off drives are not verified yet.
- **Process death:** if Android kills the app, the drive stops. Resume support comes in a later step.
- Library versions were picked in December 2026 without access to Google's Maven repository from the
  build machine; Android Studio may suggest newer AndroidX versions, which are safe to accept.
