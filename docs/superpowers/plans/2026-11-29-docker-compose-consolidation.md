# Docker Compose Consolidation & Containerization — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the duplicated, frontend-less Docker setup with one `docker-compose.yml` that builds and runs all seven components of the Apothecary Express platform.

**Architecture:** A single root `Dockerfile` builds all five Maven modules in one reactor and exposes five per-service runtime targets; a separate frontend Dockerfile builds the Vite app and serves it from nginx, which reverse-proxies `/api` to the API Gateway. Shared Spring configuration moves into `config/application-common.yml`, imported by the four client services via relative `optional:file:` paths so the same file works in a container (`WORKDIR /app`) and during local development.

**Tech Stack:** Docker Compose v2, Maven 3.9 + Temurin 21, Spring Boot 3.2.4 / Spring Cloud 2023.0.1, Eureka, PostgreSQL 16, Node 22 + Vite 8, React 19, nginx 1.x, `node:test`.

**Spec:** `docs/superpowers/specs/2026-11-29-docker-compose-consolidation-design.md`

## Global Constraints

- All paths are relative to `apothecary-express-parent/` unless stated otherwise.
- Java 21, Maven 3.9-eclipse-temurin-21-alpine builder, eclipse-temurin:21-jre-alpine runtime.
- Backend service ids in Eureka stay uppercase (`lb://AUTH-SERVICE`) — Eureka matches case-insensitively; do not change them.
- `spring.config.import` paths are relative to the process working directory. Every service that imports the shared file must list **both** `optional:file:./config/application-common.yml` and `optional:file:../config/application-common.yml`.
- `config/application-common.yml` may only contain properties that appear in **no other file**. It must never contain `spring.datasource.url`, `spring.datasource.username` or `spring.datasource.password`.
- Host ports published by compose are fixed: postgres `5432`, eureka `8761`, gateway `8080` + `9000`, auth `8081` + `9001`, medicine `8082` + `9002`, order `8083` + `9003`, frontend `3000` → container `80`.
- Compose service names are fixed and are the DNS names used inside the network: `postgresdb`, `eureka-server`, `auth-service`, `medicine-service`, `order-service`, `api-gateway`, `frontend`.
- The compose network is named `apothecary-network`; the volume is named `postgres_data`.
- The compose project name is `apothecary-express`.
- Image names keep the existing Docker Hub namespace `rampranai-0104/<service>:latest` so `docker compose push` still targets the user's repository.
- The runtime API base URL resolution order is fixed: `window.__APOTHECARY_CONFIG__.apiUrl` → `import.meta.env.VITE_API_URL` → `/api`.
- `apothecary-eureka-server` does **not** import the shared config file.
- `GET /api/medicines` is a public endpoint (no JWT) — it is the end-to-end assertion path.
- Do not modify any Java source file, any React component, or anything under `SOA_TEAMNO_3/frontend/`.
- Do not delete `.env` or any file under `.git` without an explicit instruction.

## Review Focus

Five failure modes the spec implies that no unit test covers — each is pinned to a task below:

1. **The shared config file silently fails to load.** `optional:file:` means a missing file is *not* an error — the service boots with no Eureka URL, no Actuator exposure and no JPA dialect, and only fails later at runtime. Pinned in Task 2: `/actuator/info` must return 200 (default Actuator exposure is `health` only, so a 200 proves the shared file loaded).
2. **The shared config import breaks local development.** Because the import is `optional:`, a wrong path is invisible; the developer runs `mvn spring-boot:run` from a module directory and gets a service with no Eureka registration. Pinned in Task 2: booting the gateway from a directory where neither `./config` nor `../config` resolves must still start successfully.
3. **nginx serves a stale API URL after redeploy.** The browser caches `config.js`, so a redeploy that changes `PUBLIC_API_URL` leaves the old URL in place. Pinned in Task 4: `/config.js` must be served with `Cache-Control: no-store`.
4. **nginx holds a stale gateway IP.** Resolving the upstream once at startup breaks when the gateway container is recreated with a new IP. Pinned in Task 4: the upstream must be resolved per request through a `resolver`, not baked into `proxy_pass`.
5. **The SPA calls the API directly instead of through nginx.** A missing `config.js` or a broken `VITE_API_URL` silently sends the browser to `http://localhost:8080/api`, bypassing nginx and depending on the gateway's CORS configuration. Pinned in Task 3: `public/config.js` must exist so the runtime-config path always resolves, and Task 7 asserts the request actually traverses nginx.

---

## File Structure

**Created:**
- `apothecary-express-parent/Dockerfile` — one Maven reactor → five runtime targets.
- `apothecary-express-parent/.dockerignore` — keeps `target/`, `node_modules/` and secrets out of the build context.
- `apothecary-express-parent/config/application-common.yml` — shared Eureka / Actuator / JPA configuration.
- `apothecary-express-parent/apothecary-frontend/Dockerfile` — Node build → nginx runtime.
- `apothecary-express-parent/apothecary-frontend/nginx/default.conf.template` — nginx server block with the `/api` proxy.
- `apothecary-express-parent/apothecary-frontend/nginx/05-write-config-js.sh` — writes the runtime API config at container start.
- `apothecary-express-parent/apothecary-frontend/src/config.js` — pure API-URL resolver (no `import.meta`), so it is unit-testable in plain Node.
- `apothecary-express-parent/apothecary-frontend/src/config.test.js` — unit tests for the resolver.
- `apothecary-express-parent/apothecary-frontend/public/config.js` — dev-time runtime config, overwritten in the container.

**Modified:**
- `apothecary-express-parent/docker-compose.yml` — the single compose file (7 services).
- `apothecary-express-parent/apothecary-frontend/src/api.js` — uses the resolver.
- `apothecary-express-parent/apothecary-frontend/index.html` — loads `/config.js`.
- `apothecary-express-parent/apothecary-frontend/package.json` — adds a `test` script.
- `apothecary-express-parent/apothecary-{auth,medicine,order}-service/src/main/resources/application.yml` — slimmed + shared import.
- `apothecary-express-parent/apothecary-api-gateway/src/main/resources/application.yml` — slimmed + shared import.
- `apothecary-express-parent/.env.example` — merged template.
- `apothecary-express-parent/README.md` — Docker quickstart, updated project structure.

**Deleted:**
- `apothecary-express-parent/compose.yml` — byte-identical duplicate of `docker-compose.yml`.
- `apothecary-express-parent/apothecary-{eureka-server,api-gateway,auth-service,medicine-service,order-service}/Dockerfile` — folded into the root Dockerfile.
- `apothecary-express-parent/.env.docker.example` — folded into `.env.example`.
- `apothecary-express-parent/.env.docker` — folded into `.env` (Task 6 verifies the credential values are identical first).

---

### Task 1: Root backend Dockerfile and build-context hygiene

