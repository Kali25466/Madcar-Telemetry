# Telemetry reconstruction tools

These scripts are offline tools and do not run inside the Android VPN path.

```bash
python3 tools/reconstruct_track.py session1.jsonl session2.jsonl ... \
  --output reconstructed --step-ms 20 --map-step-m 0.5
python3 tools/plot_track.py reconstructed/fused_map.csv \
  --output reconstructed/track_map.png
```

The reconstruction uses the recorded `gameClock` when present, resamples to a
fixed sub-second grid, computes velocity with central finite differences, and
uses midpoint (`x[i+1] = x[i] + v_mid * dt`) dead reckoning as a diagnostic
and short-gap fallback. Invalid or epoch-like game-clock values are repaired
from recorder timestamps while preserving monotonic segments. Ten repeated
sessions are fused by the median on a configurable distance grid
(`--map-step-m`); per-axis MAD values show where the sessions disagree.

`map_x`, `map_z`, and `map_y` are relative coordinates. The source telemetry
does not contain an absolute map origin or true-north reference, so those
cannot be recovered without one external anchor. `map_y` is the recorded
relative height. Pitch is estimated from trajectory grade. With only `rotA`
and `rotB`, true roll is not observable; the exported `roll` field is a
diagnostic yaw-rate proxy. To obtain true pitch/roll/yaw, add all three
orientation components (or a quaternion) to the Android recorder.
