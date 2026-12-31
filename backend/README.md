# UrbanCart Backend

Modular-monolith commerce API for the UrbanCart storefront: **Java 21 · Spring Boot 3.5 · PostgreSQL · JWT**.

The React storefront in the repository root consumes this API when `VITE_API_BASE_URL` is set, and falls back to its bundled demo mode otherwise.

---

## Stack

| Layer      | Choice                                                          |
| ---------- | --------------------------------------------------------------- |
| Runtime    | Java 21, Spring Boot 3.5.6                                       |
| Web        | Spring MVC + Bean Validation, springdoc OpenAPI (Swagger UI)   |
| Security   | Spring Security, stateless Bearer JWT (HS256), BCrypt, RBAC     |
| Persistence| Spring Data JPA (Hibernate), PostgreSQL, Flyway migrations       |
| Payments   | Pluggable `PaymentGateway` with a signed sandbox provider        |
| Testing    | JUnit 5, Mockito, AssertJ                                        |
| Build      | Maven 3.9                                                       |

---

## Project layout

```
src/main/java/com/urbancart
├── admin        dashboard + admin management APIs
├── auth         registration, login, refresh rotation, password reset
├── brand        brands
├── cart         persistent cart + coupons
├── category     categories
├── checkout     pricing summary and order placement
├── common       ApiResponse envelope, exceptions, Money/Hashing helpers, PricingService
├── config       AppProperties, SecurityConfig, admin bootstrap, OpenAPI
├── contact      contact messages
├── coupon       coupon validation and admin CRUD
├── inventory    stock and atomic reservations
├── newsletter   newsletter subscribers
├── order        customer orders, state machine, shipments
├── payment      payments, sandbox gateway, webhook processing
├── product      products, variants, public catalogue
├── review       product reviews + rating recalculation
├── security     JWT service/filter, security utils
├── shipment     shipments
├── user         users and addresses
└── wishlist     wishlist
src/main/resources/db/migration   Flyway V1 schema, V2 seed catalogue, V3 rating baseline
src/test/java/com/urbancart            JUnit 5 + Mockito unit tests
```

Every response uses the same envelope:

```json
{ "success": true, "data": {}, "error": null, "meta": null, "timestamp": "2026-01-01T00:00:00Z" }
```

Errors return `success: false` with `error.code`, `error.message` and optional field `details`.

---

## Requirements

- JDK 21
- Maven 3.9+ (or the Maven wrapper, when present)
- PostgreSQL 15+ (or Docker)

## Configure

Copy the environment template and fill in real values:

```bash
cp .env.example .env
```

| Variable                  | Purpose                                                                 |
| ------------------------- | ----------------------------------------------------------------------- |
| `DB_URL` / `DB_USERNAME` / `DB_PASSWORD` | PostgreSQL connection                                     |
| `JWT_SECRET`              | Base64 access-token secret, **at least 32 bytes** (`openssl rand -base64 48`) |
| `FRONTEND_URLS`           | Comma-separated CORS allowlist                                           |
| `APP_ADMIN_EMAIL` / `APP_ADMIN_PASSWORD` | Optional bootstrap admin (created once when both are set) |
| `PAYMENT_SANDBOX_KEY_ID` / `PAYMENT_SANDBOX_KEY_SECRET` / `PAYMENT_WEBHOOK_SECRET` | Sandbox provider credentials |
| `BCRYPT_STRENGTH`         | BCrypt cost (12 in production, 10 is fine for local dev)                |
| `EXPOSE_RESET_TOKEN`      | Return password-reset tokens in the response (dev only - never in production) |

The application **fails fast** at startup if `JWT_SECRET` is missing or decodes to fewer than 32 bytes, or if the payment sandbox secrets are missing.

## Run locally

With PostgreSQL available:

```bash
mvn spring-boot:run
```

Flyway applies the schema and seed catalogue on first start; Hibernate validates the mapping afterwards (it never creates tables). API: `http://localhost:8080/api/v1`, Swagger UI: `http://localhost:8080/swagger-ui.html`, health: `http://localhost:8080/actuator/health`.

## Run with Docker

From the repository root:

```bash
cp backend/.env.example .env        # fill in secrets
docker compose up --build
```

This starts PostgreSQL with a persistent volume and the API on port 8080.

---

## Tests

```bash
mvn test          # JUnit 5 + Mockito unit tests, no database required
mvn verify        # tests + packaged jar
```

The suite covers pricing and coupon math, JWT issuing/parsing and fail-fast secret validation, login attempt limiting, auth refresh/rotation rules, payment signature verification and sandbox refunds, the order state machine and cancellation policy, and entity invariants. Tests are deterministic and do not need Docker, a running app or PostgreSQL.

To generate a coverage report locally, add JaCoCo to the build (for example `mvn org.jacoco:jacoco-maven-plugin:prepare-agent test`) - coverage is not measured by default.

---

## Key API routes

| Area       | Routes                                                                                       |
| ---------- | -------------------------------------------------------------------------------------------- |
| Auth       | `POST /auth/register`, `/auth/login`, `/auth/refresh`, `/auth/logout`, `/auth/forgot-password`, `/auth/reset-password` |
| Catalogue  | `GET /products`, `/products/{idOrSlug}`, `/products/{id}/reviews`, `/categories`, `/brands`, `/shipping-methods` |
| Cart       | `GET /cart`, `POST /cart/items`, `PATCH|DELETE /cart/items/{id}`, `DELETE /cart`, `POST|DELETE /cart/coupon`, `POST /cart/merge` |
| Wishlist   | `GET /wishlist`, `POST /wishlist`, `DELETE /wishlist/{productId}`, `POST /wishlist/{productId}/move-to-cart` |
| Checkout   | `POST /checkout/summary`, `POST /checkout/orders` (accepts `Idempotency-Key`)                  |
| Orders     | `GET /orders`, `GET /orders/{id}`, `POST /orders/{id}/cancel`, `POST /orders/{id}/return`       |
| Payments   | `POST /payments/initiate`, `/payments/verify`, `/payments/sandbox/simulate`, `GET /payments/orders/{orderId}`, `POST /payments/webhook` |
| Account    | `GET|PUT /users/me`, `PUT /users/me/password`, CRUD `/addresses`                                 |
| Marketing  | `POST /contact`, `POST /newsletter`, `GET /coupons/validate`                                     |
| Admin      | `/admin/**` (dashboard, products, categories, brands, orders, coupons, reviews, customers, messages) |

Full request/response schemas are published at `/v3/api-docs` and in Swagger UI.

---

## Security notes

- **Stateless Bearer auth.** Access tokens are short-lived JWTs; refresh tokens are opaque, stored SHA-256 hashed, rotated on every use, and a reused token revokes the whole token family.
- **RBAC** with `CUSTOMER` and `ADMIN` roles; admin routes require `ADMIN`.
- **Login rate limiting** with a per-identity sliding window (in-memory; use Redis or a gateway limiter for a cluster).
- **BCrypt** password hashing; passwords are never logged or returned.
- **Server-authoritative pricing and stock.** Client prices, totals, stock, roles and statuses are never trusted; checkout recomputes everything and reserves stock atomically.
- **Payment safety.** Webhook signatures are verified before parsing, events are de-duplicated by provider event id, and card numbers/CVVs are never accepted or stored.
- **CORS allowlist** from `FRONTEND_URLS`, plus restrictive security headers and no auth cookies (so no CSRF token is required for the Bearer-only API).
- All secrets come from the environment - nothing is hardcoded.
