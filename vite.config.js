import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import fs from 'node:fs';
import path from 'node:path';

// Уникальный номер каждой сборки: по нему телефоны понимают, что вышло обновление
const BUILD_ID = new Date().toISOString().replace(/[-:T]/g, '').slice(0, 12);
const pkg = JSON.parse(fs.readFileSync('./package.json', 'utf8'));
const VERSION = `${pkg.version}+${BUILD_ID}`;

function stampServiceWorker() {
  let outDir;
  return {
    name: 'stamp-sw',
    apply: 'build',
    configResolved(c) { outDir = c.build.outDir; },
    closeBundle() {
      const sw = path.join(outDir, 'sw.js');
      fs.writeFileSync(sw, fs.readFileSync(sw, 'utf8').replaceAll('__BUILD_ID__', VERSION));
      fs.writeFileSync(path.join(outDir, 'version.json'), JSON.stringify({ version: VERSION }));
    },
  };
}

export default defineConfig({
  // На GitHub Pages сайт живёт в подпапке /<репозиторий>/ — её задаёт VITE_BASE
  base: process.env.VITE_BASE || '/',
  plugins: [react(), stampServiceWorker()],
  define: { __APP_VERSION__: JSON.stringify(VERSION) },
});
