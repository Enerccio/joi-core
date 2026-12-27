// The page a server takes photos with (photo.html): apart from the page of the phone apps, which have no use for it.
import {defineConfig} from 'vite';

export default defineConfig({
  base: './',
  build: {outDir: 'dist-photo', rollupOptions: {input: 'photo.html'}}
});
