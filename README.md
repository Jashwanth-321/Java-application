# Spice Route – Restaurant Application

A full-stack restaurant ordering app built with **Java 17** (REST API), **PostgreSQL 17** and a **responsive HTML/CSS/JS frontend** served by **nginx**. Everything runs with one Docker Compose command.

```
┌──────────────────┐  /api (APPLYN_PROXY)  ┌──────────────────┐  DATABASE_URL  ┌──────────────────┐
│ restaurant-web   │ ────────────────────▶ │ api-server       │ ─────────────▶ │ db               │
│ nginx + UI       │                       │ Java 17, :8080   │                │ postgres:17      │
│ host :8081       │                       │ (private)        │                │ :5432 (private)  │
└──────────────────┘                       └──────────────────┘                └──────────────────┘
```

## Features

- **Customer ordering page** (`/`): category filters, menu cards, cart with quantity controls, table number and total.
- **Kitchen dashboard** (`/admin.html`): live order list (auto-refresh every 10 s), order status updates (`PENDING → PREPARING → READY → SERVED`, or `CANCELLED`), revenue/summary stats, and menu availability toggles.
- **Server-side pricing**: order totals are always calculated from prices stored in the database; the client's prices are ignored.
- The database schema and a 17-item sample menu are created automatically on first start.

## Run it

Requirements: Docker Desktop (or Docker Engine + Compose v2).

```bash
docker compose up --build
```

- Customer app: http://localhost:8081
- Kitchen dashboard: http://localhost:8081/admin.html
- API health: http://localhost:8081/api/health

To use a different database password, set `DB_PASSWORD` before starting (defaults to `restaurant`, for local use only):

```bash
DB_PASSWORD=change-me docker compose up --build
```

Stop and remove containers (add `-v` to also delete stored data):

```bash
docker compose down
```

## REST API

All endpoints are under `/api`. Errors return `{"error": "..."}` with a 4xx/5xx status.

| Method | Path | Description |
|---|---|---|
| GET | `/api/health` | Service health check |
| GET | `/api/menu` | List all menu items (including unavailable ones) |
| POST | `/api/menu` | Add item: `{"name","category","price","description?","emoji?"}` |
| PATCH | `/api/menu/{id}/availability` | Body `{"available": true\|false}` |
| GET | `/api/orders` | List orders with items, newest first |
| POST | `/api/orders` | Place order: `{"customerName","tableNumber?","items":[{"menuItemId","quantity"}]}` (quantity 1–50) |
| PATCH | `/api/orders/{id}/status` | Body `{"status": "PENDING\|PREPARING\|READY\|SERVED\|CANCELLED"}` |

Example:

```bash
curl -X POST http://localhost:8081/api/orders \
  -H "Content-Type: application/json" \
  -d '{"customerName":"Ravi","tableNumber":4,"items":[{"menuItemId":5,"quantity":2}]}'
```

## Project layout

```
docker-compose.yml          # db, api-server, restaurant-web services
backend/
  Dockerfile                # Maven build → slim JRE runtime image
  pom.xml                   # Jackson + PostgreSQL driver, shaded jar
  src/main/java/com/restaurant/
    App.java                # HTTP server, routing, validation
    Database.java           # JDBC access, schema creation, menu seed
frontend/
  Dockerfile                # nginx serving static files
  nginx.conf                # serves UI and proxies /api/ to api-server
  public/
    index.html, app.js      # customer ordering page
    admin.html, admin.js    # kitchen dashboard
    styles.css              # shared styles
```

## Local development without Docker

Requires JDK 17, Maven and a running PostgreSQL instance:

```bash
cd backend
mvn package
DATABASE_URL=jdbc:postgresql://localhost:5432/restaurant DB_USER=restaurant DB_PASSWORD=restaurant \
  java -jar target/restaurant-api.jar
```

Then open `frontend/public/index.html` through any static server, pointing `/api` at `http://localhost:8080`.