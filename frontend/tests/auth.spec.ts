import { expect, test } from '@playwright/test';

const adminUsername = process.env.SOLEDIFY_E2E_AUTH_USER;
const adminPassword = process.env.SOLEDIFY_E2E_AUTH_PASSWORD;

test.describe('Authentication, session restoration, RBAC UI, and responsive layout', () => {
  test('secondary development access token workflow still signs in cleanly', async ({ page }) => {
    const devToken = process.env.WAREHOUSE_E2E_MANAGER_TOKEN;
    test.skip(!devToken, 'Set WAREHOUSE_E2E_MANAGER_TOKEN to verify dev token sign-in.');

    await page.goto('/warehouses');
    await page.getByLabel('Access token').fill(devToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();
    await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();
  });

  test('credential login, session restoration on reload, RBAC admin navigation, mobile 390px layout, and logout', async ({
    page,
  }) => {
    test.skip(!adminUsername || !adminPassword, 'Set SOLEDIFY_E2E_AUTH_USER and SOLEDIFY_E2E_AUTH_PASSWORD.');

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/');
    await expect(page.getByRole('heading', { name: 'Workspace sign in' })).toBeVisible();

    await page.getByLabel('Username or email').fill(adminUsername!);
    await page.getByLabel('Password', { exact: true }).fill(adminPassword!);
    await page.getByRole('button', { name: 'Sign in' }).click();

    await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

    // Reload page -> HttpOnly refresh cookie restores authenticated session silently
    await page.reload();
    await expect(page.getByRole('button', { name: 'Sign out' })).toBeVisible();

    // Permission-aware Admin navigation (if Users & Roles permissions are present)
    const usersNav = page.getByRole('link', { name: 'Users' });
    if ((await usersNav.count()) > 0) {
      await usersNav.click();
      await expect(page.getByRole('heading', { name: 'Users & access' })).toBeVisible();
      expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
    }

    const rolesNav = page.getByRole('link', { name: 'Roles' });
    if ((await rolesNav.count()) > 0) {
      await rolesNav.click();
      await expect(page.getByRole('heading', { name: 'Roles & permissions' })).toBeVisible();
    }

    // Account page shows profile & sign out returns to sign-in screen
    await page.getByRole('link', { name: 'Account', exact: true }).click();
    await expect(page.getByRole('heading', { name: 'Account & Access' })).toBeVisible();

    await page.getByRole('button', { name: 'Sign out' }).click();
    await expect(page.getByRole('heading', { name: 'Workspace sign in' })).toBeVisible();

    // Reload after sign out must stay on Sign In screen
    await page.reload();
    await expect(page.getByRole('heading', { name: 'Workspace sign in' })).toBeVisible();
  });

  test('concurrent tab reloads serialize refresh without false reuse detection and propagate sign-out', async ({
    browser,
  }) => {
    test.skip(!adminUsername || !adminPassword, 'Set SOLEDIFY_E2E_AUTH_USER and SOLEDIFY_E2E_AUTH_PASSWORD.');

    const context = await browser.newContext();
    try {
      const page1 = await context.newPage();
      const page2 = await context.newPage();

      await page1.goto('/');
      await page1.getByLabel('Username or email').fill(adminUsername!);
      await page1.getByLabel('Password', { exact: true }).fill(adminPassword!);
      await page1.getByRole('button', { name: 'Sign in' }).click();
      await expect(page1.getByRole('button', { name: 'Sign out' })).toBeVisible();

      // Second tab shares browser HttpOnly refresh cookie; simultaneous reloads must not trigger reuse revocation
      await page2.goto('/');
      await expect(page2.getByRole('button', { name: 'Sign out' })).toBeVisible();

      await Promise.all([page1.reload(), page2.reload()]);
      await expect(page1.getByRole('button', { name: 'Sign out' })).toBeVisible();
      await expect(page2.getByRole('button', { name: 'Sign out' })).toBeVisible();

      await Promise.all([page1.reload(), page2.reload()]);
      await expect(page1.getByRole('button', { name: 'Sign out' })).toBeVisible();
      await expect(page2.getByRole('button', { name: 'Sign out' })).toBeVisible();

      // Explicit sign-out in one tab propagates immediately across open tabs
      await page1.getByRole('button', { name: 'Sign out' }).click();
      await expect(page1.getByRole('heading', { name: 'Workspace sign in' })).toBeVisible();
      await expect(page2.getByRole('heading', { name: 'Workspace sign in' })).toBeVisible();
    } finally {
      await context.close();
    }
  });
});
