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
