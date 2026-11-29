// Runtime API configuration.
//
// The path is same-origin ('/api') in both development and production.
// In development the Vite dev server proxies it to the API Gateway on port
// 8080 (see vite.config.js); in the container nginx proxies it to the API
// Gateway (see nginx/default.conf.template). The container overwrites this
// file at start-up with the value of PUBLIC_API_URL.
window.__APOTHECARY_CONFIG__ = { apiUrl: '/api' };
