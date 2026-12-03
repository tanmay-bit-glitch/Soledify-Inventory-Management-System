import { expect, test } from '@playwright/test';

test('manager allocates reserved stock and records a partial project dispatch', async ({ page }) => {
  await page.goto('/projects');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('region', { name: 'Project directory' }).getByRole('link', { name: 'Pune rooftop installation' }).click();
  await page.getByRole('link', { name: 'Bill of materials' }).click();
  await page.getByRole('row').filter({ hasText: /DEMO-PV550/ }).getByRole('link', { name: 'Reservations' }).click();
  await page.getByRole('button', { name: 'Reserve stock', exact: true }).click();
  await page.getByRole('button', { name: 'Select Nagpur Field Supply BIN-01' }).click();
  await page.getByLabel('Reservation quantity (each)').fill('4');
  await page.getByRole('button', { name: 'Save reservation' }).click();
  await expect(page.getByRole('row').filter({ hasText: 'Nagpur Field Supply' }).getByText('4 each')).toBeVisible();

  await page.getByRole('link', { name: 'Material allocations' }).click();
  await page.getByRole('button', { name: 'Allocate stock' }).click();
  await page.getByRole('region', { name: 'Unallocated reservations' }).getByRole('row').filter({ hasText: 'Nagpur Field Supply' })
    .getByRole('button', { name: /Select reservation/ }).click();
  await page.getByLabel('Allocation quantity').fill('3');
  await page.getByRole('button', { name: 'Save allocation' }).click();
  const allocation = page.getByRole('region', { name: 'Material allocations' }).getByRole('row').filter({ hasText: 'Nagpur Field Supply' });
  await allocation.getByRole('checkbox', { name: /Select allocation/ }).check();
  await page.getByRole('button', { name: 'Dispatch selected (1)' }).click();
  await page.getByLabel('Dispatch reference').fill('Browser shipment');
  await page.getByRole('spinbutton', { name: /Ship quantity for allocation/ }).fill('2');
  await page.getByRole('button', { name: 'Confirm dispatch' }).click();
  await expect(page.getByRole('heading', { name: /^Dispatch PD-/ })).toBeVisible();
  await expect(page.getByRole('region', { name: 'Dispatched materials' }).getByText('2 each')).toBeVisible();
  await page.getByRole('link', { name: 'Material allocations' }).click();
  await expect(allocation.getByRole('cell', { name: '1 each', exact: true })).toBeVisible();
});