**Files:**
- Create: `apothecary-express-parent/Dockerfile`
- Create: `apothecary-express-parent/.dockerignore`
- Delete: `apothecary-express-parent/apothecary-eureka-server/Dockerfile`
- Delete: `apothecary-express-parent/apothecary-api-gateway/Dockerfile`
- Delete: `apothecary-express-parent/apothecary-auth-service/Dockerfile`
- Delete: `apothecary-express-parent/apothecary-medicine-service/Dockerfile`
- Delete: `apothecary-express-parent/apothecary-order-service/Dockerfile`

**Interfaces:**
- Consumes: the existing Maven reactor at `apothecary-express-parent/pom.xml` (modules `apothecary-eureka-server`, `apothecary-auth-service`, `apothecary-medicine-service`, `apothecary-order-service`, `apothecary-api-gateway`).
- Produces: Docker build targets named `runtime-eureka`, `runtime-gateway`, `runtime-auth`, `runtime-medicine`, `runtime-order`. Each target produces an image whose entrypoint is `java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -jar app.jar`, running as the non-root user `apothecary`, with `WORKDIR /app` and the module's jar at `/app/app.jar`. Task 5 references these exact target names.

- [ ] **Step 1: Write `.dockerignore`**

Create `apothecary-express-parent/.dockerignore` with exactly this content:

```
# Build output — never ship compiled artefacts into the build context
**/target/
**/node_modules/
**/dist/

# Version control and IDE metadata
.git
.gitignore
.gitattributes
.idea/
.vscode/
*.iml
.settings/
.classpath
.project
.factorypath
.metadata/

# Secrets must never be baked into an image
.env
.env.*
!.env.example

# Terraform working state
**/.terraform/
*.tfstate
*.tfstate.*
*.tfvars
!*.tfvars.example
*.pem
*.key
```

- [ ] **Step 2: Write the root `Dockerfile`**

Create `apothecary-express-parent/Dockerfile` with exactly this content:

```dockerfile
# syntax=docker/dockerfile:1
#
# One build stage compiles all five Maven modules in a single reactor; each
# service then gets its own runtime stage that copies just its jar.
#
#   docker build --target runtime-auth -t rampranai-0104/auth-service:latest .

# ── Stage: build ────────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build

# POMs first, so the dependency layer is cached independently of source changes.
COPY pom.xml ./
COPY apothecary-eureka-server/pom.xml   apothecary-eureka-server/
COPY apothecary-api-gateway/pom.xml     apothecary-api-gateway/
COPY apothecary-auth-service/pom.xml    apothecary-auth-service/
COPY apothecary-medicine-service/pom.xml apothecary-medicine-service/
COPY apothecary-order-service/pom.xml   apothecary-order-service/

# Warm the local repository. `|| true` because go-offline is best-effort;
# anything it misses is downloaded by the package step below.
RUN mvn -B dependency:go-offline -q --no-transfer-progress || true

COPY apothecary-eureka-server/src   apothecary-eureka-server/src
COPY apothecary-api-gateway/src     apothecary-api-gateway/src
COPY apothecary-auth-service/src    apothecary-auth-service/src
COPY apothecary-medicine-service/src apothecary-medicine-service/src
COPY apothecary-order-service/src   apothecary-order-service/src

RUN mvn -B package -DskipTests --no-transfer-progress

# ── Stage: runtime base ─────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime-base
RUN apk add --no-cache curl wget \
 && addgroup -S apothecary \
 && adduser -S apothecary -G apothecary
WORKDIR /app
USER apothecary

# ── Runtime stages, one per service ─────────────────────────────────────────
FROM runtime-base AS runtime-eureka
COPY --from=build /build/apothecary-eureka-server/target/*.jar app.jar
EXPOSE 8761
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]

FROM runtime-base AS runtime-gateway
COPY --from=build /build/apothecary-api-gateway/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]

FROM runtime-base AS runtime-auth
COPY --from=build /build/apothecary-auth-service/target/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]

FROM runtime-base AS runtime-medicine
COPY --from=build /build/apothecary-medicine-service/target/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]

FROM runtime-base AS runtime-order
COPY --from=build /build/apothecary-order-service/target/*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
```

- [ ] **Step 3: Delete the five per-service Dockerfiles**

```bash
cd apothecary-express-parent
rm apothecary-eureka-server/Dockerfile \
   apothecary-api-gateway/Dockerfile \
   apothecary-auth-service/Dockerfile \
   apothecary-medicine-service/Dockerfile \
   apothecary-order-service/Dockerfile
```

- [ ] **Step 4: Build all five runtime targets**

```bash
cd apothecary-express-parent
for t in eureka gateway auth medicine order; do
  docker build --target "runtime-$t" -t "apothecary/$t:test" . || exit 1
done
```
Expected: five successful builds. The `build` stage is shared, so only the first invocation compiles; the rest reuse the cached Maven layer.

- [ ] **Step 5: Verify each image contains exactly one jar and runs as a non-root user**

```bash
for t in eureka gateway auth medicine order; do
  docker run --rm --entrypoint sh "apothecary/$t:test" -c \
    'ls /app/app.jar && test "$(id -u)" != "0"' || exit 1
done
```
Expected: each prints a single `/app/app.jar` path and exits 0 (the `id -u` check proves the image does not run as root).

- [ ] **Step 6: Verify the Eureka image actually boots**

```bash
docker run -d --name eureka-check -p 8761:8761 apothecary/eureka:test
sleep 25
curl -fsS http://localhost:8761/ | head -c 200
docker rm -f eureka-check
```
Expected: the Eureka dashboard HTML (contains "Eureka"), and the container is removed afterwards.

- [ ] **Step 7: Commit**

```bash
git add apothecary-express-parent/Dockerfile \
        apothecary-express-parent/.dockerignore \
        apothecary-express-parent/apothecary-eureka-server/Dockerfile \
        apothecary-express-parent/apothecary-api-gateway/Dockerfile \
        apothecary-express-parent/apothecary-auth-service/Dockerfile \
        apothecary-express-parent/apothecary-medicine-service/Dockerfile \
        apothecary-express-parent/apothecary-order-service/Dockerfile
git commit -m "build: consolidate backend Dockerfiles into one multi-target Dockerfile"
```

---

### Task 2: Shared Spring configuration

**Files:**
- Create: `apothecary-express-parent/config/application-common.yml`
- Modify: `apothecary-express-parent/apothecary-auth-service/src/main/resources/application.yml`
- Modify: `apothecary-express-parent/apothecary-medicine-service/src/main/resources/application.yml`
- Modify: `apothecary-express-parent/apothecary-order-service/src/main/resources/application.yml`
- Modify: `apothecary-express-parent/apothecary-api-gateway/src/main/resources/application.yml`

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `config/application-common.yml`, imported by the four client services. Task 5 bind-mounts it at `/app/config` in each of those four containers. The import list each service must declare is exactly:

```yaml
spring:
  config:
    import:
      - optional:file:./config/application-common.yml
      - optional:file:../config/application-common.yml
```

The order service additionally keeps its two pre-existing `.env` imports (see Step 4).

- [ ] **Step 1: Write `config/application-common.yml`**

