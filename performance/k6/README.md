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
k6 run -e K6_PROFILE=100 performance/k6/cinex.js
k6 run -e K6_PROFILE=1000 performance/k6/cinex.js
k6 run -e K6_PROFILE=5000 performance/k6/cinex.js
k6 run -e K6_PROFILE=10000 performance/k6/cinex.js
```

The script measures public read paths only. Booking/payment tests must use a
dedicated staging account, test payment provider, and isolated seat inventory;
they are intentionally not automated against production.
