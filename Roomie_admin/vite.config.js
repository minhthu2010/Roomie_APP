import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// Web admin chạy ở /admin (backend Express phục vụ bản build trong dist/).
// Khi dev (npm run dev): gọi API qua proxy tới backend ở cổng 3000.
export default defineConfig({
  base: '/admin/',
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:3000',
      '/uploads': 'http://localhost:3000',
    },
  },
});
