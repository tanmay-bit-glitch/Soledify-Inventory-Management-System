import { expect, test } from '@playwright/test';

test('manager reserves stock from a BOM item, adjusts it and releases it', async ({ page }) => {
  await page.goto('/projects');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('region', { name: 'Project directory' }).getByRole('link', { name: 'Pune rooftop installation' }).click();
  await page.getByRole('link', { name: 'Bill of materials' }).click();
  const material = page.getByRole('row').filter({ hasText: /DEMO-PV550/ });
  await material.getByRole('link', { name: 'Reservations' }).click();
  await page.getByRole('button', { name: 'Reserve stock', exact: true }).click();
  await page.getByRole('button', { name: 'Select Pune Solar Depot BIN-01' }).click();
  await page.getByLabel('Reservation quantity (each)').fill('3');
  await page.getByRole('button', { name: 'Save reservation' }).click();
  const reserved = page.getByRole('region', { name: 'Stock reservations' }).getByRole('row')
    .filter({ hasText: 'DEMO-PV550' }).filter({ hasText: 'Pune Solar Depot' });
  await expect(reserved.getByText('3 each')).toBeVisible();
  await reserved.getByRole('button', { name: 'Edit' }).click();
  await page.getByLabel('Reservation quantity (each)').fill('4');
  await page.getByRole('button', { name: 'Save reservation' }).click();
  await expect(reserved.getByText('4 each')).toBeVisible();
  page.once('dialog', (dialog) => dialog.accept());
  await reserved.getByRole('button', { name: 'Release' }).click();
  await expect(reserved.getByText('Released', { exact: true })).toBeVisible();
  await reserved.getByRole('button', { name: 'History' }).click();
  await expect(page.getByRole('region', { name: 'Reservation history' }).getByText('RELEASED')).toBeVisible();
});
