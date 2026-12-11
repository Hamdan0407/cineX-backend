import http from "k6/http";
import { check, sleep } from "k6";
import { Trend, Rate } from "k6/metrics";

const base = (__ENV.K6_BASE_URL || "").replace(/\/$/, "");
const city = __ENV.K6_CITY || "Chennai";
const tmdbId = __ENV.K6_TMDB_ID || "550";
const profile = Number(__ENV.CINEX_PROFILE || 100);
const inventory = new Trend("cinex_inventory_duration", true);
const failures = new Rate("cinex_read_failures");

export const options = {
  scenarios: {
    browse: {
      executor: "constant-vus",
      vus: profile,
      duration: __ENV.K6_DURATION || "2m",
      gracefulStop: "10s",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
    http_req_duration: ["p(95)<1500", "p(99)<3000"],
    cinex_read_failures: ["rate<0.01"],
  },
};

export default function () {
  if (!base) throw new Error("K6_BASE_URL is required");
  const requests = [
    ["movies", `${base}/api/movies`],
    ["availability", `${base}/api/shows/availability?city=${encodeURIComponent(city)}`],
    ["bookable", `${base}/api/shows/bookable-movies?city=${encodeURIComponent(city)}`],
    ["showtimes", `${base}/api/shows/tmdb/${encodeURIComponent(tmdbId)}?city=${encodeURIComponent(city)}`],
  ];
  for (const [name, url] of requests) {
    const started = Date.now();
    const response = http.get(url, { tags: { endpoint: name } });
    if (name === "bookable") inventory.add(Date.now() - started);
    const ok = check(response, { [`${name} returns 2xx`]: (r) => r.status >= 200 && r.status < 300 });
    failures.add(!ok);
  }
  sleep(1);
}
