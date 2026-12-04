# On-water validation: checklist

Print this, or keep it open on another phone. One outing covers tests 1–5. Each test says which issue it checks. Write the numbers into the log table at the end, then post the table as a comment on #18.

The **app records everything anyway**: drift results, pieces, every GPS fix, and the raw sensors if they're switched on. The notes are only for things the phone can't know (crew, wind, how it felt) and for a quick check against what the screen showed.

---

## Before you leave the house

- [ ] Phone charged ≥ 90 %. Note the battery %: ____
- [ ] **Settings → Developer: record raw sensors → ON** (#2)
- [ ] Settings → River gauge → ON (#16)
- [ ] Settings → Course: **Castleconnell – O'Briensbridge** is active (#13)
- [ ] Settings → Beeps → ON for the water. ⚠️ They play at **alarm volume**: turn them off again afterwards if the phone goes to class.
- [ ] Waterproof bag/mount. The phone must be **rigid**: stroke rate and catch analysis come from the boat's movement, so a wobbly mount spoils both.
- [ ] Optional for catch analysis (#9): a second phone filming at 240 fps side-on to the boat, from the bank or a launch.

## At the boathouse

- [ ] Mount the phone and note how: where, which way the screen faces, and how firm. ____
- [ ] Open **ON THE WATER**. Wait for the GPS dot to go green (±5 m or better).
- [ ] Check the gauge line shows a level: ____ m, ____ °C
- [ ] Tap **START** before pushing off, so the whole outing is one session.
- [ ] Check the **RAW · ~200 Hz** bar is showing. If it says under 190 Hz or "failed", note it. ____

## Tests on the water

### 1. Drifts at different places on the river (#14)
Sit still, blades off the water, and tap **DRIFT CALIBRATE**. Do it at three or four places, both narrow and wide (rough COURSE m in brackets):

| # | Where (COURSE m tile) | Along river, m/s | Sideways (wind), m/s | ± | Wind (calm/light/strong, direction) |
|---|---|---|---|---|---|
| a | near the boathouse (~300) | | | | |
| b | bridge / narrow section (~1200) | | | | |
| c | wide section (~2000) | | | | |
| d | near the spin (~2800) | | | | |

On the course the app uses only the along-river part. Tap **USE** each time, so the passes and the drifts can be compared afterwards.

### 2. Matched pieces, up and down (#14, #15)
Same stretch, same rate, same effort, once upstream and once downstream. For example **1000 m at 20 spm, paddle firm**: WORKOUTS → a 1000 m piece, starting at the same COURSE m both ways.

| Direction | Start COURSE m | Rate | Water split | GPS split | Felt (easy/firm/hard) |
|---|---|---|---|---|---|
| Up | | | | | |
| Down | | | | | |

If the current correction works, the **water splits match** and the GPS splits don't.

### 3. Full lap distance (#13)
Boathouse → spin → boathouse, any pace. At the end, note:
- Distance along the river (pieces / hybrid): ____ m
- GPS distance (GPS m tile): ____ m
- Published stretch: ~3.1 km each way.

### 4. Catch capture (#2, #9)
Three steady minutes at each rate. The **cox taps MARK** on any stroke that feels checked (boat stops or lurches at the catch). If filming, clap or splash at the start of each minute so the video can be lined up with the capture.

| Rate | Start time | Marks tapped | Notes (rough water? crew tired?) |
|---|---|---|---|
| 18 | | | |
| 24 | | | |
| 30+ | | | |

### 5. Course display (#17)
While rowing, glance at the strip and the course tiles (tap a tile to cycle to TO TURN / NEXT MARK / OFF LINE):
- [ ] Readable at arm's length in today's light?
- [ ] Boat triangle on the right lane and pointing the right way?
- [ ] At the spin: does TO SPIN reach ~0, and does it switch to TO BOATHOUSE within a few strokes?
- [ ] Any "Off course" when you weren't? Where? ____

## Back at the boathouse

- [ ] **HOLD TO STOP** to end the session.
- [ ] Battery %: ____ (start ____). Session length: ____ min. That gives % per hour.
- [ ] RAW file size shown at the end: ____ MB. That gives MB per hour.

## At home

- [ ] History → the session → **CSV**, **GPX** and **RAW SENSORS**. They go to `Downloads/RowCoach`.
- [ ] Copy them to the laptop into `private/captures/` (the raw file) and `private/` (the rest). Never commit them: they contain your GPS track.
- [ ] Run the capture report:
  `./gradlew testDebugUnitTest --tests '*ReplayCapture*' -ProwcoachPrivate=$PWD/private -i`
- [ ] Optional crash test (#2), at home not on the water: start a session with raw sensors on, wait 1 min, swipe the app away, then export RAW SENSORS and check the report still reads it ("TRUNCATED" is expected).
- [ ] Post the session log below on #18.

## Session log (copy into a comment on #18)

```
Date:            Crew:              Boat:
Gauge level:     Water temp:        Wind:
Phone mount:
Battery: start   % end   % over   min
RAW: delivered   Hz, size   MB over   min
Notes:
```