Create `apothecary-express-parent/config/application-common.yml` with exactly this content:

```yaml
# Shared Spring Boot configuration for the Apothecary Express client services
# (auth-service, medicine-service, order-service, api-gateway).
#
# Imported by each service's own application.yml:
#
#   spring:
#     config:
#       import:
#         - optional:file:./config/application-common.yml
#         - optional:file:../config/application-common.yml
#
# Rules for this file:
#   1. Only properties that appear in NO other file may live here, so this
#      document can never conflict with a service's own values.
#   2. spring.datasource.url / username / password must NOT live here — each
#      service points at a different database.

spring:
  datasource:
    driver-class-name: org.postgresql.Driver
  jpa:
    hibernate:
      ddl-auto: update
    show-sql: true
    properties:
      hibernate:
        format_sql: true
        dialect: org.hibernate.dialect.PostgreSQLDialect

eureka:
  client:
    registry-fetch-interval-seconds: 5
    service-url:
      defaultZone: ${EUREKA_CLIENT_SERVICEURL_DEFAULTZONE:http://localhost:8761/eureka/}
  instance:
    prefer-ip-address: true

management:
  info:
    env:
      enabled: true
  endpoints:
    web:
      exposure:
        include: health,info
```

- [ ] **Step 2: Rewrite `auth-service`'s `application.yml`**

Replace `apothecary-express-parent/apothecary-auth-service/src/main/resources/application.yml` with exactly:

```yaml
server:
  port: 8081

spring:
  application:
    name: auth-service
  config:
    import:
      - optional:file:./config/application-common.yml
      - optional:file:../config/application-common.yml
  datasource:
    url: ${DATABASE_URL:jdbc:postgresql://localhost:5432/auth_db}
    username: ${DATABASE_USERNAME:postgres}
    password: ${DATABASE_PASSWORD:root}

info:
  app:
    name: auth-service
    description: Authentication and Authorization Service

app:
  jwt:
    secret: ${JWT_SECRET:404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970}
    expiration-ms: 86400000 # 24 hours
  seed:
    admin:
      name: ${ADMIN_NAME:Apothecary Admin}
      email: ${ADMIN_EMAIL:admin@apothecary.com}
      password: ${ADMIN_PASSWORD:Admin@12345}
```

- [ ] **Step 3: Rewrite `medicine-service`'s `application.yml`**

Replace `apothecary-express-parent/apothecary-medicine-service/src/main/resources/application.yml` with exactly:

```yaml
server:
  port: 8082

spring:
  application:
    name: medicine-service
  config:
    import:
      - optional:file:./config/application-common.yml
      - optional:file:../config/application-common.yml
  datasource:
    url: ${DATABASE_URL:jdbc:postgresql://localhost:5432/medicine_db}
    username: ${DATABASE_USERNAME:postgres}
    password: ${DATABASE_PASSWORD:root}

info:
  app:
    name: medicine-service
    description: Medicine and Inventory Service
```

- [ ] **Step 4: Rewrite `order-service`'s `application.yml`**

Replace `apothecary-express-parent/apothecary-order-service/src/main/resources/application.yml` with exactly:

```yaml
server:
  port: 8083

spring:
  application:
    name: order-service
  config:
    import:
      - optional:file:./config/application-common.yml
      - optional:file:../config/application-common.yml
      - optional:file:.env[.properties]
      - optional:file:../.env[.properties]
  datasource:
    url: ${DATABASE_URL:jdbc:postgresql://localhost:5432/order_db}
    username: ${DATABASE_USERNAME:postgres}
    password: ${DATABASE_PASSWORD:root}
  cloud:
    openfeign:
      client:
        config:
          default:
            connectTimeout: 5000
            readTimeout: 5000

info:
  app:
    name: order-service
    description: Order Processing Service

app:
  payment:
    razorpay:
      key-id: ${RAZORPAY_KEY_ID:}
      key-secret: ${RAZORPAY_KEY_SECRET:}
      webhook-secret: ${RAZORPAY_WEBHOOK_SECRET:}
      currency: INR
```

The two `.env` imports are preserved from the original file so that a developer who keeps the Razorpay keys in `.env` still has them resolved without exporting shell variables.

- [ ] **Step 5: Rewrite `api-gateway`'s `application.yml`**

Replace `apothecary-express-parent/apothecary-api-gateway/src/main/resources/application.yml` with exactly:

```yaml
server:
  port: 8080

spring:
  application:
    name: api-gateway
  config:
    import:
      - optional:file:./config/application-common.yml
      - optional:file:../config/application-common.yml
  cloud:
    gateway:
      httpclient:
        connect-timeout: 5000
        response-timeout: 10s
      globalcors:
        corsConfigurations:
          '[/**]':
            allowedOrigins: "*"
            allowedMethods:
              - GET
              - POST
              - PUT
              - PATCH
              - DELETE
              - OPTIONS
            allowedHeaders: "*"
      routes:
        - id: auth-service
          uri: lb://AUTH-SERVICE
          predicates:
            - Path=/api/auth/**, /api/users/**
          filters:
            - AuthenticationFilter

        - id: medicine-service
          uri: lb://MEDICINE-SERVICE
          predicates:
            - Path=/api/medicines/**
          filters:
            - AuthenticationFilter

        - id: order-service
          uri: lb://ORDER-SERVICE
          predicates:
            - Path=/api/orders/**, /api/payments/**, /api/deliveries/**
          filters:
            - AuthenticationFilter

info:
  app:
    name: api-gateway
    description: API Gateway for Apothecary Express

app:
  jwt:
    secret: ${JWT_SECRET:404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970}
```

- [ ] **Step 6: Verify the whole reactor still compiles and the existing tests pass**

```bash
cd apothecary-express-parent
mvn -B -q clean package -DskipTests
mvn -B -q test
```
Expected: BUILD SUCCESS for both. The three modules that have `src/test/resources/application.yml` keep their own test-scoped configuration, so the new import block does not affect the test profile.

