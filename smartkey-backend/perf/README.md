# SmartKey performance measurements (CT15)

Reproducible measurements for the thesis. Everything runs in throwaway containers; the development containers
(`smartkey-postgres`, `smartkey-manual-postgres`, `smartkey-mosquitto`) are never touched. Results are written to
`perf/results/` (ignored by git); the numbers that matter are copied by hand into `docs/performance-report.md`.

Requirements: Docker only (the SQL client and k6 run inside containers). Run every command from the `smartkey-backend`
folder in PowerShell.

## 1. Keyset versus OFFSET (`EXPLAIN (ANALYZE, BUFFERS)`)

```powershell
.\perf\run-keyset-benchmark.ps1
```

Starts `smartkey-perf-postgres` (`postgres:16-alpine`, data in memory, port 127.0.0.1:5440), creates a minimal copy of
`device_events` with the indexes of V8 and V14 (`sql/01-schema.sql`), seeds 1,000,000 rows over five key boxes
(`sql/02-seed.sql`, deterministic), measures OFFSET (`sql/03-bench-offset.sql`) and keyset (`sql/04-bench-keyset.sql`)
at several depths, prints the index usage (`sql/05-index-usage.sql`) and removes the container. Every measurement is
repeated three times and only the last (warm cache) plan is printed. Takes about one minute.

Three query forms are compared:

| Form | Where it comes from |
|---|---|
| OFFSET | the classic `limit 50 offset N` |
| keyset, OR form | the exact predicate of `DeviceEventRepository.findPageBefore` and `findAlertsBefore` |
| keyset, row value form | `(occurred_at, id) < (:at, :id)`, which PostgreSQL can use as an index range condition |

If a migration changes `device_events` or its indexes, update `sql/01-schema.sql` (it lists the migrations it copies).

## 2. Load tests (k6)

```powershell
.\perf\stack.ps1 up                      # builds the backend image, starts the stack, seeds data (several minutes)
.\perf\k6\run.ps1 -Script 01-public-availability.js -Vus 50 -Duration 2m
.\perf\k6\run.ps1 -Script 02-event-history.js      -Vus 30 -Duration 2m
# the same history test without queueing (one user, every depth) and with the depth capped at 10,000 rows
.\perf\k6\run.ps1 -Script 02-event-history.js      -Vus 1  -Duration 2m -ResultName k6-02-event-history-1vu
.\perf\k6\run.ps1 -Script 02-event-history.js      -Vus 30 -Duration 1m -MaxDepth 10000 -ResultName k6-02-event-history-shallow
.\perf\k6\run.ps1 -Script 03-booking-stress.js     -Vus 40 -Duration 1m -ResultName k6-03-booking-stress-default-limits

# second booking run: raise the public booking limits so that the database is measured, not the rate limiter
.\perf\stack.ps1 up -BookingIpLimit 1000000 -BookingCabinLimit 1000000
.\perf\k6\run.ps1 -Script 03-booking-stress.js -Vus 40 -Duration 1m -ResultName k6-03-booking-stress-raised-limits

.\perf\stack.ps1 down -RemoveImage       # removes containers, data, state file and the backend image
```

The stack (`docker-compose.perf.yml`, project `smartkey-perf`) has its own PostgreSQL 16 (2 CPUs, 2 GB, data in
memory) and the backend jar built from the working tree (2 CPUs, 1 GB, profile `demo`, MQTT off). `stack.ps1`
generates the secrets for each stack, so nothing secret is stored in the repository; they live in
`perf/results/stack-state.json`, which `down` deletes. k6 (`grafana/k6:1.0.0`) runs on the same machine, so the
numbers include its own CPU use; report the hardware next to them.

Data in the stack: 10 cabins in one property, about 4,300 reservations (past and future), one key box with
1,000,000 events (about 5 percent alerts). A thresholds failure makes k6 exit with code 99; the results are still saved.

| Script | What it measures | Thresholds (initial, from the plan) |
|---|---|---|
| `01-public-availability.js` | cabin list, cabin detail, availability calendar, search | p95 < 300 ms, errors < 1 % |
| `02-event-history.js` | `/events` and `/alerts` with a cursor at depth 0 to 990,000 | p95 < 200 ms, errors < 1 % |
| `03-booking-stress.js` | quotes and public bookings at the same time, 20 % of the bookings on one hot stay | p95 < 300 ms, no unexpected status, at most one hot stay created |
