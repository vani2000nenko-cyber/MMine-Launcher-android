import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import { resolve } from 'node:path';

// Android build: relative asset paths so the bundle works from
// app/src/main/assets/mmine/ inside the APK (WebViewAssetLoader).
// Two entries: the launcher (index.html) and the touch-controls preview
// (controls.html, `npm run dev:controls`).
export default defineConfig({
  base: './',
  plugins: [react()],
  build: {
    outDir: 'dist',
    rollupOptions: {
      input: {
        main: resolve(process.cwd(), 'index.html'),
        controls: resolve(process.cwd(), 'controls.html'),
      },
    },
  },
  server: { host: '0.0.0.0', allowedHosts: ['.e2b.app'] },
});