- [ ] **Step 7: Verify the shared file is actually loaded (Review Focus #1)**

The gateway needs no database, so it is the service to exercise.

```bash
cd apothecary-express-parent
java -jar apothecary-api-gateway/target/apothecary-api-gateway-1.0.0-SNAPSHOT.jar &
GW_PID=$!
sleep 30
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/actuator/info
curl -s http://localhost:8080/actuator/info
kill $GW_PID
```
Expected: `200`, followed by a JSON body containing `"name":"api-gateway"` and `"description":"API Gateway for Apothecary Express"`. A `404` here means the shared file did **not** load — Actuator exposes only `health` by default, so `info` can only be reachable because `management.endpoints.web.exposure.include` came from `config/application-common.yml`.

- [ ] **Step 8: Verify the service still starts when the shared file is absent (Review Focus #2)**

```bash
cd /tmp
java -jar /home/ram-pranai-teja/Desktop/SOA/SOA_TEAMNO-3/apothecary-express-parent/apothecary-api-gateway/target/apothecary-api-gateway-1.0.0-SNAPSHOT.jar &
GW_PID=$!
sleep 30
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/actuator/health
kill $GW_PID
```
Expected: `200`. The process starts and serves requests even though neither `./config` nor `../config` resolves from `/tmp` — the `optional:` prefix means the missing import is skipped, not fatal. This is the local-development path.

- [ ] **Step 9: Commit**

```bash
git add apothecary-express-parent/config/application-common.yml \
        apothecary-express-parent/apothecary-auth-service/src/main/resources/application.yml \
        apothecary-express-parent/apothecary-medicine-service/src/main/resources/application.yml \
        apothecary-express-parent/apothecary-order-service/src/main/resources/application.yml \
        apothecary-express-parent/apothecary-api-gateway/src/main/resources/application.yml
git commit -m "refactor(config): extract shared Spring configuration into config/application-common.yml"
```

---

### Task 3: Frontend runtime API configuration

**Files:**
- Create: `apothecary-express-parent/apothecary-frontend/src/config.js`
- Create: `apothecary-express-parent/apothecary-frontend/src/config.test.js`
- Create: `apothecary-express-parent/apothecary-frontend/public/config.js`
- Modify: `apothecary-express-parent/apothecary-frontend/src/api.js`
- Modify: `apothecary-express-parent/apothecary-frontend/index.html`
- Modify: `apothecary-express-parent/apothecary-frontend/package.json`

**Interfaces:**
- Consumes: nothing from Task 1 or Task 2.
- Produces: `resolveApiUrl(runtimeConfig, buildUrl, fallback)` exported from `src/config.js`, and `window.__APOTHECARY_CONFIG__` read from `/config.js`. Task 4's nginx entrypoint writes exactly `window.__APOTHECARY_CONFIG__ = { apiUrl: "<PUBLIC_API_URL>" };` to `/usr/share/nginx/html/config.js`, which is the same path Vite serves `public/config.js` from in dev and copies to `dist/config.js` at build time.

- [ ] **Step 1: Write the failing test**

Create `apothecary-express-parent/apothecary-frontend/src/config.test.js` with exactly:

```js
import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveApiUrl, DEFAULT_API_URL } from './config.js';

test('runtime config wins over the build-time value', () => {
  assert.equal(
    resolveApiUrl({ apiUrl: '/api' }, 'http://localhost:8080/api'),
    '/api',
  );
});

test('build-time value is used when there is no runtime config', () => {
  assert.equal(
    resolveApiUrl(undefined, 'http://localhost:8080/api'),
    'http://localhost:8080/api',
  );
});

test('falls back to the same-origin default when nothing is set', () => {
  assert.equal(resolveApiUrl(undefined, undefined), DEFAULT_API_URL);
  assert.equal(DEFAULT_API_URL, '/api');
});

test('blank and non-string runtime values are ignored', () => {
  assert.equal(resolveApiUrl({ apiUrl: '   ' }, undefined), DEFAULT_API_URL);
  assert.equal(resolveApiUrl({ apiUrl: 42 }, undefined), DEFAULT_API_URL);
  assert.equal(resolveApiUrl({ apiUrl: null }, undefined), DEFAULT_API_URL);
});

test('a missing runtime config object is tolerated', () => {
  assert.equal(resolveApiUrl(null, undefined), DEFAULT_API_URL);
});
```

- [ ] **Step 2: Run the test to verify it fails**

```bash
cd apothecary-express-parent/apothecary-frontend
node --test src/
```
Expected: FAIL with `ERR_MODULE_NOT_FOUND` for `./config.js` — the module does not exist yet.

- [ ] **Step 3: Implement `src/config.js`**

Create `apothecary-express-parent/apothecary-frontend/src/config.js` with exactly:

```js
/**
 * Resolution of the API base URL used by the Axios client.
 *
 * The order is fixed:
 *   1. window.__APOTHECARY_CONFIG__.apiUrl — written at container start by
 *      nginx, so the URL can change without rebuilding the image.
 *   2. import.meta.env.VITE_API_URL — baked in at build time.
 *   3. DEFAULT_API_URL — same-origin '/api', which the nginx container
 *      reverse-proxies to the API Gateway.
 */
export const DEFAULT_API_URL = '/api';

export function resolveApiUrl(runtimeConfig, buildUrl, fallback = DEFAULT_API_URL) {
  const fromRuntime = runtimeConfig?.apiUrl;
  if (typeof fromRuntime === 'string' && fromRuntime.trim() !== '') {
    return fromRuntime.trim();
  }

  if (typeof buildUrl === 'string' && buildUrl.trim() !== '') {
    return buildUrl.trim();
  }

  return fallback;
}
```

- [ ] **Step 4: Run the test to verify it passes**

```bash
cd apothecary-express-parent/apothecary-frontend
node --test src/
```
Expected: 5 tests pass.

- [ ] **Step 5: Wire `src/api.js` to the resolver**

Replace `apothecary-express-parent/apothecary-frontend/src/api.js` with exactly:

```js
import axios from 'axios';
import { resolveApiUrl } from './config.js';

export const TOKEN_KEY = 'apothecary_token';
export const USER_KEY = 'apothecary_user';

const runtimeConfig = typeof window === 'undefined' ? undefined : window.__APOTHECARY_CONFIG__;

export const API_BASE_URL = resolveApiUrl(runtimeConfig, import.meta.env.VITE_API_URL);

export const api = axios.create({
  baseURL: API_BASE_URL,
  timeout: 15000,
  headers: { 'Content-Type': 'application/json' },
});

api.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) {
    config.headers.Authorization = `Bearer ${token}`;
  }
  return config;
});

export const authHeader = () => {
  const token = localStorage.getItem(TOKEN_KEY);
  return token ? { Authorization: `Bearer ${token}` } : {};
};
```

- [ ] **Step 6: Add the dev-time runtime config**

Create `apothecary-express-parent/apothecary-frontend/public/config.js` with exactly:

```js
// Runtime API configuration.
//
// In development the Vite dev server serves this file from `public/`, and the
// API Gateway runs on a different port, so the absolute URL is used here.
// In the container this file is overwritten at start-up by
// nginx/05-write-config-js.sh with the same-origin '/api' path, which the
// nginx container proxies to the API Gateway.
window.__APOTHECARY_CONFIG__ = { apiUrl: 'http://localhost:8080/api' };
```

- [ ] **Step 7: Load the runtime config from `index.html`**

In `apothecary-express-parent/apothecary-frontend/index.html`, insert this line as the **first** child of `<head>`, before the existing `<meta charset="UTF-8" />` tag:

```html
    <script src="/config.js"></script>
```

A plain classic script in `<head>` is executed during parsing, i.e. before the deferred module script `/src/main.jsx` runs, so `window.__APOTHECARY_CONFIG__` is always populated before the Axios client is created.

- [ ] **Step 8: Add a `test` script to `package.json`**

In `apothecary-express-parent/apothecary-frontend/package.json`, add a `"test"` entry to `scripts`, directly after the existing `"build"` entry:

```json
    "test": "node --test src/",
```

- [ ] **Step 9: Verify the frontend still builds and lints**

```bash
cd apothecary-express-parent/apothecary-frontend
npm run test
npm run lint
npm run build
```
Expected: the test file passes, `oxlint` reports no errors, and `vite build` writes `dist/`. Confirm `dist/config.js` exists and `dist/index.html` contains `src="/config.js"`.

- [ ] **Step 10: Commit**

```bash
git add apothecary-express-parent/apothecary-frontend/src/config.js \
        apothecary-express-parent/apothecary-frontend/src/config.test.js \
        apothecary-express-parent/apothecary-frontend/src/api.js \
        apothecary-express-parent/apothecary-frontend/public/config.js \
        apothecary-express-parent/apothecary-frontend/index.html \
        apothecary-express-parent/apothecary-frontend/package.json
git commit -m "feat(frontend): resolve the API base URL from a runtime config"
```

---

### Task 4: Frontend Dockerfile and nginx

**Files:**
- Create: `apothecary-express-parent/apothecary-frontend/Dockerfile`
- Create: `apothecary-express-parent/apothecary-frontend/nginx/default.conf.template`
- Create: `apothecary-express-parent/apothecary-frontend/nginx/05-write-config-js.sh`

**Interfaces:**
- Consumes: `window.__APOTHECARY_CONFIG__` from Task 3.
- Produces: an image that serves the SPA on port 80 and proxies `/api` to the gateway. Environment variables the container honours: `API_GATEWAY_HOST` (default `api-gateway`), `API_GATEWAY_PORT` (default `8080`), `PUBLIC_API_URL` (default `/api`), `DNS_RESOLVER` (default `127.0.0.11`). Task 5 sets the first three explicitly.

- [ ] **Step 1: Write the nginx server block**

Create `apothecary-express-parent/apothecary-frontend/nginx/default.conf.template` with exactly:

```nginx
server {
    listen      80;
    listen      [::]:80;
    server_name _;

    root  /usr/share/nginx/html;
    index index.html;

    # Docker's embedded DNS server. The upstream is resolved through this
    # resolver on every request rather than once at start-up, so the gateway
    # container can be recreated with a new IP without breaking this container.
    resolver ${DNS_RESOLVER} ipv6=off valid=10s;

    # Runtime configuration written by 05-write-config-js.sh at start-up.
    # It must never be cached, otherwise a redeploy would keep serving the
    # API URL from the previous container.
    location = /config.js {
        add_header Cache-Control "no-store, no-cache, must-revalidate" always;
        add_header Pragma        "no-cache" always;
    }

    # All API traffic is proxied to the API Gateway. The browser therefore
    # only ever talks to nginx (same origin), so no CORS preflight happens.
    location /api/ {
        set $api_upstream ${API_GATEWAY_HOST}:${API_GATEWAY_PORT};
        proxy_pass http://$api_upstream$request_uri;

        proxy_http_version 1.1;
        proxy_set_header Host              $host;
        proxy_set_header X-Real-IP         $remote_addr;
        proxy_set_header X-Forwarded-For   $proxy_add_x_forwarded_for;
        proxy_set_header X-Forwarded-Proto $scheme;
        proxy_set_header X-Forwarded-Host  $host;

        proxy_connect_timeout 10s;
        proxy_send_timeout    60s;
        proxy_read_timeout    60s;

        proxy_buffering off;
    }

    # React Router owns the client-side routes: unknown paths are served
    # index.html so the SPA can route them.
    location / {
        try_files $uri $uri/ /index.html;
    }
}
```

`proxy_pass http://$api_upstream$request_uri;` uses a variable, so nginx resolves the upstream per request through `resolver` instead of caching the IP from start-up (Review Focus #4). `$request_uri` carries the full original path and query string, so `/api/medicines?page=1` reaches the gateway unchanged.

- [ ] **Step 2: Write the entrypoint script**

Create `apothecary-express-parent/apothecary-frontend/nginx/05-write-config-js.sh` with exactly:

```sh
#!/bin/sh
# Writes the runtime API configuration consumed by the SPA (src/config.js).
# Runs on every container start, so PUBLIC_API_URL can be changed without
# rebuilding the image.
set -eu

PUBLIC_API_URL="${PUBLIC_API_URL:-/api}"

cat > /usr/share/nginx/html/config.js <<EOF
window.__APOTHECARY_CONFIG__ = { apiUrl: "${PUBLIC_API_URL}" };
EOF
```

- [ ] **Step 3: Write the frontend `Dockerfile`**

Create `apothecary-express-parent/apothecary-frontend/Dockerfile` with exactly:

```dockerfile
# syntax=docker/dockerfile:1
#
# Builds the Vite single-page app and serves it from nginx, which also
# reverse-proxies /api to the API Gateway.
#
#   docker build -t rampranai-0104/frontend:latest ./apothecary-frontend

# ── Stage: build ────────────────────────────────────────────────────────────
FROM node:22-alpine AS build
WORKDIR /app

# Manifests first so the npm layer is cached independently of source changes.
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund

COPY . .

# Fallback only: at runtime nginx rewrites config.js with PUBLIC_API_URL.
ARG VITE_API_URL=/api
ENV VITE_API_URL=$VITE_API_URL
RUN npm run build

# ── Stage: runtime ──────────────────────────────────────────────────────────
FROM nginx:alpine AS runtime

# gettext provides envsubst, which nginx's entrypoint uses to render
# /etc/nginx/templates/default.conf.template.
RUN apk add --no-cache gettext

COPY --from=build /app/dist /usr/share/nginx/html
COPY nginx/default.conf.template /etc/nginx/templates/default.conf.template
COPY nginx/05-write-config-js.sh /docker-entrypoint.d/05-write-config-js.sh
RUN chmod +x /docker-entrypoint.d/05-write-config-js.sh

# Restrict nginx's envsubst to the two variables the template actually uses,
# so nginx's own $host / $uri / $request_uri variables are never replaced.
ENV NGINX_ENVSUBST_FILTER="^(API_GATEWAY_HOST|API_GATEWAY_PORT|DNS_RESOLVER)$"

ENV API_GATEWAY_HOST=api-gateway
ENV API_GATEWAY_PORT=8080
ENV PUBLIC_API_URL=/api
ENV DNS_RESOLVER=127.0.0.11

EXPOSE 80
```

The base image's own entrypoint (`docker-entrypoint.sh`) runs every script in `/docker-entrypoint.d/` and then nginx's `20-envsubst-on-templates.sh` renders the template into `/etc/nginx/conf.d/default.conf`.

- [ ] **Step 4: Build the image**

```bash
cd apothecary-express-parent
docker build -t apothecary/frontend:test ./apothecary-frontend
```
Expected: build succeeds.

- [ ] **Step 5: Verify the static site and the runtime config**

```bash
docker network create fe-test-net
docker run -d --name fe-test --network fe-test-net -p 3000:80 \
  -e API_GATEWAY_HOST=api-gateway -e API_GATEWAY_PORT=8080 \
  apothecary/frontend:test
sleep 3
curl -fsS http://localhost:3000/ | grep -q '<div id="root">' && echo "index OK"
curl -fsS http://localhost:3000/config.js
curl -s -D - -o /dev/null http://localhost:3000/config.js | grep -i 'cache-control'
```
Expected: `index OK`; `config.js` contains `window.__APOTHECARY_CONFIG__ = { apiUrl: "/api" };`; the response carries `Cache-Control: no-store, no-cache, must-revalidate` (Review Focus #3).

- [ ] **Step 6: Verify the `/api` proxy reaches a stub upstream**

```bash
docker run -d --name api-gateway --network fe-test-net nginx:alpine
sleep 3
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:3000/api/medicines
docker rm -f api-gateway fe-test
docker network rm fe-test-net
```
Expected: `200`. The stub container is named `api-gateway`, so the nginx container resolves it through Docker's embedded DNS at `127.0.0.11` and proxies the request to it — proving the resolver-based upstream lookup works.

- [ ] **Step 7: Commit**

```bash
git add apothecary-express-parent/apothecary-frontend/Dockerfile \
        apothecary-express-parent/apothecary-frontend/nginx/default.conf.template \
        apothecary-express-parent/apothecary-frontend/nginx/05-write-config-js.sh
git commit -m "build(frontend): add Dockerfile with nginx serving the SPA and proxying /api"
```

---

### Task 5: The single `docker-compose.yml`

**Files:**
- Modify: `apothecary-express-parent/docker-compose.yml`
- Delete: `apothecary-express-parent/compose.yml`

**Interfaces:**
- Consumes: the build targets from Task 1 (`runtime-eureka`, `runtime-gateway`, `runtime-auth`, `runtime-medicine`, `runtime-order`), the frontend image from Task 4, and `config/application-common.yml` from Task 2.
- Produces: service names `postgresdb`, `eureka-server`, `auth-service`, `medicine-service`, `order-service`, `api-gateway`, `frontend` on network `apothecary-network`; volume `postgres_data`; project name `apothecary-express`. Task 7 verifies these.

- [ ] **Step 1: Replace `docker-compose.yml`**

Replace `apothecary-express-parent/docker-compose.yml` with exactly:

```yaml
# Single entry point for the whole Apothecary Express platform.
#
#   docker compose up --build      # build every image and start the stack
#   docker compose ps              # check health of every service
#   docker compose down -v         # stop and remove the database volume
#
# Secrets come from the .env file in this directory, which Compose loads
# automatically. See .env.example for every supported variable.

name: apothecary-express

services:
  postgresdb:
    image: postgres:16-alpine
    container_name: postgresdb
    restart: unless-stopped
    environment:
      POSTGRES_USER: ${POSTGRES_USER:-postgres}
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:-docker}
      POSTGRES_DB: ${POSTGRES_DB:-projectdb}
    ports:
      - "5432:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data
      - ./docker/init.sql:/docker-entrypoint-initdb.d/init.sql:ro
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U ${POSTGRES_USER:-postgres} -d ${POSTGRES_DB:-projectdb}"]
      interval: 5s
      timeout: 5s
      retries: 10
      start_period: 10s
    networks:
      apothecary-network:
        aliases:
          - postgres
          - postgresdb

  eureka-server:
    image: rampranai-0104/eureka-server:latest
    build:
      context: .
      dockerfile: Dockerfile
      target: runtime-eureka
    container_name: eureka-server
    restart: unless-stopped
    ports:
      - "8761:8761"
    environment:
      JAVA_TOOL_OPTIONS: "-Xms128m -Xmx512m"
      EUREKA_INSTANCE_HOSTNAME: eureka-server
      EUREKA_CLIENT_REGISTER_WITH_EUREKA: "false"
      EUREKA_CLIENT_FETCH_REGISTRY: "false"
    healthcheck:
      test: ["CMD-SHELL", "wget -q -O /dev/null http://localhost:8761/ || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 30s
    networks:
      - apothecary-network

  auth-service:
    image: rampranai-0104/auth-service:latest
    build:
      context: .
      dockerfile: Dockerfile
      target: runtime-auth
    container_name: auth-service
    restart: unless-stopped
    ports:
      - "8081:8081"
      - "9001:8081"
    environment:
      JAVA_TOOL_OPTIONS: "-Xms128m -Xmx512m"
      DATABASE_URL: jdbc:postgresql://postgresdb:5432/auth_db
      DATABASE_USERNAME: ${POSTGRES_USER:-postgres}
      DATABASE_PASSWORD: ${POSTGRES_PASSWORD:-docker}
      JWT_SECRET: ${JWT_SECRET:-404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970}
      ADMIN_NAME: ${ADMIN_NAME:-Apothecary Admin}
      ADMIN_EMAIL: ${ADMIN_EMAIL:-admin@apothecary.com}
      ADMIN_PASSWORD: ${ADMIN_PASSWORD:-Admin@12345}
      EUREKA_CLIENT_SERVICEURL_DEFAULTZONE: http://eureka-server:8761/eureka/
      EUREKA_INSTANCE_HOSTNAME: auth-service
      EUREKA_INSTANCE_STATUSPAGEURL: http://localhost:8081/actuator/info
    volumes:
      - ./config:/app/config:ro
    depends_on:
      eureka-server:
        condition: service_healthy
      postgresdb:
        condition: service_healthy
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:8081/actuator/health || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 40s
    networks:
      - apothecary-network

  medicine-service:
    image: rampranai-0104/medicine-service:latest
    build:
      context: .
      dockerfile: Dockerfile
      target: runtime-medicine
    container_name: medicine-service
    restart: unless-stopped
    ports:
      - "8082:8082"
      - "9002:8082"
    environment:
      JAVA_TOOL_OPTIONS: "-Xms128m -Xmx512m"
      DATABASE_URL: jdbc:postgresql://postgresdb:5432/medicine_db
      DATABASE_USERNAME: ${POSTGRES_USER:-postgres}
      DATABASE_PASSWORD: ${POSTGRES_PASSWORD:-docker}
      EUREKA_CLIENT_SERVICEURL_DEFAULTZONE: http://eureka-server:8761/eureka/
      EUREKA_INSTANCE_HOSTNAME: medicine-service
      EUREKA_INSTANCE_STATUSPAGEURL: http://localhost:8082/actuator/info
    volumes:
      - ./config:/app/config:ro
    depends_on:
      eureka-server:
        condition: service_healthy
      postgresdb:
        condition: service_healthy
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:8082/actuator/health || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 40s
    networks:
      - apothecary-network

  order-service:
    image: rampranai-0104/order-service:latest
    build:
      context: .
      dockerfile: Dockerfile
      target: runtime-order
    container_name: order-service
    restart: unless-stopped
    ports:
      - "8083:8083"
      - "9003:8083"
    environment:
      JAVA_TOOL_OPTIONS: "-Xms128m -Xmx512m"
      DATABASE_URL: jdbc:postgresql://postgresdb:5432/order_db
      DATABASE_USERNAME: ${POSTGRES_USER:-postgres}
      DATABASE_PASSWORD: ${POSTGRES_PASSWORD:-docker}
      EUREKA_CLIENT_SERVICEURL_DEFAULTZONE: http://eureka-server:8761/eureka/
      EUREKA_INSTANCE_HOSTNAME: order-service
      EUREKA_INSTANCE_STATUSPAGEURL: http://localhost:8083/actuator/info
      RAZORPAY_KEY_ID: ${RAZORPAY_KEY_ID:-}
      RAZORPAY_KEY_SECRET: ${RAZORPAY_KEY_SECRET:-}
      RAZORPAY_WEBHOOK_SECRET: ${RAZORPAY_WEBHOOK_SECRET:-}
    volumes:
      - ./config:/app/config:ro
    depends_on:
      eureka-server:
        condition: service_healthy
      postgresdb:
        condition: service_healthy
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:8083/actuator/health || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 40s
    networks:
      - apothecary-network

  api-gateway:
    image: rampranai-0104/api-gateway:latest
    build:
      context: .
      dockerfile: Dockerfile
      target: runtime-gateway
    container_name: api-gateway
    restart: unless-stopped
    ports:
      - "8080:8080"
      - "9000:8080"
    environment:
      JAVA_TOOL_OPTIONS: "-Xms128m -Xmx512m"
      EUREKA_CLIENT_SERVICEURL_DEFAULTZONE: http://eureka-server:8761/eureka/
      EUREKA_INSTANCE_HOSTNAME: api-gateway
      EUREKA_INSTANCE_STATUSPAGEURL: http://localhost:8080/actuator/info
      JWT_SECRET: ${JWT_SECRET:-404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970}
    volumes:
      - ./config:/app/config:ro
    depends_on:
      eureka-server:
        condition: service_healthy
      auth-service:
        condition: service_healthy
      medicine-service:
        condition: service_healthy
      order-service:
        condition: service_healthy
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:8080/actuator/health || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 12
      start_period: 40s
    networks:
      - apothecary-network

  frontend:
    image: rampranai-0104/frontend:latest
    build:
      context: ./apothecary-frontend
      dockerfile: Dockerfile
    container_name: frontend
    restart: unless-stopped
    ports:
      - "3000:80"
    environment:
      API_GATEWAY_HOST: api-gateway
      API_GATEWAY_PORT: "8080"
      PUBLIC_API_URL: /api
      DNS_RESOLVER: 127.0.0.11
    depends_on:
      api-gateway:
        condition: service_healthy
    healthcheck:
      test: ["CMD-SHELL", "wget -q -O /dev/null http://localhost/ || exit 1"]
      interval: 10s
      timeout: 5s
      retries: 5
      start_period: 5s
    networks:
      - apothecary-network

volumes:
  postgres_data:

networks:
  apothecary-network:
    name: apothecary-network
    driver: bridge
```

- [ ] **Step 2: Delete the duplicate `compose.yml`**

```bash
cd apothecary-express-parent
rm compose.yml
```
Verify first that it really is a duplicate: `diff <(git show HEAD:apothecary-express-parent/docker-compose.yml) compose.yml` — but note that `docker-compose.yml` has already changed in the working tree at this point, so compare `compose.yml` against `git show HEAD:apothecary-express-parent/compose.yml` instead. If the two files differ, stop and report it rather than deleting.

- [ ] **Step 3: Validate the compose file**

```bash
cd apothecary-express-parent
docker compose config --quiet && echo "compose file is valid"
docker compose config --services
```
Expected: `compose file is valid`, then the seven service names in this order: `postgresdb`, `eureka-server`, `auth-service`, `medicine-service`, `order-service`, `api-gateway`, `frontend`.

- [ ] **Step 4: Build every image through compose**

```bash
cd apothecary-express-parent
docker compose build
```
Expected: six images built. The backend build stage is shared by five services, so Maven runs once.

- [ ] **Step 5: Confirm the duplicate is gone and no stray compose file remains**

```bash
cd apothecary-express-parent
find . -maxdepth 1 -name '*compose*.yml' -not -path './target/*'
```
Expected: exactly one line, `./docker-compose.yml`.

- [ ] **Step 6: Commit**

```bash
git add apothecary-express-parent/docker-compose.yml \
        apothecary-express-parent/compose.yml
git commit -m "build: replace the duplicate compose files with a single docker-compose.yml"
```

---

### Task 6: Environment variable consolidation

**Files:**
- Modify: `apothecary-express-parent/.env.example`
- Delete: `apothecary-express-parent/.env.docker.example`
- Delete: `apothecary-express-parent/.env.docker`

**Interfaces:**
- Consumes: the variables read by `docker-compose.yml` in Task 5.
- Produces: one template, `.env.example`, documenting every variable Compose interpolates.

- [ ] **Step 1: Verify no credential is lost before deleting `.env.docker`**

```bash
cd apothecary-express-parent
diff <(grep -v '^#' .env | grep -v '^$' | sort) <(grep -v '^#' .env.docker | grep -v '^$' | sort)
```
Expected: the only differences are the placeholder entries that `.env` does not define (`POSTGRES_USER`, `POSTGRES_PASSWORD`, `JWT_SECRET`, `ADMIN_NAME`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`). Every `RAZORPAY_*` value must be identical in both files. If any `RAZORPAY_*` value differs, stop and report it instead of continuing.

- [ ] **Step 2: Write the merged `.env.example`**

Replace `apothecary-express-parent/.env.example` with exactly:

```
# ============================================================
# Apothecary Express – Environment Variables
#
# Compose loads the .env file in this directory automatically, so
#
#   cp .env.example .env
#   # edit .env with your own values
#   docker compose up --build
#
# Never commit .env — it holds real credentials and is git-ignored.
# ============================================================

# ── PostgreSQL ───────────────────────────────────────────────
POSTGRES_USER=postgres
POSTGRES_PASSWORD=change_me_in_production

# ── JWT ──────────────────────────────────────────────────────
# Shared HS256 secret for the Auth Service and the API Gateway —
# both must use the same value. Minimum 32 characters.
JWT_SECRET=change_me_min_32_chars_replace_this_value

# ── Admin seed account ──────────────────────────────────────
# Created automatically by the Auth Service on first startup.
ADMIN_NAME=Apothecary Admin
ADMIN_EMAIL=admin@apothecary.com
ADMIN_PASSWORD=Admin@12345

# ── Razorpay (payment integration) ──────────────────────────
# Leave blank to run without payment; the Order Service still starts
# but payment initiation returns 503.
RAZORPAY_KEY_ID=rzp_test_replace_with_your_key_id
RAZORPAY_KEY_SECRET=replace_with_your_razorpay_test_secret
RAZORPAY_WEBHOOK_SECRET=replace_with_your_razorpay_webhook_secret
```

- [ ] **Step 3: Delete the redundant env files**

```bash
cd apothecary-express-parent
rm .env.docker .env.docker.example
```
`.env` is left untouched — it holds the working Razorpay test credentials and Compose loads it automatically.

- [ ] **Step 4: Verify Compose still resolves every variable**

```bash
cd apothecary-express-parent
docker compose config --quiet && echo "compose file is valid"
docker compose config | grep -E 'RAZORPAY_KEY_ID|JWT_SECRET|POSTGRES_PASSWORD' | sed 's/^ *//'
```
Expected: `compose file is valid`, and the resolved configuration shows the Razorpay key id from `.env` (not the empty default) plus the JWT secret and the Postgres password.

- [ ] **Step 5: Commit**

```bash
git add apothecary-express-parent/.env.example \
        apothecary-express-parent/.env.docker.example \
        apothecary-express-parent/.env.docker
git commit -m "chore(config): consolidate the environment templates into a single .env.example"
```

---

### Task 7: Documentation and end-to-end verification

**Files:**
- Modify: `apothecary-express-parent/README.md`

**Interfaces:**
- Consumes: everything from Tasks 1–6.
- Produces: an updated README and a verified running stack.

- [ ] **Step 1: Update the "Project Structure" section of the README**

Replace the tree in the `## 📁 Project Structure` section of `apothecary-express-parent/README.md` with:

```
apothecary-express-parent/
├── pom.xml
├── Dockerfile                    # one build stage → five runtime targets
├── docker-compose.yml           # the single entry point for the whole stack
├── .dockerignore
├── .env.example
├── config/
│   └── application-common.yml   # shared Eureka / Actuator / JPA configuration
├── docker/
│   ├── init.sql                 # creates auth_db, medicine_db, order_db
│   └── nginx/                   # (see apothecary-frontend/nginx)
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

- [ ] **Step 2: Rewrite the "Getting Started" section of the README**

Replace the content under `## 🚀 Getting Started` (up to the next `---` separator) with:

````markdown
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
| PostgreSQL | `localhost:5432` | 5432 |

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

The shared configuration in `config/application-common.yml` is picked up automatically whether you run from the repository root or from inside a module directory.
````

- [ ] **Step 3: Extend the "Configuration overrides" table**

Add these two rows to the existing table under `### Configuration overrides`:

| `PUBLIC_API_URL` | Frontend (nginx) | `/api` — the same-origin path nginx proxies to the gateway |
| `API_GATEWAY_HOST` / `API_GATEWAY_PORT` | Frontend (nginx) | `api-gateway` / `8080` |

- [ ] **Step 4: Start the whole stack and wait for it to become healthy**

```bash
cd apothecary-express-parent
docker compose down -v --remove-orphans
docker compose up -d --build
docker compose ps
```
Expected: all seven containers report `healthy` (or `running` for `postgresdb`'s healthcheck and `frontend`). The first start takes a few minutes because the images are built.

- [ ] **Step 5: Verify every service answers**

```bash
cd apothecary-express-parent
curl -fsS http://localhost:8761/ > /dev/null && echo "eureka OK"
curl -fsS http://localhost:8081/actuator/health && echo
curl -fsS http://localhost:8082/actuator/health && echo
curl -fsS http://localhost:8083/actuator/health && echo
curl -fsS http://localhost:8080/actuator/health && echo
```
Expected: `eureka OK`, then four `{"status":"UP"}` bodies.

- [ ] **Step 6: Verify the full browser path (Review Focus #5)**

```bash
curl -fsS http://localhost:3000/ | grep -q '<div id="root">' && echo "spa OK"
curl -fsS http://localhost:3000/config.js
curl -fsS http://localhost:3000/api/medicines | head -c 300
```
Expected: `spa OK`; `config.js` containing `window.__APOTHECARY_CONFIG__ = { apiUrl: "/api" };`; and a JSON body from the medicine service. This one request travels browser → nginx → API Gateway → Eureka → Medicine Service, so it proves every hop of the stack.

- [ ] **Step 7: Verify the authenticated path also works through nginx**

```bash
TOKEN=$(curl -fsS -X POST http://localhost:3000/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"admin@apothecary.com","password":"Admin@12345"}' \
  | sed -n 's/.*"token":"\([^"]*\)".*/\1/p')
curl -fsS http://localhost:3000/api/users/me -H "Authorization: Bearer $TOKEN"
```
Expected: the seeded administrator's user details. The seeded credentials are `admin@apothecary.com` / `Admin@12345` unless `.env` overrides them.

- [ ] **Step 8: Tear the stack down cleanly**

```bash
cd apothecary-express-parent
docker compose down -v
docker compose ps
```
Expected: no containers remain.

- [ ] **Step 9: Commit**

```bash
git add apothecary-express-parent/README.md
git commit -m "docs: document the single-command Docker workflow"
```

---

## Self-Review

**1. Spec coverage.** Every section of the spec maps to a task: single compose file → Task 5; one Dockerfile with per-service targets → Task 1; frontend Dockerfile + nginx → Task 4; shared Spring config → Task 2; runtime-overridable frontend URL → Task 3 and Task 4; env consolidation → Task 6; verification checklist → Task 7. The spec's "Open items for the builder" are all resolved here: the `9000`-series ports are kept (Task 5), and the README keeps the manual startup sequence as the non-Docker alternative (Task 7, Step 2).

**2. Step scan.** Every file-creation step carries the exact content to write; every behaviour step carries the exact command and the expected output. No step says "handle errors" or "add validation".

**3. Type consistency.** `resolveApiUrl(runtimeConfig, buildUrl, fallback)` is defined in `src/config.js` (Task 3, Step 3), imported in `src/api.js` (Task 3, Step 5), and exercised by `src/config.test.js` (Task 3, Step 1) — consistent signatures. The window global `window.__APOTHECARY_CONFIG__` is written by `public/config.js` (Task 3, Step 6) and by `05-write-config-js.sh` (Task 4, Step 2) to the same path `/usr/share/nginx/html/config.js`, and read by `src/api.js`. The nginx template variables `${API_GATEWAY_HOST}`, `${API_GATEWAY_PORT}`, `${DNS_RESOLVER}` are exactly those listed in `NGINX_ENVSUBST_FILTER` (Task 4, Step 3) and exactly those set by compose (Task 5, Step 1). The Docker targets `runtime-eureka` / `runtime-gateway` / `runtime-auth` / `runtime-medicine` / `runtime-order` are defined in Task 1 and referenced in Task 5.

**4. Review Focus.** All five failure modes are pinned: #1 → Task 2 Step 7, #2 → Task 2 Step 8, #3 → Task 4 Step 5, #4 → Task 4 Step 6, #5 → Task 3 Step 6 and Task 7 Step 6.

**5. Proportion.** The plan is long because the deliverable *is* configuration: Dockerfiles, nginx, compose and YAML are specified exactly because there is no compiler to pin down their shape. The two genuinely behavioural pieces — the API-URL resolver and the nginx proxy — get real test steps rather than descriptions.
