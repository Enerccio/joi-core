import {defineConfig} from 'vite';

// built into dist/, which an app takes into its bundle
export default defineConfig({
  base: './',
  build: {outDir: 'dist', emptyOutDir: true, chunkSizeWarningLimit: 2000}
});
