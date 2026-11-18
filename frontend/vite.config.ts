import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The production build goes straight into the Spring Boot app so one server serves everything.
export default defineConfig({
  plugins: [react()],
  build: {
    outDir: '../backend/src/main/resources/static',
    emptyOutDir: true,
    chunkSizeWarningLimit: 900,
  },
  server: {
    port: 5173,
    proxy: { '/api': process.env.DOWNSTOCKS_API ?? 'http://localhost:8090' },
  },
});
