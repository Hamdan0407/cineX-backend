# Catalog endpoint ownership audit

Source: preserved monolith controller annotations. Ownership below distinguishes the current monolith owner from Catalog's implemented subset. Phase 3 is not accepted.

## Implemented Catalog ownership candidates

Catalog implements database-backed reads for `/api/movies`, `/api/movies/{id}`, `/api/movies/by-tmdb/{tmdbId}`, `/api/movies/search`, `/api/theatres`, `/api/theatres/{id}`, `/api/theatres/city/{city}`, and `/api/theatres/cities`, plus `/api/search/movies`, `/api/search/autocomplete`, and `/api/search/trending`. Optional public provider read surfaces include the migrated TMDB, MovieGlu and Apify endpoints; live parity is unverified. Gateway routing is opt-in and remains disabled by default.

The following annotated monolith routes are not yet implemented with parity in Catalog and remain monolith-owned: movie/theatre pagination and paginated search, all screen and show endpoints, seat availability and locks, booking, payment, wallet, tickets, coupons, user/profile, admin dashboard, city endpoints, and media delivery. Booking/payment and seat-lock paths must not move in this phase.

## AdminDashboardController

```java
@RequestMapping("/api/admin/dashboard")
    @GetMapping
```

## ApifyBookmyshowController

```java
@RequestMapping("/api/external/bookmyshow")
    @GetMapping("/movies")
```

## BookingController

```java
@RequestMapping("/api/bookings")
    @PostMapping
    @GetMapping
    @GetMapping("/search")
    @GetMapping("/paginated")
    @GetMapping("/search/paginated")
    @PutMapping("/{bookingId}/status")
    @GetMapping("/{bookingId}")
    @GetMapping("/user/{userId}")
    @GetMapping("/clerk/{clerkUserId}")
    @DeleteMapping("/{bookingId}")
```

## BuildVersionController

```java
    @GetMapping("/api/meta/version")
```

## CacheController

```java
@RequestMapping("/api/cache")
    @GetMapping("/stats")
    @DeleteMapping("/evict-all")
    @DeleteMapping("/evict/{cacheName}")
```

## CityController

```java
@RequestMapping("/api/cities")
    @GetMapping
    @GetMapping("/search")
```

## CouponController

```java
@RequestMapping("/api/coupons")
    @PostMapping("/redeem")
    @GetMapping
    @PostMapping
```

## MediaController

```java
@RequestMapping("/api/media")
    @GetMapping("/movies/{tmdbId}/trailer")
```

## MovieController

```java
@RequestMapping("/api/movies")
    @PostMapping("/sync")
    @Operation(summary = "@PostMapping operation for ResponseEntity<MovieDto>")
    @PostMapping
    @PutMapping("/{id}")
    @DeleteMapping("/{id}")
    @GetMapping
    @GetMapping("/by-tmdb/{tmdbId}")
    @GetMapping("/{id}")
    @GetMapping("/search")
    @GetMapping("/paginated")
    @GetMapping("/search/paginated")
```

## MovieGluController

```java
@RequestMapping("/api/movieglu")
    @GetMapping("/films/now-showing")
    @GetMapping("/showtimes")
    @GetMapping("/showtimes/by-title")
    @GetMapping("/cinema-showtimes")
    @GetMapping("/cinemas-nearby")
    @GetMapping("/cinema/{cinemaId}")
```

## MovieSearchController

```java
@RequestMapping("/api/search")
    @GetMapping("/movies")
    @GetMapping("/autocomplete")
    @GetMapping("/suggestions")
    @GetMapping("/trending")
    @RequestMapping("/api/admin/search")
        @GetMapping("/status")
        @PostMapping("/reindex")
```

## PaymentController

```java
@RequestMapping("/api/payments")
    @PostMapping("/webhook")
    @PostMapping("/create-order")
    @PostMapping("/verify")
    @PostMapping("/wallet")
    @PostMapping("/cancel")
    @GetMapping("/booking/{bookingId}")
```

## ScreenController

```java
@RequestMapping("/api/screens")
    @PostMapping
    @PutMapping("/{id}")
    @DeleteMapping("/{id}")
    @GetMapping
    @GetMapping("/theatre/{theatreId}")
```

## SeatController

```java
@RequestMapping("/api/seats")
    @PostMapping("/layout/{screenId}")
    @PostMapping("/screen/{screenId}")
    @PutMapping("/{id}")
    @DeleteMapping("/{id}")
    @GetMapping("/screen/{screenId}")
```

## SeatWebSocketController

```java
    @PostMapping("/api/shows/{showId}/seats/lock")
    @DeleteMapping("/api/shows/{showId}/seats/lock")
    @GetMapping("/api/shows/{showId}/seats/held")
```

## ShowController

```java
@RequestMapping("/api/shows")
    @PostMapping
    @PutMapping("/{id}")
    @DeleteMapping("/{id}")
    @GetMapping
    @GetMapping("/availability")
    @GetMapping("/bookable-movies")
    @GetMapping("/tmdb/{tmdbId}")
    @GetMapping("/movie/{movieId}")
    @GetMapping("/{showId}/seats")
    @GetMapping("/paginated")
    @GetMapping("/search/paginated")
```

## TheatreController

```java
@RequestMapping("/api/theatres")
    @PostMapping
    @PutMapping("/{id}")
    @DeleteMapping("/{id}")
    @GetMapping
    @GetMapping("/{id}")
    @GetMapping("/city/{city}")
    @GetMapping("/cities")
    @GetMapping("/paginated")
    @GetMapping("/search/paginated")
```

## TicketController

```java
@RequestMapping("/api/tickets")
    @GetMapping("/verify/{ticketToken}")
    @GetMapping(value = "/qr/{ticketToken}", produces = MediaType.IMAGE_PNG_VALUE)
    @GetMapping(value = "/download/{ticketToken}", produces = MediaType.APPLICATION_PDF_VALUE)
    @GetMapping(value = "/download-by-booking/{bookingId}", produces = MediaType.APPLICATION_PDF_VALUE)
```

## TmdbController

```java
@RequestMapping("/api/tmdb")
    @GetMapping(value = "/now_playing", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/movie/{tmdbId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/movie/{tmdbId}/credits", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/movie/{tmdbId}/similar", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/movie/{tmdbId}/videos", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/trending", produces = MediaType.APPLICATION_JSON_VALUE)
    @GetMapping(value = "/upcoming", produces = MediaType.APPLICATION_JSON_VALUE)
```

## UserController

```java
@RequestMapping("/api")
    @PostMapping("/auth/register")
    @PostMapping("/auth/login")
    @PostMapping("/auth/admin-login")
    @GetMapping("/users/paginated")
```

## WalletController

```java
@RequestMapping("/api/wallet")
    @GetMapping
    @GetMapping("/transactions")
```

