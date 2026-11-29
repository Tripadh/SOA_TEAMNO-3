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
