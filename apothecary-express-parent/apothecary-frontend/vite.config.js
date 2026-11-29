import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    // Dev mirrors production: the SPA calls the same-origin '/api' and Vite
    // forwards it to the API Gateway on port 8080. The browser therefore
    // stays on a single origin in dev too, so no CORS preflight is involved
    // and the same code path is exercised as in the container.
    proxy: {
      '/api': {
        target: 'http://localhost:8080',
        changeOrigin: true,
      },
    },
  },
})
