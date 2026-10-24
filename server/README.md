# MadPlus realtime lobby service

This service is the authoritative cross-device transport for private lobbies and
Safety Car/flag state. Android clients must never advance lobby flag state
locally; they send commands and render versioned `FLAG_STATE` or `SNAPSHOT`
messages from this service.

## Configuration

Required:

```text
MADPLUS_TOKEN_SECRET=<at least 32 random characters>   # signs access tokens, never leaves the server
```

Recommended:

```text
MADPLUS_STEWARD_KEY=<at least 8 characters>            # needed to issue FIA/BOTH tokens; hand it to stewards out-of-band
```

Optional:

```text
MADPLUS_HOST=0.0.0.0
MADPLUS_PORT=8080                                       # Railway sets PORT, which takes precedence
MADPLUS_REQUIRE_DISTRIBUTED=true                        # refuse to start without DATABASE_URL + REDIS_URL
DATABASE_URL=postgres://user:pass@host:port/db          # Railway format is converted to JDBC automatically
REDIS_URL=redis://...
MONGO_URI=mongodb+srv://...                             # required for persistent lap traces and Discord account recovery
MONGO_DB_NAME=madplus                                    # optional; defaults to madplus
```

Discord account recovery also uses this MongoDB connection. The app syncs its
driver profile, personal bests, and latest 20 driving sessions to the
`discord_account_data` collection. Without `MONGO_URI`, `POST /v1/me/sync`
returns `503`, and profile setup cannot be completed until durable storage is
available.

Run locally with:

```bash
./gradlew :server:run
```

Railway builds `server/Dockerfile` (see root `railway.json`). CI compiles the
same Dockerfile and smoke-tests `/health` on every `server/**` change
(`.github/workflows/build-server.yml`), so a red server build shows up on
GitHub before it reaches Railway.

## Endpoints

```text
GET  /health
POST /v1/me/sync                    Authorization: Bearer <token>; merge and restore private account data
POST /v1/auth/token                 { accountId, role }  →  { accessToken, accountId, role, expiresAt }
POST /v1/lobbies                    Authorization: Bearer <token>  (FIA/BOTH only)
WS   /v1/lobbies/{lobbyCode}/ws     first frame must be JOIN with the access token
POST /v1/telemetry/lap-traces       Authorization: ******  submit an opted-in lap trace
POST /v1/telemetry/session-laps     Authorization: ******  submit an app-recorded lap time
GET  /v1/telemetry/lap-traces/benchmarks?class={class}
                                    list fastest Mad+ session time by track and class
GET  /v1/telemetry/lap-traces/best?track={trackId}&class={class}
                                    retrieve the fastest eligible matching trace
DELETE /v1/telemetry/lap-traces/me  Authorization: ******  delete the caller's traces
DELETE /v1/telemetry/session-laps/me
                                    Authorization: ******  delete the caller's session times
```

Session lap times are submitted automatically while a Mad+ account is signed in.
The server stores only that account's fastest app-timed lap for each exact track
layout and car class; race-report times are not used for this benchmark. Deleting
session lap times removes the current rows, but future app-recorded laps are
submitted again while signed in. The benchmark summary includes the winning
driver name and whether its telemetry trace is available.

Full lap-trace sharing is separately opt-in in the Android app. Submissions are
tied to the authenticated account, checked for a supported car/class, normalized distance,
monotonic elapsed time, valid telemetry ranges, and plausible position changes.
Passing these checks is community validation, not proof against cheating. The
service keeps each contributor's fastest trace for a track and car class;
new app versions also submit bounded, validated gear-shift events at their
captured distance and time;
benchmarks are selected by exact track ID (including reverse layouts) and class.
The best-trace endpoint chooses the fastest validated trace across all
contributors for that exact track and class. A faster submission replaces that
account's prior trace and appears on the next uncached benchmark read. Deleting
shared traces removes all traces for the authenticated account. If `MONGO_URI`
is not configured, the telemetry and session-lap endpoints return
`503 Service Unavailable`. Benchmark summaries expose only driver name, track,
class, lap time, source and trace availability; full telemetry is returned only
by the matching best-trace endpoint.

## Authentication

The app never holds `MADPLUS_TOKEN_SECRET`. It requests a token from
`POST /v1/auth/token` and caches it (12h lifetime, refreshed automatically an
hour before expiry, or immediately on a 401):

- **Drivers** send `{ "accountId": "...", "role": "DRIVER" }` with no extra
  credential. A token alone grants nothing — joining still requires the lobby
  code that only the FIA can produce.
- **FIA / BOTH** must also send the header `X-MadPlus-Steward-Key` matching
  `MADPLUS_STEWARD_KEY`. If the variable is unset, steward tokens are refused.

Token format (unchanged, verified by `HmacTokenVerifier`):

```text
base64url(accountId|role|expiresAtMillis).base64url(hmac-sha256(body, secret))
```

## Android configuration

Only the service base URL is entered on the device (`https://<railway-domain>`;
the app derives `wss://` for the WebSocket). FIA accounts additionally enter the
steward key. Lobby codes are generated by the service when an authenticated FIA
creates a lobby; drivers only type the 6-character code.

## Runtime model

The server validates account identity, role, lobby membership, state
transition, and assigned Safety Car permissions. Each accepted state mutation
increments the lobby version and is broadcast to every connected participant.
Reconnects receive an authoritative snapshot.

Without `DATABASE_URL` / `REDIS_URL` the service runs single-instance with
in-memory state — fine for testing, lost on restart. For a multi-replica
Railway deployment, provision PostgreSQL and Redis, set both URLs and
`MADPLUS_REQUIRE_DISTRIBUTED=true`, keep the `/health` check, and only then
scale above one replica. PostgreSQL stores lobby state and versions; Redis
fans out flag, telemetry, authority and signaling events between replicas.
