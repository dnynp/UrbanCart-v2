# UrbanCart

## 1. Project Overview

UrbanCart is a full-stack e-commerce web application for a modern Indian lifestyle store. Customers can browse a curated catalogue of audio, wearables, workspace, home, style and wellness products, search and filter the collection, save items to a wishlist, manage a shopping cart, apply coupons and complete a checkout with UPI, card, net banking or cash on delivery.

The storefront also works without the backend: bundled demo data and LocalStorage keep the complete shopping flow usable for previews, automated tests and offline development.

Key features:

- 25 demo products with images, variants, specifications and reviews
- Product search, category/brand/price/rating filters, sorting and pagination
- Persistent cart and wishlist, quantity limits and coupon codes
- Three-step checkout with Indian addresses, PIN codes, GST and shipping
- Demo accounts, protected profile page and order history
- Razorpay-compatible sandbox payments in full-stack mode
- Light/dark themes, responsive layouts and accessible components
- Lenis smooth scrolling, staggered scroll reveals and an animated hero headline with reduced-motion support
- ADMIN-only operations console at `/admin` for orders, products, inventory, customers, reviews, coupons and catalogue records, with the same solid-surface theme as the storefront and no glassmorphism

## 2. Technology Stack

**Frontend**

- React 19
- Vite 8
- Tailwind CSS
- React state (`useSyncExternalStore` stores in `src/context/`)
- React Router
- Motion (Framer Motion) and Lenis
- Lucide React

**Backend**

- Java 21
- Spring Boot 3.5
- Spring Security (JWT authentication)
- Spring Data JPA
- Bean Validation
- REST APIs

**Database**

- PostgreSQL
- Hibernate (JPA)
- Flyway migrations

**Tools**

- Maven
- Docker and Docker Compose
- Git and GitHub
- ESLint and Prettier
- Vitest and Playwright (frontend tests)
- JUnit 5 and Mockito (backend tests)

## 3. Project Architecture

```text
Browser (React Frontend)  →  Spring Boot REST API  →  PostgreSQL Database
```

**Frontend (`frontend/`)**

The React single-page application renders the storefront, manages client state (cart, wishlist, session, theme) and talks to the backend through a centralised API service layer. Without an API URL it runs in demo mode using bundled products and LocalStorage.

**Backend (`backend/`)**

The Spring Boot modular monolith exposes versioned REST endpoints under `/api/v1`. It handles authentication and authorization, catalogue queries, cart and wishlist persistence, checkout with stock reservation, orders, payments, reviews and admin operations.

**Database**

PostgreSQL stores users, products, inventory, carts, orders, payments and reviews. Flyway creates and seeds the schema; Hibernate validates the entities against it.

```text
urban-cart/
├── frontend/
├── backend/
├── docs/
├── .github/
├── docker-compose.yml
├── .gitignore
└── README.md
```

## 4. How to Run the Project

### Frontend Demo Mode

Requires Node.js 20+.

```bash
cd frontend
npm install
npm run dev
```

Open `http://localhost:5173`. Demo mode uses the bundled product data and LocalStorage, so no backend or database is required.

### Full-Stack Mode

Requires Docker.

```bash
docker compose up
```

Docker Compose starts PostgreSQL and the Spring Boot API (port `8080`). Create a root `.env` file from `backend/.env.example` first and set the database password, JWT secret and Razorpay test values.

Then configure the frontend API URL and start the frontend:

```bash
cd frontend
npm install
npm run dev
```

Set `VITE_API_BASE_URL=/api/v1` in `frontend/.env.local`. The Vite dev server proxies `/api` requests to the backend, and React communicates with the Spring Boot API through REST endpoints.

### Admin Panel

The admin console lives at `/admin` and is available to accounts with the `ADMIN` role. Sign-in returns you to the storefront and shows an **Admin panel** link in the header, mobile menu and profile page for administrators.

- **Demo mode:** sign in with `admin@urbancart.test` and any password of at least 6 characters. The demo console is backed by seeded LocalStorage data (orders, products, inventory, customers, reviews, coupons, categories and brands) under `urbancart-admin-demo-v3`. A signed-in customer who opens `/admin` sees an access notice with a **Continue as demo admin** option; no admin access is granted to regular demo accounts otherwise.
- **Full-stack mode:** create the bootstrap administrator with `APP_ADMIN_EMAIL`, `APP_ADMIN_PASSWORD` and `APP_ADMIN_NAME` in the root `.env` before starting the backend, then sign in with those credentials. The console calls the Spring Boot `/api/v1/admin/**` endpoints and requires a valid `ADMIN` JWT.

Admin routes: `/admin` (dashboard), `/admin/orders`, `/admin/products`, `/admin/inventory`, `/admin/customers`, `/admin/reviews`, `/admin/coupons` and `/admin/catalog` (categories and brands).

## 5. Environment Configuration

The repository includes `.env.example` templates only - never commit real credentials.

- `frontend/.env.example` - storefront settings: `VITE_API_BASE_URL`, `VITE_API_PROXY_TARGET` and `VITE_DEMO_MODE`.
- `backend/.env.example` - API settings: database connection, JWT secret, frontend origins, admin bootstrap, Razorpay test keys and optional commerce tuning.

Copy a template to a local file before editing:

```bash
cp frontend/.env.example frontend/.env.local
cp backend/.env.example .env
```

Leaving `VITE_API_BASE_URL` unset keeps the frontend in demo mode. The backend refuses to start without a valid `JWT_SECRET` (at least 32 bytes) and the Razorpay sandbox secrets.
