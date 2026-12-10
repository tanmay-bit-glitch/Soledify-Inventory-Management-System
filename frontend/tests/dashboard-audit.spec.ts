import { expect, test } from '@playwright/test';

test.describe('Unified Dashboard and V15 Audit Logs', () => {
  test('dashboard shows scoped KPIs with cost redacted when inventory.cost.read is absent', async ({ page }) => {
    await page.goto('/');
    await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
    await page.getByRole('button', { name: 'Open workspace' }).click();
    await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();

    await page.getByRole('link', { name: 'Dashboard' }).click();
    await expect(page.getByRole('heading', { name: 'Unified Operations Dashboard' })).toBeVisible();
    await expect(page.getByText('Requires inventory.cost.read')).toBeVisible();
    await expect(page.getByText('Recent Authoritative Stock Movements')).toBeVisible();
  });

  test('dashboard reveals inventory valuation when inventory.cost.read is granted', async ({ page }) => {
    await page.goto('/');
    await page.getByLabel('Access token').fill(process.env.SOLEDIFY_E2E_INV_COST_TOKEN!);
    await page.getByRole('button', { name: 'Open workspace' }).click();

    await page.getByRole('link', { name: 'Dashboard' }).click();
    await expect(page.getByRole('heading', { name: 'Unified Operations Dashboard' })).toBeVisible();
    await expect(page.getByText('Requires inventory.cost.read')).toHaveCount(0);
    await expect(page.getByText('Inventory Valuation')).toBeVisible();
  });

  test('super admin can inspect persisted V15 audit logs after local sign-in', async ({ page }) => {
    await page.goto('/');
    await page.getByLabel('Username or email').fill(process.env.SOLEDIFY_E2E_AUTH_USER!);
    await page.getByLabel('Password').fill(process.env.SOLEDIFY_E2E_AUTH_PASSWORD!);
    await page.getByRole('button', { name: 'Sign in' }).click();
    await expect(page.getByRole('link', { name: 'Audit Logs' })).toBeVisible();

    await page.getByRole('link', { name: 'Audit Logs' }).click();
    await expect(page.getByRole('heading', { name: 'Security & Business Audit Log' })).toBeVisible();
    await expect(page.getByText('LOGIN_SUCCESS').first()).toBeVisible();
  });
});
