# Design brief: GPS Drive Sim (Android)

Design a polished, modern mobile UI for **GPS Drive Sim**, an Android developer tool that simulates
driving a route. It feeds a moving mock location to the whole phone through Android's official mock
location API, so developers and QA testers can test navigation, speed-camera and driver-assistance
apps at their desk instead of in a car.

## Who uses it and how

- Android developers and QA testers, technical, in short sessions: pick a route, start the drive,
  switch to the app under test, come back to change speed or trigger a test scenario.
- Most of the time the app is in the background; when it is open, the user wants to see at a glance
  where the car is, how fast it goes, and whether locations are actually being published.
- Used on a phone held in one hand, often next to a laptop. Portrait first.

## Feel

A precise, calm instrument: think a pro dashboard crossed with a navigation app. Map-first, dense
but readable, numbers large and tabular. Not playful, not gamified. Light and dark themes, both
first-class. English only, always left-to-right (the app runs on phones set to Hebrew, so nothing
should rely on mirroring).

## Everything the app does today (all of it must have a home)

**Map** (MapLibre, OpenStreetMap tiles; full-bleed is fine)
- Route line, start and destination markers, the car with its heading.
- Tap the map to set the start, then the destination (only while not driving).
- "Follow car" toggle; otherwise the camera fits the whole route.

**Route setup** (before driving)
- Start and destination: typed `lat, lon`, map tap, or place search (results list with
  "Set as start" / "Set as destination").
- Connect them: "Route by road" (OSRM server, URL editable in an advanced field) or
  "Straight line".
- Or import a GPX file instead.
- Selected route summary: name, length in km, source (along roads / straight line / GPX file),
  and "about N min at normal road speeds" when the routing server gives an estimate.
- Errors: routing server unreachable or no route found, with a one-tap "Use straight line"
  fallback; invalid coordinates; GPX that could not be read.
- Required attribution, must stay visible near the feature that uses it:
  "Route by OSRM · map data © OpenStreetMap contributors (ODbL)" and
  "Search by Nominatim · data © OpenStreetMap contributors (ODbL)", plus the map's own attribution.

**Playback**
- Start, Pause / Resume, Stop, Restart (drive again from the beginning).
- States: idle, running, paused, arrived (car stands at the destination and keeps reporting it until
  Stop), error.

**Drive controls** (live, while driving)
- Target speed in km/h: large readout, −5 / +5 buttons and a slider (0–250).
- "Slow down for bends" switch (keeps sideways acceleration under 2.5 m/s²); when it is limiting,
  show the curve speed limit ahead.
- Fast-forward (time multiplier) 1× / 2× / 5× / 10×: off (1×) by default. When above 1× it must be impossible to
  miss: the published speed and times are no longer real time.
- Location updates per second (1–5 Hz chips); reported accuracy in metres (slider).

**Test scenarios** (secondary, for advanced testing)
- GPS noise: everyday position jitter, 0–20 m (0 = off).
- One-shot scenarios, each with its own value and a Trigger button: Signal gap (N seconds without
  locations), Accuracy degradation (N seconds at M metres), Position jump (one location N metres off),
  Standstill (stop for N seconds, then drive on).
- Only one active at a time: show which one is active, a countdown, and "End it".

**Live status**
- Speed now, target speed, distance driven / left, driving time, time to destination, position,
  heading, accuracy,
  locations sent, whether the last location was held back (signal gap).
- Which providers are being fed: GPS + network test providers, Google fused provider (may be
  unavailable without Google Play services).
- "Check: what other apps see": the location the phone's GPS provider reports back, with
  "Marked as simulated: yes".
  This is an honest verification panel, not a hiding feature.

**Setup and blocking problems** (must be very clear, with a direct action)
- This app is not selected as the mock location app → explain, button "Open Developer options".
- Location permission missing → grant button.
- Notification permission (Android 13+) for the ongoing drive notification.
- Another app took over mock location mid-drive → drive stopped, explain why.

**Notification** (system notification while driving, design its content)
- Speed, distance left, active scenario, with Pause/Resume and Stop actions.

**Help**
- Most titles and settings have a small "i" button that opens a plain-words explanation inline
  (what it does, typical values, what it does not do). Keep a consistent, unobtrusive way to get
  more help on any control; the texts are written for people who do not know GPS or Android testing.

## What I want from you

1. An information architecture proposal: I suggest a full-screen map with a draggable bottom
   sheet (collapsed: speed + playback; half: drive controls; full: route setup, scenarios,
   status), but propose something better if you see it.
2. High-fidelity screens, light and dark, for: first launch with a setup problem, route setup
   (empty, search results, route selected, routing error), driving (normal, paused, 10× time,
   scenario active, arrived), and the drive notification.
3. A small design system that maps onto Material 3 for Jetpack Compose: color roles (including
   distinct colors for route, car, start, destination, warning, mock/test state), type scale with
   tabular numbers for readouts, spacing, corner radii, and the key components (speed readout,
   playback bar, value stepper, scenario row, status row, problem banner).
4. A short handoff I can implement from: the token values (hex colors for light and dark, type
   sizes, spacing, radii) and, per screen, which components it uses and how they are laid out.
5. Keep it buildable: standard Compose and Material 3 components where possible, a MapLibre map
   view, no custom fonts that need licensing, icons from Material Symbols.

## Hard rules

- Never design anything that hides or disguises that locations are mocked. This is a testing tool,
  and that fact should be visible and honest in the UI.
- The OSM/OSRM/Nominatim attributions stay visible.
- The time multiplier above 1× is always clearly labelled.
- Units: km/h, km, m, seconds; numbers in English formatting.
