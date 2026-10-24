# Manual gear lap JSON

With **Manual shift buttons** enabled, completed laps are saved locally under
`files/manual_gear_laps/<id>.json`. The app keeps the 50 most recently saved laps.
Selecting a lap in Settings stores that lap ID as the automatic gear profile for its
track. Turn manual mode off to replay the selected lap's gear sequence.

Toggle the manual controls from Settings or the HUD layout overlay list. In the
layout editor, drag the **+** and **−** buttons independently to position them,
pinch either button to resize both, and use the scale and opacity sliders for finer
adjustment. Both buttons are removed when the driving session ends.

While manual mode is active, the outgoing vehicle-state packets keep the selected
raw gear continuously locked. The game’s automatic gear changes are overwritten;
only queued button presses change the held gear, one adjacent gear per shift interval.
This does not suppress RPM or throttle telemetry.

Each file has `schemaVersion: 1` and these top-level fields:

| Field | Meaning |
| --- | --- |
| `id` | Unique lap record ID and filename stem |
| `trackId` | Detected track identifier |
| `carId` | Game car ID, or `null` if unavailable |
| `lapTimeMs` | Completed lap time in milliseconds |
| `recordedAtMs` | Unix timestamp in milliseconds |
| `samples` | Ordered telemetry rows sampled around the lap |
| `shifts` | Observed gear-change events |

Each `samples` row is an array in this order:
`[distanceFraction, elapsedSeconds, x, y, z, speedKmh, rpm, throttle, brake, rawGear, steering]`.
`distanceFraction` is normalized to the lap (0 to 1); throttle and brake are
normalized (0 to 1); `rawGear` is zero-based (raw 0 is displayed first gear).

Each `shifts` entry is an object with `distance`, `elapsedSeconds`, `fromGear`,
`toGear`, `speedKmh`, and `rpm`. Shift gears use the same zero-based raw values as
the samples. The selected profile follows the recorded per-sample gear sequence,
issuing at most one adjacent shift at a time and waiting for the game to acknowledge
each shift.
