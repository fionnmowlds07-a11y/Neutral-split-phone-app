# Raw capture format (`.rcap.gz`)

RowCoach can record everything the phone senses during a session, so catch analysis can be developed and tuned on a computer from real outings (#2).

## Recording one

1. **Settings → Developer: record raw sensors → ON.**
2. Start a session on the water as usual. A bar above the buttons shows `RAW · 200 Hz · n MB` and a **MARK** button. The cox taps MARK when a stroke feels checked. The rate turns coral if the phone delivers under 190 Hz.
3. Afterwards, in **History**, open the session and tap **RAW SENSORS** to copy the file into `Downloads/RowCoach`.
4. On the computer, put it in `private/captures/` (git-ignored: it contains your GPS track) and run:
   ```
   ./gradlew testDebugUnitTest --tests '*ReplayCapture*' -ProwcoachPrivate=$PWD/private -i
   ```

The setting is read when a session starts. Turning it on mid-session affects the next one.

## What's recorded

| Type | Code | Values | Rate (Pixel 8 Pro) |
|---|---|---|---|
| Accelerometer (raw, gravity included), m/s² | 1 | x, y, z | 200 Hz |
| Linear acceleration (Android fused, gravity removed), m/s² | 2 | x, y, z | **50 Hz max** |
| Gravity, m/s² | 3 | x, y, z | 200 Hz |
| Game rotation vector (quaternion, no magnetometer) | 4 | x, y, z, w | 200 Hz |
| Gyroscope, rad/s | 5 | x, y, z | 200 Hz |
| GNSS fix (f64) | 10 | see below | 1 Hz |
| Marker | 20 | code, argument | events |

Axes are the phone's own (Android sensor coordinates), not the boat's: finding the boat's fore-aft axis is #3.

The fused linear-acceleration sensor is capped at 50 Hz on the Pixel 8 Pro, even when asked for more. For anything faster, use raw accelerometer minus gravity.

**GNSS values**, in order (NaN when the phone didn't provide one): UTC time (ms since 1970), latitude, longitude, altitude (m), horizontal accuracy (m), vertical accuracy (m), speed (m/s), speed accuracy (m/s), bearing (°), bearing accuracy (°).

**Markers:** 1 session start, 2 session stop, 3 MARK (argument: mark number, from 1), 4 piece start, 5 piece end (argument: piece index, from 0), 6 drift start, 7 drift end.

## Layout

The file is gzip-compressed. Inside, all numbers are little-endian:

```
"RCAP"            4 bytes
version           u16   (1)
header length     u32
header            UTF-8 JSON: device, Android version, app version, session id,
                  start time, and each sensor's name, vendor, resolution, range, min/max delay
records...        until end of file
```

Each record:

```
type   u8
t_ns   i64    elapsedRealtimeNanos: the boot clock that sensor events and GNSS fixes share
n      u8     number of values; top bit (0x80) set = values are f64, else f32
values n × f32 or n × f64
```

Because every record carries its own count, a reader can skip types it doesn't know. Records are mostly but not strictly in time order (sensors arrive in batches), so sort by `t_ns` before use.

The app sync-flushes the gzip stream every second. If the app is killed, the file is still readable up to the last flush, but the gzip trailer is missing. Python's `gzip` module raises `EOFError` at that point, so catch it, as below.

## Reading it in Python

```python
import gzip, json, struct, zlib
import numpy as np

def read_rcap(path):
    raw = open(path, "rb").read()
    if raw[:2] == b"\x1f\x8b":
        d = zlib.decompressobj(16 + zlib.MAX_WBITS)
        raw = d.decompress(raw)          # tolerates a missing trailer (app killed)
    assert raw[:4] == b"RCAP"
    version, hlen = struct.unpack_from("<HI", raw, 4)
    header = json.loads(raw[10:10 + hlen])
    i, recs = 10 + hlen, {}
    while i + 10 <= len(raw):
        typ, t_ns, nb = struct.unpack_from("<Bqb", raw, i)
        nb &= 0xff
        n, wide = nb & 0x7f, bool(nb & 0x80)
        size = n * (8 if wide else 4)
        if i + 10 + size > len(raw):
            break                        # record cut off mid-write
        vals = struct.unpack_from(f"<{n}{'d' if wide else 'f'}", raw, i + 10)
        recs.setdefault(typ, []).append((t_ns, *vals))
        i += 10 + size
    out = {}
    for typ, rows in recs.items():
        a = np.array(rows, dtype=float)
        out[typ] = a[np.argsort(a[:, 0], kind="stable")]
    return header, out

header, r = read_rcap("rowcoach_2026-12-05_0900.rcap.gz")
acc = r[1]                               # columns: t_ns, x, y, z
print(header["device"], len(acc) / ((acc[-1, 0] - acc[0, 0]) / 1e9), "Hz")
```

Note that `t_ns` above passes through a float64, which is exact to within a microsecond for the boot clock's range. Use integer parsing if you need the exact value.

## Size

Five sensors at 200 Hz is about 20 KB/s before compression. Gzip saves less on sensor noise than on text, so expect a few tens of MB per hour. The water screen shows the file size as it grows.
