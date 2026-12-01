# Course mode

The training stretch is the Shannon from **Castleconnell Boat Club up to O'Briensbridge and back** (epic #11). This page explains how the app models it.

## Lanes, not banks

The crew rows **up** to O'Briensbridge on one side of the river, spins, and rows **down** to the club on the other. The app stores each lane as it's actually rowed (the *up lane* and the *down lane*) and never assumes which bank is which. If the crew changes sides, re-record that lane.

## Centreline and chainage

```
boathouse                                                    spin (O'Briensbridge)
   0 m ──────────────── chainage (metres along the river) ──────────────► ~3,400 m
   up lane   ═══════════════════════════════════════════════════════════►
   centre    ─────────────────────────────────────────────────────────────
   down lane ◄═══════════════════════════════════════════════════════════
```

- The **centreline** is built from the two lanes (`Centreline.build`). Each up-lane point is paired with the **nearest** point of the reversed down lane, and the midpoints are smoothed over ±25 m. It always runs **upstream** (boathouse → spin).
- **Chainage** is the distance along the centreline from the boathouse end. Any position is projected onto the centreline (`Course.locate`), so both lanes share one scale: *1,500 m* is the same place on the river whichever lane you're in.
- **River direction**: the water flows opposite to the centreline's direction at each chainage (`Course.downstreamBearingAt`). This is what lets the current follow the bends (#14).

## Recording a course

Settings → Course → **Record course on the water**:

1. **At the boathouse:** sit at the pontoon until GPS is ±5 m or better, then **MARK BOATHOUSE**. The position is averaged over the last fixes.
2. **Up lane:** row to O'Briensbridge in your normal lane at steady pressure. **ADD MARK** at landmarks (rename them later).
3. **SPIN** at the turn.
4. **Down lane:** row back in your normal lane, then **FINISH** at the boathouse.

Recorded tracks are cleaned (`TrackCleaner`): fixes worse than 10 m are dropped, as are impossible jumps (more than 8 m/s plus twice the fix accuracy) and points where the boat sat still. A 3-point median is applied, then the track is resampled to 5 m.

Either lane can be re-recorded on its own. Each save bumps the course **version**.

## Importing a GPX

A GPX of a normal outing (e.g. from Strava) works as a quick start. The track is split at the point furthest from the start: before it is the up lane, after it is the down lane. A one-way track becomes the up lane.

## Files

Courses are JSON files (`format: rowcoach-course`) in the app's private storage, one per course id. **Export GPX** writes the lanes as tracks and landmarks as waypoints, for checking in any map tool.

## The current on the course (#14)

Off a course the app uses one drift-measured current vector everywhere. On the course, the current is modelled along the river:

```
c(s) = U · k(s) · d(s)
```

- **d(s)**: the downstream direction at chainage *s*, from the course. The correction turns with every bend. One vector measured on one leg is wrong on the next: in a 90° bend it leaves water speed about 0.46 m/s (~15 s/500 m) wrong at a 0.5 m/s current.
- **k(s)**: the current's relative speed along the course (mean 1), in 100 m bins. It's learned after each session from pass pairs, stored with the course, and starts uniform.
- **U**: today's mean current speed, combined from:
  - **Drifts:** only the along-river part of a drift is current. The sideways part is mostly wind push and is shown but not used.
  - **Pass pairs:** going up and coming down the same 250 m at a matched stroke rate (±2 spm), `U·k = (v_down − v_up)/2`. No stopping needed, but stroke rate is a rough proxy for effort, so expect ±0.1–0.3 m/s per pair.
  - **The river gauge** (#16), as a starting value.

  These are combined by inverse-variance weighting. Drifts lose weight as they age (the current changes during a session), so the status bar shows `U ± σ` and which source dominates.

**What the watch history showed (Sep–Oct 2026):** U was within ±0.13 m/s on every session, i.e. no measurable current. The old Shannon below Parteen Weir mostly carries the compensation flow, and a strong current comes when the ESB spills. When U is within twice its uncertainty, the app says *"No measurable current"* rather than show a falsely precise number.

## River gauge (#16)

The app fetches the OPW gauge at **Castleconnell (station 25343)** while you're on the water: level on the staff gauge (sensor 0001) and water temperature (sensor 0002), every 15 min at the source. It fetches at the start and every 30 min, caches the last reading for offline use, and treats readings older than 2 h as stale. Data: Office of Public Works, waterlevel.ie, CC BY 4.0. Only public data is downloaded; nothing is sent.

- Each session stores the level and temperature, so History shows the river conditions on the day.
- **Level → current:** once at least 5 sessions on the course have both a level and a measured current (from drifts or passes), the app fits current against level. It uses that as the starting estimate before any drift, **only for levels it has already seen** (±0.1 m). The Sep–Oct 2026 history was all low water (about 0.5–0.7 m) with no measurable current, so until a spill is logged the model can only say "low water → about no current". It won't guess at flood levels.
- When the level is higher than any logged session, the status line turns coral. This is information, not a safety system: club rules and OPW/ESB notices always come first.
