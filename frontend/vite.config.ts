import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// The browser only talks to this server, which forwards /api to the backend. So no CORS is needed,
// and the refresh cookie stays same-origin.
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, strictPort: true, proxy: { '/api': 'http://localhost:8080' } },
})
