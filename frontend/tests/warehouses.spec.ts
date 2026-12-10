import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { expect, test, type Page } from '@playwright/test';

async function signIn(page: Page, token: string) {
  await page.goto('/warehouses');
  await page.getByLabel('Access token').fill(token);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();
}

test('manager creates, edits and deactivates a warehouse with a storage zone', async ({ page }) => {
  const code = 'E2E-' + randomUUID().slice(0, 8).toUpperCase();
  await signIn(page, process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('link', { name: 'Add warehouse' }).click();
  await page.getByLabel('Warehouse code').fill(code);
  await page.getByLabel('Warehouse name').fill('Browser Test Solar Depot');
  await page.getByLabel('Street address').fill('Example Industrial Park');
  await page.getByRole('textbox', { name: 'City', exact: true }).fill('Pune');
  await page.getByLabel('State or region').fill('Maharashtra');
  await page.getByLabel('Postal code').fill('411010');
  await page.getByLabel('Country').fill('India');
  await page.getByLabel('Measurement unit').selectOption('PALLET_POSITIONS');
  await page.getByLabel('Total capacity').fill('80');
  await page.getByLabel('Capacity in use').fill('20');
  await page.getByRole('button', { name: 'Create warehouse' }).click();
  await expect(page.getByRole('heading', { name: 'Browser Test Solar Depot' })).toBeVisible();
  await expect(page.getByText('25%', { exact: true })).toBeVisible();

  await page.getByRole('link', { name: 'Edit warehouse' }).click();
  await page.getByLabel('Capacity in use').fill('40');
  await page.getByRole('button', { name: 'Save changes' }).click();
  await expect(page.getByText('50%', { exact: true })).toBeVisible();

  await page.getByRole('button', { name: 'Storage locations' }).click();
  await page.getByRole('button', { name: 'Add location' }).click();
  await page.getByLabel('Location code').fill('ZONE-1');
  await page.getByLabel('Location name').fill('Solar modules');
  await page.getByRole('button', { name: 'Save location' }).click();
  await expect(page.getByRole('cell', { name: /Solar modules/ })).toBeVisible();
  await expect(page.getByText('Storage location created.', { exact: true })).toBeVisible();

  page.once('dialog', (dialog) => dialog.accept());
  await page.getByRole('button', { name: 'Deactivate' }).click();
  await expect(page.getByText('Inactive', { exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Add location' })).toHaveCount(0);
  await page.getByRole('button', { name: 'Activity history' }).click();
  await expect(page.getByRole('cell', { name: 'Deactivated ' + code + '.' })).toBeVisible();
});

test('reader filters and exports real inventory on a mobile viewport', async ({ page }) => {
  await page.setViewportSize({ width: 390, height: 844 });
  await signIn(page, process.env.WAREHOUSE_E2E_READER_TOKEN!);
  await expect(page.getByText('Restricted', { exact: true })).toBeVisible();
  await expect(page.getByText('Requires inventory.cost.read', { exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Add warehouse' })).toHaveCount(0);
  await page.getByRole('searchbox', { name: 'Search warehouses' }).fill('DEMO-PNQ');
  await page.getByRole('link', { name: 'Pune Solar Depot' }).click();
  await expect(page.getByRole('link', { name: 'Edit warehouse' })).toHaveCount(0);
  await page.getByRole('searchbox', { name: 'Search materials or SKUs' }).fill('DEMO-INV10');
  await expect(page.getByRole('cell', { name: /10 kW string inverter/ })).toBeVisible();
  await expect(page.getByRole('cell', { name: /PV module/ })).toHaveCount(0);
  const downloadReady = page.waitForEvent('download');
  await page.getByRole('button', { name: 'Export CSV' }).click();
  const download = await downloadReady;
  expect(download.suggestedFilename()).toBe('DEMO-PNQ-inventory.csv');
  const csv = await readFile(await download.path(), 'utf8');
  expect(csv).toContain('DEMO-INV10');
  expect(csv).not.toContain('DEMO-PV550');
  expect(csv).not.toContain('Inventory value');
  await page.getByRole('button', { name: 'Stock movements' }).click();
  await expect(page.getByRole('heading', { name: 'Stock movement history' })).toBeVisible();
  expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);
});

test('reader with inventory.cost.read views warehouse inventory valuation', async ({ page }) => {
  const costToken = process.env.WAREHOUSE_E2E_COST_READER_TOKEN;
  test.skip(!costToken, 'Set WAREHOUSE_E2E_COST_READER_TOKEN.');
  await signIn(page, costToken!);
  await expect(page.getByText('Requires inventory.cost.read')).toHaveCount(0);
  await expect(page.getByText(/₹/)).toBeVisible();
});
