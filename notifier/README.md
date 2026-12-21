# CosmiStream Notifier

A small self-hosted service that sends **UnifiedPush** notifications to the CosmiStream Android app when a
followed series gets a new episode, when a followed movie is about to be released (about 24 hours before),
and when it is released. Release data comes from Stremio's public **Cinemeta** add-on.

- Java 17, **no third-party dependencies**: the JDK HTTP server, HTTP client and JCA crypto only.
- Push delivery is standard **WebPush** (RFC 8030) with **RFC 8291** message encryption
  (`aes128gcm`, RFC 8188) and **VAPID** (RFC 8292). This is what the UnifiedPush Android connector 3.x
  expects, so any UnifiedPush distributor works (ntfy, NextPush, Sunup, a self-hosted ntfy on your LAN…).
- State is one JSON file (`state.json`) and a VAPID key pair (`vapid.json`) in the data directory, both
  written atomically with mode `600`.
- License: GPLv3, like the rest of CosmiStream.

The notifier only ever sees what the app sends it: a random device id, the push endpoint and its
encryption keys, and the IMDb ids/titles of followed items. The notifications are end-to-end encrypted
to the device, so the push distributor cannot read them.

## Quick start (Docker)

```sh
# Build the image from the repository root
docker build -t cosmistream-notifier notifier

# Generate a token once and keep it; you'll paste it into the app.
export NOTIFIER_TOKEN="$(openssl rand -hex 32)"

docker run -d --name cosmistream-notifier --restart unless-stopped \
  -e NOTIFIER_TOKEN="$NOTIFIER_TOKEN" \
  -e NOTIFIER_VAPID_SUBJECT="mailto:you@example.org" \
  -v cosmistream-notifier-data:/data \
  -p 127.0.0.1:8080:8080 \
  cosmistream-notifier
```

The container runs as an unprivileged user (uid `10001`) and keeps all state in the `/data` volume. If you
bind-mount a host directory instead of a named volume, make it writable for that uid
(`chown 10001:10001 ./notifier-data`).

### docker compose

```yaml
services:
  notifier:
    build: ./notifier            # or an image you pushed to your registry
    restart: unless-stopped
    environment:
      NOTIFIER_TOKEN: ${NOTIFIER_TOKEN:?set NOTIFIER_TOKEN}
      NOTIFIER_VAPID_SUBJECT: mailto:you@example.org
      # NOTIFIER_ALLOW_PRIVATE_ENDPOINTS: "true"   # only if your distributor (e.g. ntfy) is on your LAN
    volumes:
      - notifier-data:/data
    ports:
      - "127.0.0.1:8080:8080"    # put a TLS reverse proxy in front (see below)

volumes:
  notifier-data:
```

## Running without Docker

```sh
gradle :notifier:jar                       # -> notifier/build/libs/cosmistream-notifier.jar
NOTIFIER_TOKEN=... java -jar notifier/build/libs/cosmistream-notifier.jar
```

`gradle :notifier:run` and `gradle :notifier:installDist` (start scripts) also work.

## Configuration

| Variable | Default | Meaning |
| --- | --- | --- |
| `NOTIFIER_TOKEN` | *(required)* | Shared secret (at least 16 characters). The app sends it as `Authorization: Bearer …`. |
| `NOTIFIER_PORT` | `8080` | HTTP listen port. |
| `NOTIFIER_BIND` | `0.0.0.0` | Listen address (`127.0.0.1` when a reverse proxy runs on the same host). |
| `NOTIFIER_DATA_DIR` | `./data` (`/data` in Docker) | Where `state.json` and `vapid.json` live. Back it up; losing `vapid.json` means devices must re-register. |
| `NOTIFIER_INTERVAL_MINUTES` | `180` | How often Cinemeta is checked (5 … 10080). |
| `NOTIFIER_INITIAL_DELAY_SECONDS` | `60` | Delay before the first check after start. |
| `NOTIFIER_VAPID_SUBJECT` | `mailto:admin@localhost` | VAPID `sub` claim (`mailto:` or `https:`); some push services want a real contact. |
| `NOTIFIER_ALLOW_PRIVATE_ENDPOINTS` | `false` | Allow push endpoints on private/loopback/link-local addresses (needed for a LAN ntfy). Off by default to prevent SSRF. |
| `NOTIFIER_MAX_DEVICES` | `50` | Maximum number of registered devices. |
| `NOTIFIER_UPCOMING_HOURS` | `24` | How long before a movie's release the "upcoming" notification is sent. |
| `NOTIFIER_CINEMETA_URL` | `https://v3-cinemeta.strem.io` | Cinemeta base URL (for mirrors/testing). |
| `NOTIFIER_LOG_LEVEL` | `info` | `debug` also logs what was parsed for each followed id. |

