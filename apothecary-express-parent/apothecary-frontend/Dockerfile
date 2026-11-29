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

# The resolver's unit tests have no dependencies (node:test), so they run in
# well under a second and make the image build a gate on the API-URL logic.
RUN npm test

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

# Restrict nginx's envsubst to the three variables the template actually uses,
# so nginx's own $host / $uri / $request_uri variables are never replaced.
ENV NGINX_ENVSUBST_FILTER="^(API_GATEWAY_HOST|API_GATEWAY_PORT|DNS_RESOLVER)$"

ENV API_GATEWAY_HOST=api-gateway
ENV API_GATEWAY_PORT=8080
ENV PUBLIC_API_URL=/api
ENV DNS_RESOLVER=127.0.0.11

EXPOSE 80
