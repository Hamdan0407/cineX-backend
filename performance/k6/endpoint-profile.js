import http from "k6/http";
import { check, sleep } from "k6";

const base = (__ENV.K6_BASE_URL || "").replace(/\/$/, "");
const city = __ENV.K6_CITY || "Chennai";
const tmdbId = __ENV.K6_TMDB_ID || "550";
const endpoint = __ENV.K6_ENDPOINT || "bookable";

const urls = {
  movies: `${base}/api/movies`,
  availability: `${base}/api/shows/availability?city=${encodeURIComponent(city)}`,
  bookable: `${base}/api/shows/bookable-movies?city=${encodeURIComponent(city)}`,
  showtimes: `${base}/api/shows/tmdb/${encodeURIComponent(tmdbId)}?city=${encodeURIComponent(city)}`,
};

export const options = {
  scenarios: {
    endpoint: {
      executor: "constant-vus",
      vus: Number(__ENV.K6_VUS || 100),
      duration: __ENV.K6_DURATION || "30s",
      gracefulStop: "10s",
    },
  },
  thresholds: {
    http_req_failed: ["rate<0.01"],
  },
};

export default function () {
  if (!base || !urls[endpoint]) throw new Error("K6_BASE_URL and valid K6_ENDPOINT are required");
  const response = http.get(urls[endpoint], { tags: { endpoint } });
  check(response, { [`${endpoint} returns 2xx`]: (r) => r.status >= 200 && r.status < 300 });
  sleep(1);
}
