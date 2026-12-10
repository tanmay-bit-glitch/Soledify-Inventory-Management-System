import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

const apiProxy = {
  '/api': process.env.SOLEDIFY_API_ORIGIN ?? 'http://127.0.0.1:8080',
};

export default defineConfig({
  plugins: [react(), tailwindcss()],
  optimizeDeps: { include: ['pdfmake/build/pdfmake', 'pdfmake/build/vfs_fonts'] },
  server: {
    host: '127.0.0.1',
    strictPort: true,
    proxy: apiProxy,
  },
  preview: {
    host: '127.0.0.1',
    port: 5173,
    strictPort: true,
    proxy: apiProxy,
  },
});
