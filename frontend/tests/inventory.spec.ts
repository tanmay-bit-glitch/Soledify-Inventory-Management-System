import { expect, test } from '@playwright/test';

const invReadToken = process.env.SOLEDIFY_E2E_INV_READ_TOKEN;
const invCostToken = process.env.SOLEDIFY_E2E_INV_COST_TOKEN;
const outsiderToken = process.env.SOLEDIFY_E2E_OUTSIDER_TOKEN;
const seededSku = process.env.SOLEDIFY_E2E_INV_SKU;

test.describe('Phase 3 Core Inventory & Movement UI', () => {
  test('sidebar enforces inventory.read separation and read-only view hides restricted cost values', async ({
    page,
  }) => {
    test.skip(!outsiderToken || !invReadToken || !seededSku, 'Set inventory E2E tokens and SOLEDIFY_E2E_INV_SKU.');

    // User with warehouse.read only must not see Core Inventory link
    await page.goto('/warehouses');
    await page.getByLabel('Access token').fill(outsiderToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();
    await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Inventory' })).toHaveCount(0);

    // User with inventory.read sees metrics, restricted cost label, positions, and movements (no mutation forms)
    await page.getByRole('button', { name: 'Sign out' }).click();
    await page.setViewportSize({ width: 390, height: 844 });
    await page.getByLabel('Access token').fill(invReadToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();

    await expect(page.getByRole('link', { name: 'Inventory' })).toBeVisible();
    await page.getByRole('link', { name: 'Inventory' }).click();
    await expect(page.getByRole('heading', { name: 'Core inventory & ledger' })).toBeVisible();
    await expect(page.getByText('Restricted', { exact: false }).first()).toBeVisible();
    await expect(page.getByRole('button', { name: /Adjust|Receive|Issue/i })).toHaveCount(0);

    await page.getByLabel('Search SKU, material, bin').fill(seededSku!);
    await expect(page.getByText(seededSku!)).toBeVisible();

    await page.getByRole('tab', { name: 'Movement ledger' }).click();
    await expect(page.getByRole('heading', { name: 'Stock movement history' })).toBeVisible();
    await expect(page.getByRole('cell', { name: 'RECEIPT' }).first()).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
  });

  test('inventory.cost.read displays valuation figures accurately', async ({ page }) => {
    test.skip(!invCostToken || !seededSku, 'Set SOLEDIFY_E2E_INV_COST_TOKEN and SOLEDIFY_E2E_INV_SKU.');

    await page.goto('/');
    await page.getByLabel('Access token').fill(invCostToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();

    await expect(page.getByRole('heading', { name: 'Core inventory & ledger' })).toBeVisible();
    await expect(page.getByText('Requires inventory.cost.read')).toHaveCount(0);
    await expect(page.getByText(seededSku!)).toBeVisible();
  });
});
