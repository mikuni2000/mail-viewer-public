import { expect, test } from '@playwright/test';

test.describe('Mail Viewer smoke tests (unauthenticated in-memory mode)', () => {
  test('renders PC login screen at / without console or page errors', async ({ page }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
    page.on('console', (msg) => {
      if (msg.type() === 'error') errors.push(`console.error: ${msg.text()}`);
    });

    const statusResponsePromise = page.waitForResponse(
      (res) => res.url().endsWith('/api/status') && res.request().method() === 'GET'
    );

    await page.goto('/');
    const statusResponse = await statusResponsePromise;
    expect(statusResponse.status()).toBe(200);
    const statusJson = await statusResponse.json();
    expect(statusJson.loggedIn).toBe(false);

    await expect(page.getByRole('heading', { name: /Mail Viewer/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /ログイン/ })).toBeVisible();
    expect(errors).toEqual([]);
  });

  test('renders mobile login screen at /mobile/ without console or page errors', async ({
    page,
  }) => {
    const errors: string[] = [];
    page.on('pageerror', (err) => errors.push(`pageerror: ${err.message}`));
    page.on('console', (msg) => {
      if (msg.type() === 'error') errors.push(`console.error: ${msg.text()}`);
    });

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/mobile/');

    await expect(page.locator('.mobile-header')).toBeVisible();
    await expect(page.getByRole('button', { name: /ログイン/ })).toBeVisible();
    expect(errors).toEqual([]);
  });

  test('enforces Spring Security Deny-by-Default on protected APIs while exposing health', async ({
    request,
  }) => {
    const healthRes = await request.get('/actuator/health');
    expect(healthRes.status()).toBe(200);

    for (const protectedPath of ['/api/folders', '/api/debug/info', '/api/sort-rules']) {
      const res = await request.get(protectedPath);
      expect(res.status(), `${protectedPath} should require authentication`).toBe(401);
    }
  });
});
