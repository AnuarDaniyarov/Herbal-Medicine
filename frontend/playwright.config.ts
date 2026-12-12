import { defineConfig, devices } from '@playwright/test';

/**
 * End-to-end scenarios (spec item E4) against a running stack: `docker compose up
 * --build --wait`, with BOOTSTRAP_ADMIN_EMAIL and BOOTSTRAP_ADMIN_PASSWORD set so the
 * expert scenario has a reviewer. The same values go to E2E_ADMIN_EMAIL and
 * E2E_ADMIN_PASSWORD. The web container serves the app and proxies /api.
 *
 *   npx playwright test
 */
export default defineConfig({
  testDir: './e2e',
  testMatch: '**/*.e2e.ts',
  // The scenarios share one database; one worker keeps them from racing.
  workers: 1,
  fullyParallel: false,
  forbidOnly: !!process.env['CI'],
  retries: 0,
  timeout: 60_000,
  // 'github' turns each failure into a check-run annotation, readable without a
  // GitHub login, unlike the job log.
  reporter: process.env['CI'] ? [['list'], ['github'], ['html', { open: 'never' }]] : 'list',
  use: {
    baseURL: process.env['E2E_BASE_URL'] ?? 'http://127.0.0.1:4200',
    trace: 'retain-on-failure',
    locale: 'ru-RU',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
});
