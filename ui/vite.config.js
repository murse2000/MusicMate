import { readFileSync } from 'node:fs';
import { defineConfig } from 'vite';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig({
  base: './',
  plugins: [tailwindcss(), {
    name: 'liquid-glass-license',
    generateBundle() {
      const license = new URL('./src/vendor/liquid-glass/LICENSE', import.meta.url);
      this.emitFile({ type: 'asset', fileName: 'assets/licenses/liquid-glass.txt', source: readFileSync(license) });
    },
  }],
  esbuild: { jsx: 'automatic' },
  build: { target: 'chrome100' },
});
