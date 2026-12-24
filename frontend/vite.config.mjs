import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 3000,
    strictPort: true,
    // The backend serves everything under /api; in production nginx does this proxying.
    proxy: {
      '/api': 'http://localhost:8080',
    },
  },
  build: {
    // Kept as build/ so the Dockerfile and .gitignore need no change.
    outDir: 'build',
  },
  test: {
    environment: 'node',
    globals: true,
    include: ['src/**/*.test.{ts,tsx}'],
  },
});
