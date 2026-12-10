import { defineConfig } from '@playwright/test';

export default defineConfig({
  testDir: './tests',
  use: {
    baseURL: process.env.WAREHOUSE_WEB_ORIGIN ?? 'http://127.0.0.1:5173',
    browserName: 'chromium',
    screenshot: 'only-on-failure',
    launchOptions: {
      executablePath: process.env.PLAYWRIGHT_EXECUTABLE_PATH,
      args: (process.env.PLAYWRIGHT_EXECUTABLE_PATH || process.env.PLAYWRIGHT_CHANNEL)
        ? ['--disable-gpu', '--disable-dev-shm-usage']
        : undefined,
    },
    channel: process.env.PLAYWRIGHT_CHANNEL,
  },
});
