# CineX k6 load tests

Run only against an authorized staging deployment. Never point these scripts at
`cinextickets.in` or the production API.

Required environment variables:

```text
K6_BASE_URL=https://<authorized-staging-api>
K6_CITY=Chennai
K6_TMDB_ID=<staging movie id>
```

Examples:

```bash
k6 run --vus 100 --duration 2m performance/k6/cinex.js
k6 run --vus 1000 --duration 2m performance/k6/cinex.js
k6 run --vus 5000 --duration 2m performance/k6/cinex.js
k6 run --vus 10000 --duration 2m performance/k6/cinex.js

The `--vus` flag is intentional: it overrides the scenario deterministically
and avoids collisions with machine-level `K6_*` environment variables. For a
short local smoke test, use `--vus 100 --duration 5s`.
```

The script measures public read paths only. Booking/payment tests must use a
dedicated staging account, test payment provider, and isolated seat inventory;
they are intentionally not automated against production.

For local capacity work, launch the backend with the isolated `phase3` profile.
That profile disables only the in-process per-IP limiter because all local k6
VUs share one loopback address. Production and normal staging profiles keep the
limiter enabled; rate-limit behavior must be tested separately.