Logs go to stdout. Push endpoints are logged by host only; tokens and keys are never logged.

## Reverse proxy and TLS

The notifier speaks plain HTTP. **Expose it only through a TLS-terminating reverse proxy** (Caddy, nginx,
Traefik…), otherwise the bearer token travels in clear text. Example `Caddyfile`:

```
notify.example.org {
    reverse_proxy 127.0.0.1:8080
}
```

nginx:

```nginx
location / {
    proxy_pass http://127.0.0.1:8080;
    client_max_body_size 64k;
}
```

Only the `/v1/` paths are served. `GET /v1/health` is unauthenticated and suitable for health checks.

## How it works

- Every `NOTIFIER_INTERVAL_MINUTES` the notifier fetches
  `https://v3-cinemeta.strem.io/meta/{type}/{id}.json` once per distinct followed IMDb id (at most about
  4 requests per second; non-IMDb ids are skipped).
- **Series:** an episode (season ≥ 1) is new when it has been released, was released after the follow was
  registered, and has not been sent to that device yet. Several new episodes of one show in one check are
  combined into one notification (`count`, plus the latest episode).
- **Movies:** `upcoming` once when the release is less than `NOTIFIER_UPCOMING_HOURS` away, `movie` once
  when it is released. Movies already released when followed are never announced.
- **Baseline:** when a device first follows something, everything already released is treated as seen.
  Re-registering keeps the original baseline of existing follows.
- If the push service answers `404`/`410` the device is removed. On `413`/`429`/`5xx`/network errors the
  message is retried on the next check.

## HTTP API

All bodies are JSON (UTF-8, max 64 KB). Every endpoint except `/v1/health` requires
`Authorization: Bearer <NOTIFIER_TOKEN>`. Errors are `{"ok":false,"error":"…"}` with a matching status code.

| Method & path | Body | Response |
| --- | --- | --- |
| `GET /v1/health` | – | `{"ok":true,"version":"…"}` |
| `GET /v1/vapid` | – | `{"publicKey":"<base64url uncompressed P-256 key>"}` |
| `PUT /v1/devices/{deviceId}` | see below | `{"ok":true,"follows":N}` |
| `DELETE /v1/devices/{deviceId}` | – | `{"ok":true}` |
| `POST /v1/devices/{deviceId}/test` | – | `{"ok":true}`, or `502` with `{"ok":false,"error":"…","status":<distributor status>}` |

`deviceId` is 8–64 characters of `[A-Za-z0-9_-]`. Register/update body (upsert; the follow list replaces the
previous one, max 2000 follows):

```json
{
  "endpoint": "https://ntfy.example.org/upAbC123?up=1",
  "p256dh": "<base64url uncompressed P-256 public key>",
  "auth": "<base64url 16-byte auth secret>",
  "follows": [
    {"id": "tt0903747", "type": "series", "title": "Breaking Bad"},
    {"id": "tt1375666", "type": "movie", "title": "Inception"}
  ],
  "lang": "en"
}
```

Status codes: `400` validation error (including endpoints rejected by the private-address guard), `401`
missing/wrong token, `403` device limit reached, `404` unknown device/path, `405` wrong method, `413` body
too large, `502` push delivery failed.

### Notification payload

The decrypted push message is JSON (at most 3 KB):

```json
{"v":1,"kind":"episode","id":"tt0903747","type":"series","title":"Breaking Bad",
 "season":5,"episode":16,"episodeTitle":"Felina","count":2,
 "released":"2013-09-30T05:00:00.000Z","poster":"https://…",
 "deepLink":"cosmistream://details/series/tt0903747?season=5&episode=16"}
```

`kind` is `episode`, `upcoming`, `movie` or `test`. `count` is present only when more than one new episode
was combined. Movie payloads have no `season`/`episode`/`episodeTitle`. A `test` payload contains only
`v`, `kind`, `title` and `sentAt`.

## Development

```sh
gradle :notifier:test :notifier:jar
```

The tests cover the RFC 8291 Appendix A test vector, VAPID JWT signatures, an end-to-end push to a local
fake push service (decrypted with the receiver key), API authentication and validation, and full check
cycles against a stubbed Cinemeta (baseline, new episodes, movie upcoming/released, retries, `410` cleanup).
