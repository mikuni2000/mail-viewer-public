import { existsSync } from 'node:fs';
import { defineConfig } from '@playwright/test';

const PREINSTALLED_CHROMIUM = '/opt/ms-playwright/chromium-1255/chrome-linux64/chrome';
const executablePath =
  process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ||
  (existsSync(PREINSTALLED_CHROMIUM) ? PREINSTALLED_CHROMIUM : undefined);

export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  retries: 0,
  reporter: 'list',
  use: {
    baseURL: process.env.PLAYWRIGHT_BASE_URL || 'http://127.0.0.1:18080',
    headless: true,
    launchOptions: executablePath ? { executablePath } : undefined,
  },
});
