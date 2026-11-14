import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig({
  plugins: [vue()],
  server: {
    port: 5173,
    proxy: {
      '/api/v1/chat/ws': { target: process.env.VITE_API_PROXY || 'http://localhost:8080', ws: true },
      '/api': process.env.VITE_API_PROXY || 'http://localhost:8080',
      '/actuator': process.env.VITE_API_PROXY || 'http://localhost:8080',
    },
  },
})
