import { defineConfig } from '@playwright/test';

const launchOptions = process.env.RELIEFLINK_CHROME_PATH
  ? { executablePath: process.env.RELIEFLINK_CHROME_PATH }
  : {};

export default defineConfig({
  testDir: './e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60000,
  reporter: 'list',
  use: {
    baseURL: process.env.RELIEFLINK_BASE_URL || 'http://localhost:5174',
    headless: true,
    ignoreHTTPSErrors: true,
    launchOptions,
  },
});
