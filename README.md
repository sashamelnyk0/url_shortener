# URL Shortener

![CI/CD](https://github.com/sashamelnyk0/url_shortener/actions/workflows/ci.yml/badge.svg)

A bit.ly-style URL shortener built as a system design exercise: **Spring Boot 4, PostgreSQL, Redis, Nginx, Docker and GitHub Actions**.

It covers the usual features (short links, custom aliases, expiry, click stats). Most of the work went into the parts that matter at scale: a cache in front of the database, click counting that doesn't write to the database on every click, rate limiting shared across instances, and stateless app servers behind a load balancer.

```
POST /api/links  {"long_url": "https://example.com/very/long/path"}
→ 201  {"short_code": "aZ3kP9x", "short_url": "http://localhost:8000/aZ3kP9x"}

GET /aZ3kP9x
→ 302  Location: https://example.com/very/long/path
```

---

## Contents

- [Architecture](#architecture)
- [Tech stack](#tech-stack)
- [Running locally](#running-locally)
- [API](#api)
- [Design decisions and trade-offs](#design-decisions-and-trade-offs)
- [Testing](#testing)
- [CI/CD](#cicd)
- [Project structure](#project-structure)
- [Known limitations and next steps](#known-limitations-and-next-steps)

---

## Architecture

```mermaid
flowchart LR
    U[Browser / API client] --> N[Nginx<br/>load balancer]
    N --> A1[App instance 1]
    N --> A2[App instance 2]
    A1 --> R[(Redis<br/>cache · click counters · rate limits)]
    A2 --> R
    A1 --> P[(PostgreSQL<br/>links · click totals)]
    A2 --> P
```

**Redirect (read path)**: the hot path, about 100 reads for every write:

1. `GET /{code}` → look up `link:{code}` in Redis.
2. **Hit** → `302` straight away, without touching the database.
3. **Miss** → read from PostgreSQL → `404` if unknown, `410` if expired → otherwise cache it with a TTL and return `302`.
4. Count the click with `HINCRBY clicks:pending {code} 1` in Redis.

**Create (write path)**:

1. Rate limit per client IP (Redis counter) → `429` if exceeded.
2. Validate the URL (`400` on bad input).
3. Insert with a random code, or with the custom alias (`409` if taken).
4. Write the new link to Redis, so the first click is already a cache hit.

**Background**: every 60 s, a scheduled job moves click counts from Redis to PostgreSQL in a single transaction.

---

## Tech stack

| Area | Choice |
|---|---|
| Language / framework | Java 21, Spring Boot 4 (Web MVC, Data JPA, Data Redis, Validation, Actuator) |
| Database | PostgreSQL 17, schema managed by **Flyway** (Hibernate only validates) |
| Cache / counters | Redis 7 |
| Mapping | MapStruct |
| Load balancing | Nginx (round robin, passive health checks, retry on failure) |
| Packaging | Multi-stage Docker image, non-root user |
| Tests | JUnit 5, Mockito, AssertJ, MockMvc, **Testcontainers** (real Postgres and Redis) |
| CI/CD | GitHub Actions → GitHub Container Registry |

---

## Running locally

**Requirements:** Docker Desktop. To run from source you also need JDK 21.

### Option A: the full system (2 instances behind Nginx)

```bash
docker compose --profile full up -d
```

This pulls the latest published image from GHCR and starts PostgreSQL, Redis, two app instances and Nginx. After about 20 seconds:

- App: <http://localhost:8000>
- Health: <http://localhost:8000/actuator/health>

To build the image from your local source instead of pulling it:

```bash
docker compose --profile full up -d --build
```

Stop everything with `docker compose --profile full down`.

### Option B: development (run the app from your IDE)

```bash
./mvnw spring-boot:run
```

Spring Boot's Docker Compose support starts **only** PostgreSQL and Redis from `compose.yaml` (the app and Nginx services sit behind the `full` profile). The app runs on <http://localhost:8080>.

### Try it

```bash
# create a link
curl -X POST http://localhost:8000/api/links \
  -H "Content-Type: application/json" \
  -d '{"long_url": "https://github.com"}'

# follow it (or open the short_url in a browser)
curl -i http://localhost:8000/<short_code>

# see which instance answered each request
curl -s -D - -o /dev/null http://localhost:8000/actuator/health | grep X-Served-By
```

### Configuration

Every value can be overridden with an environment variable.

| Property | Env variable | Default | Meaning |
|---|---|---|---|
| `spring.datasource.url` | `DB_URL` | `jdbc:postgresql://localhost:5433/urlshortener` | Database |
| `spring.data.redis.host` | `REDIS_HOST` | `localhost` | Redis |
| `app.base-url` | `APP_BASE_URL` | `http://localhost:8080` | Public URL used to build `short_url` |
| `app.code-length` | | `7` | Length of generated codes |
| `app.cache-ttl` | | `24h` | Maximum time a link stays in Redis |
| `app.clicks.flush-interval-ms` | | `60000` | How often clicks are moved to PostgreSQL |
| `app.rate-limit.max-creates` | | `10` | Link creations allowed per window, per IP |
| `app.rate-limit.window` | | `1m` | Rate limit window |

---

## API

All JSON uses `snake_case`. Errors use the standard [RFC 9457 Problem Details](https://www.rfc-editor.org/rfc/rfc9457) format.

### `POST /api/links`: create a short link

```json
{
  "long_url": "https://example.com/very/long/path",
  "custom_alias": "my-portfolio",
  "expires_at": "2027-12-31T00:00:00Z"
}
```

`custom_alias` and `expires_at` are optional.

| Status | When |
|---|---|
| `201 Created` | Returns `short_code` and `short_url`, plus a `Location` header |
| `400 Bad Request` | Invalid URL, invalid or reserved alias, past expiry date, malformed JSON |
| `409 Conflict` | Custom alias already taken |
| `429 Too Many Requests` | Rate limit exceeded, with a `Retry-After` header |

Responses also include `X-RateLimit-Limit` and `X-RateLimit-Remaining` headers.

### `GET /{code}`: redirect

| Status | When |
|---|---|
| `302 Found` | `Location` header points to the original URL |
| `404 Not Found` | Unknown code |
| `410 Gone` | Link has expired |

### `GET /api/links/{code}`: link info and stats

```json
{
  "short_code": "aZ3kP9x",
  "long_url": "https://example.com/very/long/path",
  "clicks": 1520,
  "created_at": "2026-12-11T14:05:23Z",
  "expires_at": null
}
```

### Error example

```json
{
  "type": "about:blank",
  "title": "Validation failed",
  "status": 400,
  "detail": "One or more fields are invalid",
  "instance": "/api/links",
  "errors": {
    "longUrl": "must be a valid http or https URL"
  }
}
```

---

## Design decisions and trade-offs

### Capacity assumptions

The design targets 100M new links per month with a 100:1 read/write ratio:

| | Estimate |
|---|---|
| Writes | ~40/s average, ~200/s peak |
| Reads (redirects) | ~4,000/s average, 10–20k/s peak |
| Links after 5 years | ~6 billion, ~3 TB |
| Hot set to cache (80/20) | ~35 GB, which fits in one Redis instance |

Writes are easy for a single database. Reads are the real load, which is why the design puts a cache in front of the database and is built to scale out horizontally.

### Short codes: random Base62 + unique index

- 7 characters from `[a-zA-Z0-9]` give 62⁷ ≈ **3.5 trillion** possible codes.
- Codes come from `SecureRandom`, so the next code can't be predicted from previous ones.
- The database's **UNIQUE index is the only judge** of uniqueness. The service tries the insert and, on a collision, generates a new code and retries, up to 5 times. There's no "check first, then insert" step, because two concurrent requests could both pass the check.
- **Why not a counter + Base62?** Sequential codes are guessable, and a shared counter needs coordination between instances. Random codes need none.
- Each retry uses `saveAndFlush` and runs in its own transaction, so a failed attempt doesn't mark the next one as rollback-only.

### `302` instead of `301`

Browsers cache a `301` permanently, so repeat clicks would never reach the server. That would break click counting and expiry. A `302` makes the browser ask every time.

### Cache-aside with a TTL that never outlives the link

- Redis stores only `link:{code} → original URL`.
- The TTL is `min(24h, time until the link expires)`. A cache hit is therefore always valid, and the redirect path never has to check `expires_at`: an expired link simply drops out of Redis and the database answers `410`.
- New links are written to Redis on creation, so the first click is already a hit.
- The redirect method is deliberately **not** `@Transactional`. A cache hit must not borrow a database connection.
- **Redis is optional.** Every Redis call catches `DataAccessException`, and timeouts are 500 ms instead of the default 60 s. If Redis goes down, redirects get slower but keep working from PostgreSQL.

### Click counting without a write per click

A naive `UPDATE links SET clicks = clicks + 1` on every redirect would turn a read-heavy system into a write-heavy one, with lock contention on popular links. Instead:

1. Each redirect runs `HINCRBY clicks:pending {code} 1` in Redis, which takes well under a millisecond.
2. Every 60 s, the flush job runs `RENAME clicks:pending → clicks:batch:<uuid>`. This is **atomic**: clicks that arrive during the flush go into a fresh hash and are never lost or counted twice.
3. The whole batch is written with `INSERT … ON CONFLICT DO UPDATE SET clicks = clicks + EXCLUDED.clicks` in **one transaction**.
4. If the database write fails, the counts are put back into `clicks:pending` for the next run.

**Why one hash instead of a key per link:** with one key per link, the job would first have to find the keys with `KEYS` or `SCAN` across all of Redis. With one hash, it always knows where the counts are.

**Safe with many instances:** only one `RENAME` can succeed, so when several instances run the job, exactly one processes each batch.

The stats endpoint adds pending Redis counts to the stored total, so numbers are current without waiting for a flush.

### Rate limiting

- Fixed-window counter: `INCR rate:create:{ip}:{window}`, with `EXPIRE` set on the first request of each window. `INCR` is atomic, so all instances share one limit.
- Implemented as a Spring MVC `HandlerInterceptor`, so the controller never runs for rejected requests and the service layer knows nothing about IP addresses.
- **Fails open:** if Redis is unavailable, requests are allowed. For a URL shortener, availability matters more than strict limits. A login or payment endpoint would usually fail closed instead.
- **The real client IP behind Nginx:** `server.forward-headers-strategy: native` reads `X-Forwarded-For`, but only from private-network proxies, so clients can't spoof their IP by sending the header themselves.

### Stateless app servers

Nothing is kept in application memory: links live in PostgreSQL, and the cache, counters and rate limits live in Redis. Any instance can serve any request, so instances can crash or be redeployed without users noticing. Nginx retries a failed request on the other instance, except `POST`, where a retry could create a link twice.

Two instances starting at the same time is also safe for migrations: Flyway takes a PostgreSQL lock, so only one of them applies them.

### Validation

- URLs are validated with the **same parser the redirect uses** (`java.net.URI`), so a URL that passes validation can always be redirected to. Only `http` and `https` with a host are accepted, which blocks `javascript:`, `file:`, `data:` and similar schemes.
- Links to the service's own domain are rejected, to prevent redirect loops.
- Custom aliases: 3–16 characters from `[a-zA-Z0-9_-]`. Reserved words such as `api`, `admin` and `actuator` are blocked, case-insensitively.
- Business exceptions don't know about HTTP. A single `@RestControllerAdvice` maps them to status codes, and unexpected errors return a generic `500` without leaking internal details.

---

## Testing

```bash
./mvnw verify      # requires Docker for Testcontainers
```

| Level | What | Tools |
|---|---|---|
| Unit | Code generator, service logic (retries, aliases, cache hits and misses, click counting), cache TTL logic, Redis-down fallbacks, rate limiter, URL validator, mapper | JUnit 5, Mockito, AssertJ |
| Slice | Exception handler → HTTP status and body; repository and unique constraint | `@WebMvcTest`, `@DataJpaTest` |
| Integration | Full HTTP flows against real PostgreSQL and Redis: create → redirect, aliases, 400/404/409/410/429, the cache serving a redirect after the DB row is deleted, clicks flushed and accumulated, rate limit per IP | `@SpringBootTest`, MockMvc, **Testcontainers** |

The integration tests use real PostgreSQL and Redis in containers, never H2 or mocks, so they catch SQL dialect and Redis behavior issues.

---

## CI/CD

`.github/workflows/ci.yml` runs on every push and pull request to `main`:

1. **build**: JDK 21 → `./mvnw verify` (all tests, including Testcontainers) → test reports uploaded as an artifact.
2. **docker** (only if tests pass): builds the image with layer caching.
   - Pull requests: build only, to check the Dockerfile.
   - Pushes to `main`: also pushed to GHCR as `latest` and `sha-<commit>`.

```bash
docker pull ghcr.io/sashamelnyk0/url_shortener:latest
```

Every commit has its own `sha-…` tag, so rolling back means changing one tag.

---

## Project structure

```
src/main/java/com/sasha/urlshortener/
├── common/
│   ├── GlobalExceptionHandler.java   # exceptions → RFC 9457 responses
│   ├── SchedulingConfig.java         # @EnableScheduling (can be turned off in tests)
│   └── validation/                   # @ValidUrl + UrlValidator
├── link/
│   ├── Link.java, LinkClick.java     # JPA entities
│   ├── LinkRepository.java, LinkClickRepository.java
│   ├── LinkController.java           # /api/links
│   ├── RedirectController.java       # /{code}
│   ├── LinkCache.java                # Redis cache-aside
│   ├── ClickCounter.java             # Redis click counters
│   ├── ClickFlushJob.java            # scheduled Redis → PostgreSQL flush
│   ├── CodeGenerator.java
│   ├── LinkMapper.java               # MapStruct
│   ├── dto/  exception/  service/
└── ratelimit/                        # RateLimiter, interceptor, WebConfig

src/main/resources/
├── application.yaml
└── db/migration/                     # Flyway migrations

compose.yaml        # Postgres + Redis (dev); + 2 app instances + Nginx with --profile full
Dockerfile          # multi-stage build, non-root runtime
nginx/nginx.conf    # load balancer config
```

---

## Known limitations and next steps

**Known limitations**

- **Fixed-window rate limiting** allows bursts at window boundaries: up to 2× the limit within a few seconds. A sliding window or token bucket would fix this.
- **`INCR` and `EXPIRE` are two commands.** A Lua script would make the rate-limit update fully atomic.
- **If Redis crashes**, up to one flush interval (60 s) of clicks can be lost. That's an accepted trade-off: exact counts matter less than fast redirects.
- **Leftover batch keys:** if Redis fails between `RENAME` and the end of a flush, a `clicks:batch:*` key is left behind. There's no recovery job for these yet.
- **Unknown codes always reach PostgreSQL.** Caching "not found" results for a short time would protect the database from code-scanning traffic.
- No user accounts: anyone can create links.

**Next steps**

- [ ] PostgreSQL read replica for cache misses, falling back to the primary on "not found" (replication lag)
- [ ] Click events through a message queue (Kafka / RabbitMQ) for richer analytics
- [ ] Negative caching for unknown codes
- [ ] Load test with k6 to check the read-path numbers
- [ ] Automatic deployment to a VPS
