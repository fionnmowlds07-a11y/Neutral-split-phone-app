# Neutral split phone app (RowCoach)

A personal rowing speed coach for Android (built for a Pixel 8 Pro). It shows **speed through the water** — the "neutral split" — by measuring the river current with a short drift and subtracting it from GPS speed, so splits are comparable up- and down-stream.

## Features
- Water split and GPS split per 500 m, stroke rate from the accelerometer, distance per stroke
- Drift calibration: stop and drift for ~30 s; the app fits the current's speed and direction
- SpeedCoach-style workouts for the cox: distance/time pieces, intervals with timed or open rest, counted starts, beeps, Just Row pieces
- Per-piece results, session history, CSV / GPX / TCX export
- High-contrast big-digit display, portrait or landscape; all data stays on the phone (no internet permission)

## Build
Needs JDK 17+ and the Android SDK (platform 35, build-tools 35.0.0). Create `local.properties` with `sdk.dir=/path/to/Android/Sdk`, then:

```
./gradlew testDebugUnitTest      # unit tests (physics, stroke rate, workouts)
./gradlew installDebug           # install on a USB-connected phone
./gradlew recordPaparazziDebug   # re-render UI screenshots into app/src/test/snapshots/images
```

Core maths lives in `app/src/main/java/dev/rowcoach/physics/`, the workout engine in `.../workout/`.
