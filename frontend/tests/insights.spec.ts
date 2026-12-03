import { expect, test } from '@playwright/test';

test('shows an explainable demand estimate and separates stock from incoming', async ({ page }) => {
  await page.goto('/insights');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await expect(page.getByRole('heading', { name: 'Forecasting and insights' })).toBeVisible();
  await page.getByRole('searchbox', { name: 'Search forecast materials' }).fill('DEMO-PV550-ALT');
  const row = page.getByRole('region', { name: 'Demand forecasts' }).getByRole('row').filter({ hasText: 'DEMO-PV550-ALT' });
  await expect(row.getByText('10.5 each')).toBeVisible();
  await expect(row.getByText('Moderate')).toBeVisible();
  await page.getByRole('combobox', { name: 'Forecast horizon' }).selectOption('56');
  await expect(row.getByRole('cell', { name: '21 each Moderate', exact: true })).toBeVisible();
  await row.getByRole('button', { name: 'View forecast for DEMO-PV550-ALT at DEMO-NSK' }).click();
  await expect(page.getByText('21 days · Supplier planning record')).toBeVisible();
  await expect(page.getByRole('columnheader', { name: 'Confirmed stock' })).toBeVisible();
  await expect(page.getByRole('columnheader', { name: 'Forecast incoming' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Project material risk' })).toBeVisible();
  await page.getByRole('checkbox', { name: 'Delay risk only' }).check();
  await expect(page.getByRole('searchbox', { name: 'Search forecast materials' })).toHaveValue('DEMO-PV550-ALT');
});
