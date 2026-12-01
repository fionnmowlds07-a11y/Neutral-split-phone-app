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
