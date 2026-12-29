import { existsSync } from 'node:fs';
import { defineConfig } from '@playwright/test';

const PREINSTALLED_CHROMIUM = '/opt/ms-playwright/chromium-1255/chrome-linux64/chrome';
const executablePath =
  process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ||
  (existsSync(PREINSTALLED_CHROMIUM) ? PREINSTALLED_CHROMIUM : undefined);

const externalBaseUrl = process.env.PLAYWRIGHT_BASE_URL;

export default defineConfig({
  testDir: './e2e',
  timeout: 30_000,
  retries: 0,
  forbidOnly: Boolean(process.env.CI),
  reporter: 'list',
  use: {
    baseURL: externalBaseUrl || 'http://127.0.0.1:18080',
    headless: true,
    trace: 'retain-on-failure',
    launchOptions: executablePath ? { executablePath } : undefined,
  },
  // PLAYWRIGHT_BASE_URL の指定がなければ、ビルド済みの JAR をインメモリ構成で起動する
  webServer: externalBaseUrl
    ? undefined
    : {
        command: 'java -jar ../build/libs/mail-viewer-0.0.1-SNAPSHOT.jar',
        // WSL のミラーモードでは閉じたポートへの接続が待ち続けるため、URL ではなく起動ログで判定する
        wait: { stdout: /Started MailApplication/ },
        env: {
          SERVER_PORT: '18080',
          SESSION_STORE_TYPE: 'none',
          CACHE_TYPE: 'in-memory',
          LOG_FILE: '../build/e2e.log',
        },
      },
});
