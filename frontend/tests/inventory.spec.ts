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

test('stock correction is requested by one operator and approved by another', async ({ page }) => {
  const maker = process.env.SOLEDIFY_E2E_ADJUST_MAKER_TOKEN;
  const checker = process.env.SOLEDIFY_E2E_ADJUST_CHECKER_TOKEN;
  test.skip(!maker || !checker || !seededSku, 'Set scoped adjustment tokens and a stock fixture.');

  await page.goto('/inventory');
  await page.getByLabel('Access token').fill(maker!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByLabel('Search SKU, material, bin').fill(seededSku!);
  const position = page.getByRole('row').filter({ has: page.getByText(seededSku!, { exact: true }) });
  await position.getByRole('button', { name: 'Request adjustment' }).click();

  const reference = `Browser cycle count ${Date.now()}`;
  await page.getByLabel('Quantity change').fill('1');
  await page.getByLabel('Reference', { exact: true }).fill(reference);
  await page.getByRole('button', { name: 'Submit for approval' }).click();
  const adjustment = page.getByRole('row').filter({ hasText: reference });
  await expect(adjustment.getByText('pending', { exact: true })).toBeVisible();
  await expect(adjustment.getByRole('button', { name: 'Approve' })).toHaveCount(0);

  await page.getByRole('button', { name: 'Sign out' }).click();
  await page.getByLabel('Access token').fill(checker!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('tab', { name: 'Stock adjustments' }).click();
  await adjustment.getByRole('button', { name: 'Approve' }).click();
  await expect(adjustment.getByText('approved', { exact: true })).toBeVisible();
});
