// Runtime API configuration.
//
// In development the Vite dev server serves this file from `public/`, and the
// API Gateway runs on a different port, so the absolute URL is used here.
// In the container this file is overwritten at start-up by
// nginx/05-write-config-js.sh with the same-origin '/api' path, which the
// nginx container proxies to the API Gateway.
window.__APOTHECARY_CONFIG__ = { apiUrl: 'http://localhost:8080/api' };
