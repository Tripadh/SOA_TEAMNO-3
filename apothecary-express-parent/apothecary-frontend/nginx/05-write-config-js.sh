#!/bin/sh
# Writes the runtime API configuration consumed by the SPA (src/config.js).
# Runs on every container start, so PUBLIC_API_URL can be changed without
# rebuilding the image.
set -eu

PUBLIC_API_URL="${PUBLIC_API_URL:-/api}"

cat > /usr/share/nginx/html/config.js <<EOF
window.__APOTHECARY_CONFIG__ = { apiUrl: "${PUBLIC_API_URL}" };
EOF
