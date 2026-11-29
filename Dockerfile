# syntax=docker/dockerfile:1
# Root Dockerfile for Apothecary Express
# Supports building from the repository root for automated CI/CD & Cloud platforms (Render, Railway, etc.)

# ── Stage 1: Build all Maven modules ─────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /build

COPY apothecary-express-parent/pom.xml ./
COPY apothecary-express-parent/apothecary-eureka-server/pom.xml   apothecary-eureka-server/
COPY apothecary-express-parent/apothecary-api-gateway/pom.xml     apothecary-api-gateway/
COPY apothecary-express-parent/apothecary-auth-service/pom.xml    apothecary-auth-service/
COPY apothecary-express-parent/apothecary-medicine-service/pom.xml apothecary-medicine-service/
COPY apothecary-express-parent/apothecary-order-service/pom.xml   apothecary-order-service/

RUN mvn -B dependency:go-offline -q --no-transfer-progress || true

COPY apothecary-express-parent/apothecary-eureka-server/src   apothecary-eureka-server/src
COPY apothecary-express-parent/apothecary-api-gateway/src     apothecary-api-gateway/src
COPY apothecary-express-parent/apothecary-auth-service/src    apothecary-auth-service/src
COPY apothecary-express-parent/apothecary-medicine-service/src apothecary-medicine-service/src
COPY apothecary-express-parent/apothecary-order-service/src   apothecary-order-service/src

RUN mvn -B package -DskipTests --no-transfer-progress

# ── Stage 2: Shared runtime base ─────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime-base
RUN apk add --no-cache curl wget \
 && addgroup -S apothecary \
 && adduser -S apothecary -G apothecary
WORKDIR /app
USER apothecary

# ── Microservice runtime targets ─────────────────────────────────────────────
FROM runtime-base AS runtime-eureka
COPY --from=build /build/apothecary-eureka-server/target/*.jar app.jar
EXPOSE 8761
ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8761} -jar app.jar"]

FROM runtime-base AS runtime-auth
COPY --from=build /build/apothecary-auth-service/target/*.jar app.jar
EXPOSE 8081
ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8081} -jar app.jar"]

FROM runtime-base AS runtime-medicine
COPY --from=build /build/apothecary-medicine-service/target/*.jar app.jar
EXPOSE 8082
ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8082} -jar app.jar"]

FROM runtime-base AS runtime-order
COPY --from=build /build/apothecary-order-service/target/*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8083} -jar app.jar"]

# Default target: API Gateway (public entrypoint for web hosting)
FROM runtime-base AS runtime-gateway
COPY --from=build /build/apothecary-api-gateway/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -Dserver.port=${PORT:-8080} -jar app.jar"]
