# 💊 Apothecary Express — E-Pharmaceutical Supply Chain

A microservices-based backend system demonstrating a clean, maintainable Service-Oriented Architecture (SOA) using **Java 21** and **Spring Boot 3.x**.

---

## 📖 Table of Contents

1. [Overview](#-overview)
2. [Core Business Flow](#-core-business-flow)
3. [Architecture](#-architecture)
4. [Services](#-services)
5. [Project Structure](#-project-structure)
6. [Database Schema](#-database-schema)
7. [API Reference](#-api-reference)
8. [Authentication Flow (JWT)](#-authentication-flow-jwt)
9. [Service Discovery (Eureka)](#-service-discovery-eureka)
10. [Gateway Routing](#-gateway-routing)
11. [Order Workflow & Inventory Reservation](#-order-workflow--inventory-reservation)
12. [Inter-Service Communication (OpenFeign)](#-inter-service-communication-openfeign)
13. [Getting Started](#-getting-started)
14. [API Documentation (Swagger)](#-api-documentation-swagger)
15. [Sample Requests & Responses](#-sample-requests--responses)
16. [Error Handling](#-error-handling)
17. [Testing](#-testing)
18. [Known Limitations](#-known-limitations)

---

## 🧾 Overview

**Apothecary Express** is a secure, microservices-based e-pharmaceutical supply chain and order fulfillment platform designed to manage users, medicines, inventory, and customer orders.

- Users can securely authenticate, browse available medicines, place orders, and track order status.
- Administrators can manage medicines, inventory, and order fulfillment.

A key requirement of the system is **accurate, real-time inventory management**. When an order is placed, the system verifies medicine availability and **atomically reserves** the required stock — preventing overselling even under concurrent order requests. If a stock reservation fails, the order is rejected and any previously reserved stock in that order is restored.

The system follows an **SOA architecture** using independent Spring Boot microservices:

| Component | Responsibility |
|---|---|
| **Auth Service** | User identity and JWT authentication |
| **Medicine Service** | Medicine catalog and inventory management |
| **Order Service** | Order processing and fulfillment |
| **API Gateway** | Single entry point for all client requests |
| **Eureka Server** | Dynamic service discovery and registration |

Inter-service communication between the Order Service and Medicine Service is handled via **OpenFeign**.

---

## 🔄 Core Business Flow

```
User
 ↓
React Frontend
 ↓
API Gateway
 ↓
JWT Authentication
 ↓
Order Service
 ↓
Medicine Service
 ↓
Check & Reserve Stock
 ↓
Create Order
 ↓
Order Tracking
```

---

## 🏗 Architecture

```mermaid
graph TD
    Client[React Frontend] -->|HTTP / REST| API[API Gateway :8080]
    API -->|Route: /api/auth/**| Auth[Auth Service :8081]
    API -->|Route: /api/medicines/**| Med[Medicine Service :8082]
    API -->|Route: /api/orders/**, /api/payments/**, /api/deliveries/**| Ord[Order Service :8083]

    Ord -->|OpenFeign| Med

    Auth --> DB1[(Auth DB)]
    Med --> DB2[(Medicine DB)]
    Ord --> DB3[(Order DB)]

    API -.-> Eureka[Eureka Server :8761]
    Auth -.-> Eureka
    Med -.-> Eureka
    Ord -.-> Eureka
```

---

## 🧩 Services

| Service Name | Port | Database | Role |
|---|---|---|---|
| `apothecary-eureka-server` | 8761 | N/A | Service registry and discovery |
| `apothecary-api-gateway` | 8080 | N/A | Entry point, routing, JWT filtering |
| `apothecary-auth-service` | 8081 | `auth_db` | User identity, JWT generation |
| `apothecary-medicine-service` | 8082 | `medicine_db` | Catalog and atomic inventory management |
| `apothecary-order-service` | 8083 | `order_db` | Order orchestration and placement |

---

## 📁 Project Structure

```
apothecary-express-parent/
├── pom.xml
├── Dockerfile                    # one build stage → five runtime targets
├── docker-compose.yml            # the single entry point for the whole stack
├── .dockerignore
├── .env.example
├── config/
│   └── application-common.yml    # shared Eureka / Actuator / JPA configuration
├── docker/
│   └── init.sql                  # creates auth_db, medicine_db, order_db
├── apothecary-eureka-server/
├── apothecary-auth-service/
├── apothecary-medicine-service/
├── apothecary-order-service/
├── apothecary-api-gateway/
└── apothecary-frontend/
    ├── Dockerfile                # Node build → nginx runtime
    ├── nginx/                   # server block + runtime config script
    ├── public/config.js
    └── src/
```

---

## 🗄 Database Schema

| Database | Tables |
|---|---|
| Auth DB | `users` |
| Medicine DB | `medicines` |
| Order DB | `orders`, `order_items`, `payments`, `deliveries`, `delivery_tracking_events` |

---

## 🔌 API Reference

### Auth Service

| Method | Endpoint | Access |
|---|---|---|
| `POST` | `/api/auth/register` | Public |
| `POST` | `/api/auth/login` | Public |
| `GET` | `/api/users/me` | Protected |

### Medicine Service

| Method | Endpoint | Access |
|---|---|---|
| `GET` | `/api/medicines` | Public |
| `GET` | `/api/medicines/{id}` | Public |
| `POST` | `/api/medicines` | Admin |
| `PUT` | `/api/medicines/{id}` | Admin |
| `PATCH` | `/api/medicines/{id}/stock` | Admin |
| `POST` | `/api/medicines/{id}/reserve` | Internal (Feign) |
| `POST` | `/api/medicines/{id}/restore` | Internal (Feign) |

### Order Service

| Method | Endpoint | Access |
|---|---|---|
| `POST` | `/api/orders` | Protected |
| `GET` | `/api/orders/{id}` | Protected, ownership verified |
| `GET` | `/api/orders/my` | Protected |
| `GET` | `/api/orders` | Admin |
| `POST` | `/api/orders/{id}/cancel` | Protected, ownership verified (restores stock) |
| `PATCH` | `/api/orders/{id}/status` | Admin |

### Payment Endpoints (Order Service)

| Method | Endpoint | Access |
|---|---|---|
| `POST` | `/api/payments/initiate` | Protected, ownership verified |
| `POST` | `/api/payments/verify` | Protected, ownership verified (HMAC-SHA256 signature verification) |
| `POST` | `/api/payments/{orderId}/fail` | Protected, ownership verified (restores stock) |
| `POST` | `/api/payments/{orderId}/cancel` | Protected, ownership verified (restores stock) |
| `GET` | `/api/payments/order/{orderId}` | Protected, ownership verified |
| `POST` | `/api/payments/webhook` | Public (Razorpay `X-Razorpay-Signature` verified) |

### Delivery Endpoints (Order Service)

| Method | Endpoint | Access |
|---|---|---|
| `POST` | `/api/deliveries` | Admin (requires `PaymentStatus.SUCCESS`) |
| `PATCH` | `/api/deliveries/order/{orderId}/status` | Admin (valid transition enforcement + tracking history) |
| `GET` | `/api/deliveries/order/{orderId}` | Protected, ownership verified |
| `GET` | `/api/deliveries/order/{orderId}/history` | Protected, ownership verified |
| `GET` | `/api/deliveries` | Admin |

---

## 🔐 Authentication Flow (JWT)

1. User logs in via Gateway → Auth Service.
2. Auth Service verifies the password using **BCrypt** and issues a signed JWT (HS256, 24h expiry) with `userId`, `role`, `email` and `sub` claims.
3. Client includes the JWT in the `Authorization: Bearer <token>` header on subsequent requests.
4. Gateway's `AuthenticationFilter` validates the token's signature and expiration. Missing, malformed, tampered or expired tokens return `401 Unauthorized`.
5. Gateway extracts the `userId` and `role` claims and forwards them as headers (`X-User-Id`, `X-User-Role`, `X-User-Email`) to downstream services. Client-supplied values for these headers are overwritten.
6. Admin-only endpoints (`POST/PUT/PATCH /api/medicines/**`, `PATCH /api/orders/**`, `GET /api/orders`) return `403 Forbidden` for non-admin tokens.
7. Auth Service also validates JWTs itself, so `/api/users/me` stays protected even if called directly.

### Seeded admin account

The Auth Service creates an admin on startup if it does not exist:

| Email | Password |
|---|---|
| `admin@apothecary.com` | `Admin@12345` |

Override with `ADMIN_EMAIL` / `ADMIN_PASSWORD` / `ADMIN_NAME` environment variables. Public registration always creates `USER` accounts.

---

## 🧭 Service Discovery (Eureka)

1. Eureka Server starts on port `8761`.
2. Microservices (Auth, Medicine, Order, Gateway) register themselves via `@EnableDiscoveryClient`.
3. Gateway dynamically routes requests based on registered service IDs (e.g., `lb://AUTH-SERVICE`).

### Health & Info (Actuator)

Every service exposes Actuator `health` and `info` on its own port:

| Service | Health | Info |
|---|---|---|
| Auth | http://localhost:8081/actuator/health | http://localhost:8081/actuator/info |
| Medicine | http://localhost:8082/actuator/health | http://localhost:8082/actuator/info |
| Order | http://localhost:8083/actuator/health | http://localhost:8083/actuator/info |
| Gateway | http://localhost:8080/actuator/health | http://localhost:8080/actuator/info |

`/actuator/health` returns `{"status":"UP"}` (includes the database check), and `/actuator/info` returns the service name and description. None of these paths require a JWT.

---

## 🚪 Gateway Routing

- Acts as a reverse proxy for all downstream services.
- Applies CORS policy globally.
- Protects private routes using `AuthenticationFilter`.

---

## 📦 Order Workflow & Inventory Reservation

1. Client sends `POST /api/orders` via the Gateway.
2. Order Service initiates a transaction.
3. Order Service calls Medicine Service's `reserveStock` via OpenFeign.
4. **Medicine Service performs an atomic update**:
   ```sql
   UPDATE medicines
   SET stock_quantity = stock_quantity - :q
   WHERE medicine_id = :id AND stock_quantity >= :q
   ```
5. If the affected row count is `0`, an `InsufficientStockException` is thrown.
6. **Compensation strategy**: If a later item in the order fails, a catch block in the Order Service iteratively calls `restoreStock` via Feign to revert any stock already reserved for that order.
7. Cancelling a `CONFIRMED` or `PROCESSING` order also restores its reserved stock; cancelling a `SHIPPED`/`DELIVERED` order is rejected with `409 Conflict`.

---

## 🔗 Inter-Service Communication (OpenFeign)

- `MedicineClient` interface is mapped to `MEDICINE-SERVICE`.
- Host resolution is handled dynamically through Eureka.
- Exposes `reserveStock` and `restoreStock` as `POST` endpoints for internal use by the Order Service.

---

## 🚀 Getting Started

### With Docker (recommended)

Requires Docker with the Compose plugin. Nothing else — no local Java, Maven, PostgreSQL or Node.

```bash
cd apothecary-express-parent

# 1. Create your environment file
cp .env.example .env
#    edit .env: set POSTGRES_PASSWORD, JWT_SECRET and the Razorpay keys

# 2. Build every image and start the whole stack
docker compose up --build

# 3. Check that every service is healthy
docker compose ps
```

| Service | URL | Container port |
|---|---|---|
| Frontend (React SPA) | http://localhost:3000 | 3000 → 80 |
| API Gateway | http://localhost:8080 | 8080 (also 9000) |
| Auth Service | http://localhost:8081 | 8081 (also 9001) |
| Medicine Service | http://localhost:8082 | 8082 (also 9002) |
| Order Service | http://localhost:8083 | 8083 (also 9003) |
| Eureka Dashboard | http://localhost:8761 | 8761 |
| PostgreSQL | `localhost:5432` | 5432 (set `POSTGRES_PORT` to change the host port if 5432 is taken) |

The browser only ever talks to the frontend on port **3000**; nginx reverse-proxies `/api` to the API Gateway, so no CORS configuration is needed.

```bash
docker compose logs -f          # follow the logs
docker compose down             # stop
docker compose down -v          # stop and delete the database volume
```

### Without Docker

```bash
# 1. Start PostgreSQL (auth_db, medicine_db, order_db)

# 2. Start Eureka Server
cd apothecary-eureka-server && mvn spring-boot:run

# 3. Start core services
cd apothecary-auth-service    && mvn spring-boot:run
cd apothecary-medicine-service && mvn spring-boot:run
cd apothecary-order-service    && mvn spring-boot:run

# 4. Start the API Gateway
cd apothecary-api-gateway && mvn spring-boot:run

# 5. Start the frontend
cd apothecary-frontend && npm run dev
```

> ⚠️ Start services in this order — Eureka first, then the core services, then the Gateway — so registration completes before routing begins.

The shared configuration in `config/application-common.yml` is picked up automatically whether you run from the `apothecary-express-parent` directory or from inside a module directory.

### Configuration overrides

Every service reads configuration from `application.yml` with environment-variable overrides, so no code changes are needed between machines:

| Variable | Used by | Default |
|---|---|---|
| `DATABASE_URL` / `DATABASE_USERNAME` / `DATABASE_PASSWORD` | Auth, Medicine, Order | `jdbc:postgresql://localhost:5432/<service>_db`, `postgres`, local dev password |
| `JWT_SECRET` | Auth Service, API Gateway | shared HS256 secret |
| `ADMIN_NAME` / `ADMIN_EMAIL` / `ADMIN_PASSWORD` | Auth Service (startup seed) | `Apothecary Admin` / `admin@apothecary.com` / `Admin@12345` |
| `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE` | all services | `http://localhost:8761/eureka/` |
| `RAZORPAY_KEY_ID` / `RAZORPAY_KEY_SECRET` / `RAZORPAY_WEBHOOK_SECRET` | Order Service | empty (required for live Razorpay sandbox calls) |
| `PUBLIC_API_URL` | Frontend (nginx) | `/api` — the same-origin path nginx proxies to the gateway |
| `API_GATEWAY_HOST` / `API_GATEWAY_PORT` | Frontend (nginx) | `api-gateway` / `8080` |
| `DNS_RESOLVER` | Frontend (nginx) | `127.0.0.11` — Docker's embedded DNS, valid on the Compose network |

Hibernate uses `ddl-auto: update`, so all three databases (`auth_db`, `medicine_db`, `order_db`) are created/updated automatically on startup and data persists across restarts.

---

## 📘 API Documentation (Swagger)

| Service | Swagger UI |
|---|---|
| Auth | `http://localhost:8081/swagger-ui/index.html` |
| Medicine | `http://localhost:8082/swagger-ui/index.html` |
| Order | `http://localhost:8083/swagger-ui/index.html` |

### 🧪 Postman collection

Import both files from `postman/`:

- `postman/Apothecary-Express.postman_collection.json`
- `postman/Apothecary-Express-Local.postman_environment.json`

Run the folders in order with the Collection Runner (or `newman`). The collection logs in as admin and as a fresh user, stores tokens automatically, and asserts both positive and negative cases:

```bash
npx newman run postman/Apothecary-Express.postman_collection.json \
  -e postman/Apothecary-Express-Local.postman_environment.json
```

Coverage: registration/login/JWT claims, missing and tampered tokens, admin vs user authorization, medicine CRUD and validation, order placement with stock reservation, ownership checks, cancellation with stock restoration, invalid state transitions, insufficient stock, unknown medicine, Eureka registration, Actuator health/info of all four services, header-spoofing resistance, and direct-service access rejection.

---

## 📤 Sample Requests & Responses

**Login**
```json
// POST /api/auth/login
{ "email": "test@example.com", "password": "password" }
```
```json
// Response
{ "token": "eyJhbG...", "user": { "id": 1, "role": "USER" } }
```

**Place Order**
```json
// POST /api/orders
{ "items": [ { "medicineId": 1, "quantity": 2 } ] }
```
```json
// Response
{ "orderId": 100, "totalAmount": 100.00, "orderStatus": "CONFIRMED" }
```

---

## ⚠️ Error Handling

The backend services implement **centralized exception handling** for consistent API responses. Common errors handled include:

- Invalid login credentials
- Duplicate user registration
- Medicine not found
- Insufficient medicine stock
- Invalid order requests
- Unauthorized access
- Forbidden admin operations
- Invalid or expired JWT tokens
- Internal service communication failures
- Unknown paths (`404`) and unsupported HTTP methods (`405`)

Each error returns an appropriate HTTP status code along with a meaningful error message.

---

## ✅ Testing

`mvn clean package` runs **81 tests across all modules, all passing**:

| Module | Tests | Coverage |
|---|---|---|
| Auth Service | 16 | registration/login, BCrypt hashing, duplicate email, invalid credentials, JWT claims/expiry/tampering, MockMvc integration |
| Medicine Service | 13 | CRUD, validation, stock reservation/restoration, non-positive quantity rejection, concurrent stock reservation (20 threads) |
| Order Service | 37 | totals, multi-item compensation, ownership, payment initiation/HMAC verification/webhooks/idempotency, delivery lifecycle & timestamped tracking history, Feign 503 resilience, end-to-end MockMvc integration |
| API Gateway | 15 | public routes, 401 for missing/malformed/tampered/expired/incomplete tokens, 403 for non-admin, header anti-spoofing, live Gateway HTTP routing integration |

An end-to-end Postman/Newman run adds **61 assertions across 38 requests** against the running stack.

---

## 🚧 Known Limitations

- The compensation strategy uses **sequential REST calls** rather than a two-phase commit or an event-driven approach (e.g., Kafka). This is suitable for a synchronous academic demonstration but not for highly distributed, eventually-consistent systems.
- Internal services trust the `X-User-*` headers injected by the Gateway. They are intended to be reachable only through the Gateway (direct calls without those headers are rejected with `400`), but they do not perform JWT validation themselves apart from the Auth Service.
- Default database/JWT/admin values in `application.yml` are for local demonstration only. Override them with environment variables (see [Configuration overrides](#configuration-overrides)) before using any shared environment.
