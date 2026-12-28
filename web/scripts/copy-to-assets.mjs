// Copies the built web bundle into the Android assets folder.
// Usage: npm run build:android  (vite build + this script)
import { cpSync, existsSync, mkdirSync, rmSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const dist = resolve(here, '..', 'dist');
const assets = resolve(here, '..', '..', 'app', 'src', 'main', 'assets', 'mmine');

if (!existsSync(dist)) {
  console.error('dist/ not found — run `npm run build` first.');
  process.exit(1);
}
mkdirSync(assets, { recursive: true });
// Keep the placeholder README in assets/mmine/ out of the APK bundle.
rmSync(resolve(assets, 'README.md'), { force: true });
cpSync(dist, assets, { recursive: true });
console.log(`Copied ${dist} -> ${assets}`);
