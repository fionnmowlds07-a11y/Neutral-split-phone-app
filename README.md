# Neutral split phone app (RowCoach)

A rowing speed coach for Android, built for a Pixel 8 Pro and for training on the River Shannon between **Castleconnell Boat Club and O'Briensbridge**. It shows **speed through the water**, the "neutral split": GPS speed with the river's current removed, so splits going up- and downstream can be compared fairly.

> **Status:** the features below are implemented and covered by unit tests, screenshot tests and replays of real watch sessions. They have **not yet been tested on the phone or on the water**; that's tracked in [#18](../../issues/18).

<p>
<img src="app/src/test/snapshots/images/dev.rowcoach.ui_ScreenshotTest_waterRowing.png" width="200" alt="Water screen: water split, rate, time, distance">
<img src="app/src/test/snapshots/images/dev.rowcoach.ui_ScreenshotTest_workoutPiece.png" width="200" alt="Piece 3 of 6 with metres to go">
<img src="app/src/test/snapshots/images/dev.rowcoach.ui_ScreenshotTest_workoutRest.png" width="200" alt="Rest countdown with last piece result">
<img src="app/src/test/snapshots/images/dev.rowcoach.ui_ScreenshotTest_courseSettingsCastleconnell.png" width="200" alt="The Castleconnell course">
</p>

## What it does

### On the water
- **Big, high-contrast display**, portrait or landscape. There are four tiles; tap one to change what it shows: water split, GPS split, stroke rate, speed, time, distance, metres per stroke or current.
- **Stroke rate** from the phone's accelerometer, however the phone is mounted.
- **Recording** that keeps going with the screen off. Hold to stop, so a bump can't end a session.

### Removing the current
- **Drift calibration:** stop and sit still for about 30 s, and the app measures how the river carries the boat.
- **On the Castleconnell course**, the current follows the river:
  - Its **direction** comes from the course at every point, so the correction turns with each bend.
  - Its **speed** combines three sources:
    - drifts (only the along-river part counts; the sideways part is shown as wind push);
    - matched **up/down passes** at the same stroke rate, so no stopping is needed;
    - the **river gauge**.
  - The app learns where along the course the current runs faster or slower.
  - The status bar shows `River ↓ U ± σ` and its source, or **"No measurable current"** when it's within the noise. Outside ESB spills that's the usual state on this reach.
- **Off the course**, or on other water, the app uses the single drift-measured current as before.

### Workouts for the cox (SpeedCoach-style)
- Distance or time pieces, and intervals with timed or open rest. Use the presets or build your own (e.g. 6 × 500 m / 2:00 r).
- A **counted start** with 3-2-1 beeps, rests that start the next piece automatically, and a double beep at the end of each piece. Beeps play at alarm volume.
- **Just Row** pieces: tap PIECE to start and STOP PIECE to end.
- Distance pieces finish at the exact moment the distance is crossed, worked out between GPS fixes. Results come as a per-piece table with water and GPS splits.

### Course mode: Castleconnell – O'Briensbridge
- **The course ships with the app.** It was built from 15 up and 15 down passes in the crew's watch history: the median line of every pass in each lane, 3,130 m from the boathouse to the spin.
- **Following the boat:** the app knows where the boat is along the river, its speed along the river, its direction, its lane, the laps it has rowed, and when it's off the course (e.g. at the pontoon).
- **Distance along the river:** pieces measure distance along the river, so steering wobbles and GPS zig-zag don't add metres.
- **Recording or editing the course:** record it by rowing it (boathouse → up lane → spin → down lane), import a GPX or course file, re-record either lane, rename landmarks, and export as GPX.

### River gauge
- Reads the OPW gauge at **Castleconnell (station 25343)**: level and water temperature, every 30 min while on the water, with an offline cache.
- Each session is logged with the river level. Once 5 or more sessions are logged, the app predicts the current from the level, **but only for levels it has already seen**, because it won't guess at flood levels. Above any logged level, the gauge line turns coral.
- River data: Office of Public Works, [waterlevel.ie](https://waterlevel.ie) (CC BY 4.0).

### After the session
- History with per-session stats: water and GPS distance and splits, river current, gauge level and temperature, and a piece table.
- Charts of water vs GPS split and stroke rate.
- **Export** to `Downloads/RowCoach`:
  - **CSV:** samples, including course position, plus pieces;
  - **GPX:** the track;
  - **TCX:** with stroke rate and water speed; imports into Strava and Garmin.

### Privacy
All sessions stay on the phone. The only network use is anonymous downloads of public gauge data from waterlevel.ie; nothing about you, your sessions or your location is sent.

## Build and test

You need JDK 17+ and the Android SDK (platform 35, build-tools 35.0.0). Create `local.properties` with `sdk.dir=/path/to/Android/Sdk`. Gradle is pointed at JDK 21 in `gradle.properties`; change `org.gradle.java.home` for your machine.

```
./gradlew testDebugUnitTest        # unit tests + screenshot rendering
./gradlew recordPaparazziDebug     # re-record UI screenshots (app/src/test/snapshots/images)
./gradlew installDebug             # install on a USB-connected phone
./gradlew connectedAndroidTest     # database migration tests (needs a device)
```

### Tools that use personal training data (local only)
These run as unit tests but are **skipped** unless you point them at a private folder. `private/` is git-ignored and nothing from it is committed.

1. Extract tracks from a Strava bulk export: `python -I private/tools/extract.py <export_dir> private/tracks` (needs `fitparse`).
2. Run the tools:
   ```
   ./gradlew testDebugUnitTest -ProwcoachPrivate=$PWD/private --tests '*BuildCourseFromHistory*'  # course from history
   ./gradlew testDebugUnitTest -ProwcoachPrivate=$PWD/private --tests '*ReplayHistoryOnCourse*'   # tracker accuracy
   ./gradlew testDebugUnitTest -ProwcoachPrivate=$PWD/private --tests '*CurrentFromHistory*'      # current per session
   ```

## Code layout (`app/src/main/java/dev/rowcoach/`)

| Package | What's in it |
|---|---|
| `physics/` | Geometry, drift calibration, speed estimation |
| `sensors/` | Stroke-rate detection |
| `workout/` | Pieces and intervals engine |
| `course/` | Course model, recorder, GPX, building from history, live tracker |
| `current/` | River-aligned current: drift → U, pass pairs, fusion, shape learning, level → current |
| `gauge/` | OPW gauge client, parser, cache |
| `service/` | `RowController` (sensor thread), foreground service, beeper |
| `data/` | Room database (v4, with migrations), settings, course storage |
| `export/` | CSV / GPX / TCX |
| `ui/` | Compose screens |

More detail: [`docs/course.md`](docs/course.md) (lanes, chainage, the current model, the gauge).

## Roadmap

- **Course mode** ([#11](../../issues/11)): course pieces between fixed points with history ([#15](../../issues/15)), the cox's course display ([#17](../../issues/17)), a pass-splitting fix ([#25](../../issues/25)), and on-water validation ([#18](../../issues/18)).
- **Catch analysis** ([#1](../../issues/1)): boat check and catch-slip timing from the accelerometer ([#2](../../issues/2)–[#9](../../issues/9)), and a spike on true slip in degrees with a sensor on the oar ([#10](../../issues/10)).

## Contributing

Read [`AGENTS.md`](AGENTS.md) first: one branch and PR per issue, small tested commits, progress comments on the issue as a handover log, and personal data kept out of the repo.
