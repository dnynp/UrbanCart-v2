# How to Run UrbanCart (Step-by-Step Guide)

Hey! There are **two ways** to run UrbanCart depending on what you want to do:

1. **Quick Preview (Demo Mode)** — Just the website. No database, no backend, no Docker needed. Takes about 1 minute.
2. **Full App (Website + Backend + Database)** — Everything connected together: real accounts, database storage, cart, orders, and sandbox payments.

Pick whichever one fits you below.

---

## Option 1: Quick Preview (Frontend Only / Demo Mode)

This is the easiest way to see UrbanCart in action. It uses built-in sample products and saves your cart/wishlist right inside your browser.

### What you need
- **Node.js 20 or newer** (download from [nodejs.org](https://nodejs.org/) if you don't have it)

### Steps

1. **Open a terminal** inside the project folder.
2. **Go into the `frontend` folder:**
   ```powershell
   cd frontend
   ```
3. **Install the packages** (you only need to do this the first time):
   ```powershell
   npm install
   ```
4. **Start the website:**
   ```powershell
   npm run dev
   ```
5. **Open it in your browser:**
   Go to the address shown in the terminal, usually:
   ```
   http://localhost:5173
   ```

That's it! You're browsing UrbanCart.
To stop it later, click in the terminal and press **`Ctrl + C`**.

> **Note:** If you previously created `frontend/.env.local` for full-stack mode and want pure demo mode again, set `VITE_API_BASE_URL=` (empty) or `VITE_DEMO_MODE=true` inside it and restart `npm run dev`.

---

## Option 2: Run the Full App (React + Spring Boot + PostgreSQL)

Use this when you want real login/signup, saved orders, backend APIs, and PostgreSQL working together.

### What you need
- **Node.js 20+**
- **Docker Desktop** (easiest way to run PostgreSQL and the backend)
  - *Alternative:* **Java 21** + **Maven 3.9+** + **PostgreSQL 15+** installed on your computer

---

### Step 1: Set up your `.env` file

In the **main project folder** (the same folder as `docker-compose.yml`), copy the example file to `.env`:

```powershell
Copy-Item backend\.env.example .env
```

*(On macOS/Linux: `cp backend/.env.example .env`)*

Now open `.env` in your editor and fill in these values:

```ini
POSTGRES_DB=urbancart
POSTGRES_USER=urbancart
POSTGRES_PASSWORD=pick-a-strong-password

JWT_SECRET=paste-your-generated-secret-here

RAZORPAY_KEY_ID=rzp_test_your_key_id
RAZORPAY_KEY_SECRET=your_test_key_secret
RAZORPAY_WEBHOOK_SECRET=your_test_webhook_secret
```

Need a `JWT_SECRET`? Run this command to generate a safe random one and paste the result into `.env`:

```powershell
node -e "console.log(require('crypto').randomBytes(48).toString('base64'))"
```

*(Optional)* If you also want an **admin account** created automatically on startup, set these too:

```ini
APP_ADMIN_EMAIL=admin@urbancart.test
APP_ADMIN_PASSWORD=MyStrongPassword123!
APP_ADMIN_NAME=UrbanCart Admin
```

> **Watch out:** `APP_ADMIN_PASSWORD` must be **12 to 72 characters** long and include **at least one letter AND at least one number** — otherwise the backend will refuse to start. If you don't need an admin account right now, leave both `APP_ADMIN_EMAIL` and `APP_ADMIN_PASSWORD` empty.

*(Never share or commit your `.env` file — it's already in `.gitignore`.)*

---

### Step 2: Start PostgreSQL and the Backend

Pick **one** of these three methods:

#### Method A: Everything in Docker (easiest, recommended)

Make sure **Docker Desktop is open and running**, then in the main project folder run:

```powershell
docker compose up --build
```

- First time takes a few minutes while Docker downloads Java/Maven packages and builds the backend.
- Next times are much faster.
- Keep this terminal open (or run `docker compose up -d --build` to run it in the background).

#### Method B: Docker Database + Prebuilt Java JAR (fastest if you already built the JAR)

If you have **Java 21** installed and `backend\target\urbancart-backend-1.0.0.jar` already exists, you can skip the slow Docker Maven build:

1. Start only the database:
   ```powershell
   docker compose up -d --wait db
   ```
2. Load `.env` and start the backend:
   ```powershell
   Get-Content .env | Where-Object { $_ -match '^[A-Za-z_][A-Za-z0-9_]*=' } | ForEach-Object { $k, $v = $_ -split '=', 2; [Environment]::SetEnvironmentVariable($k.Trim(), $v.Trim(), 'Process') }
   $env:DB_URL = "jdbc:postgresql://localhost:5432/$($env:POSTGRES_DB)"
   $env:DB_USERNAME = $env:POSTGRES_USER
   $env:DB_PASSWORD = $env:POSTGRES_PASSWORD
   java -jar backend\target\urbancart-backend-1.0.0.jar
   ```
   *(If port `5432` is already used by a local PostgreSQL on your PC, start the database on port `5433` instead: `$env:POSTGRES_PORT='5433'; docker compose up -d --wait db` and use `localhost:5433` in `DB_URL` above.)*

#### Method C: No Docker (Local PostgreSQL + Maven)

1. Create a database and user in PostgreSQL:
   ```sql
   CREATE USER urbancart WITH PASSWORD 'your-password';
   CREATE DATABASE urbancart OWNER urbancart;
   ```
2. Set your environment variables in PowerShell:
   ```powershell
   $env:DB_URL = 'jdbc:postgresql://localhost:5432/urbancart'
   $env:DB_USERNAME = 'urbancart'
   $env:DB_PASSWORD = 'your-password'
   $env:JWT_SECRET = (node -e "console.log(require('crypto').randomBytes(48).toString('base64'))")
   $env:RAZORPAY_KEY_ID = 'rzp_test_your_key_id'
   $env:RAZORPAY_KEY_SECRET = 'your_test_key_secret'
   $env:RAZORPAY_WEBHOOK_SECRET = 'your_test_webhook_secret'
   ```
3. Run the backend:
   ```powershell
   cd backend
   mvn spring-boot:run
   ```

The first time the backend starts, **Flyway** automatically creates all database tables and loads the sample products for you.

---

### Step 3: Wait until the Backend is Ready

Before refreshing the website, double-check that the backend is actually awake by opening:

```
http://localhost:8080/actuator/health
```

When you see **`{"status":"UP",...}`**, the backend is ready!

---

### Step 4: Connect and Start the Frontend

Open a **second terminal** and run:

```powershell
cd frontend
Copy-Item .env.example .env.local
npm install
npm run dev
```

*(On macOS/Linux: `cp .env.example .env.local`)*

Open `frontend/.env.local` and make sure it has:

```ini
VITE_API_BASE_URL=/api/v1
VITE_API_PROXY_TARGET=http://localhost:8080
VITE_DEMO_MODE=false
```

This tells Vite to forward every `/api` request from the website straight to your Spring Boot backend on port `8080`.

---

### Step 5: Open UrbanCart!

| What | Link |
| --- | --- |
| **Storefront (Website)** | http://localhost:5173 |
| **Backend API** | http://localhost:8080/api/v1 |
| **API Docs (Swagger UI)** | http://localhost:8080/swagger-ui.html |
| **Health Check** | http://localhost:8080/actuator/health |

---

## How to Stop Everything

- **Frontend terminal:** press **`Ctrl + C`**
- **Backend terminal (if running with Java/Maven):** press **`Ctrl + C`**
- **Docker containers:** run:
  ```powershell
  docker compose down
  ```
  *(Your database data stays saved. Only add `-v` if you intentionally want to wipe the database and start fresh.)*

---

## Running Tests (Optional)

**Frontend tests:**
```powershell
cd frontend
npm test        # Unit tests (Vitest)
npm run lint    # Code quality checks
npm run build   # Check production build
```

**Backend tests** (requires Maven):
```powershell
cd backend
mvn test
```

---

## Common Problems & Easy Fixes

| What you see | Why it happens & how to fix it |
| --- | --- |
| **`502 (Bad Gateway)` on `/api/v1/...`** | The frontend is running, but the backend isn't ready on port `8080` yet. Check that the backend terminal/Docker build finished and `http://localhost:8080/actuator/health` shows `UP`, then refresh the browser. |
| **`FATAL: password authentication failed for user "urbancart"`** | Usually another PostgreSQL service on your computer is already using port `5432`, so the backend talked to the wrong database. Run Docker's database on port `5433` instead: `$env:POSTGRES_PORT='5433'; docker compose up -d --wait db` and point `DB_URL` to `localhost:5433`. Also make sure `DB_PASSWORD` matches `POSTGRES_PASSWORD`. |
| **`APP_ADMIN_PASSWORD must be 12-72 characters...`** | Your `APP_ADMIN_PASSWORD` in `.env` is too short or missing a digit/letter. Add at least one letter **and** one number (12–72 characters), or leave both `APP_ADMIN_EMAIL` and `APP_ADMIN_PASSWORD` blank to skip creating an admin. |
| **`JWT_SECRET is not configured`** | Make sure `JWT_SECRET` is set in `.env` using the `node -e` command from Step 1 (Base64 string of at least 32 bytes). |
| **Razorpay startup error** | Set `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, and `RAZORPAY_WEBHOOK_SECRET` in `.env`. Sandbox/test values work fine for local development. |
| **Website shows demo data instead of real API data** | `VITE_API_BASE_URL=/api/v1` is missing from `frontend/.env.local`, or `VITE_DEMO_MODE=true` is set. Update it and restart `npm run dev`. |
| **CORS error in browser console** | Make sure `FRONTEND_URLS` in `.env` includes `http://localhost:5173`, then restart the backend. |
| **Port already in use (`5173` or `8080`)** | Another app (or old terminal) is still running on that port. Close it, or change `SERVER_PORT` for the backend / run `npm run dev -- --port 5174` for the frontend. |
| **`enable_copy.js` message in browser console** | That's just a browser extension (not an error from UrbanCart). Safe to ignore! |

---

## Need more technical details?

- [README.md](README.md) — Project overview & tech stack
- [docs/SETUP_GUIDE.md](docs/SETUP_GUIDE.md) — Compact technical setup reference
- [docs/API_DOCUMENTATION.md](docs/API_DOCUMENTATION.md) — All API endpoints
- [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) — Tables and relationships
- [docs/DEPLOYMENT.md](docs/DEPLOYMENT.md) — Hosting & production notes
