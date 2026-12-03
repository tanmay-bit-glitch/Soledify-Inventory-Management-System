import { expect, test } from '@playwright/test';

test('project manager adds a BOM item and views scoped stock and transfer options', async ({ page }) => {
  await page.goto('/projects');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  const directory = page.getByRole('region', { name: 'Project directory' });
  await directory.getByRole('link', { name: 'Pune rooftop installation' }).click();
  await page.getByRole('link', { name: 'Bill of materials' }).click();

  await page.getByText('Import BOM CSV', { exact: true }).click();
  await page.getByLabel('CSV file').setInputFiles({
    name: 'materials.csv',
    mimeType: 'text/csv',
    buffer: Buffer.from('sku,required,warehouse_code,required_by,critical,remarks\nDEMO-INV10,2,,2027-01-20,false,'),
  });
  await page.getByRole('button', { name: 'Import rows' }).click();
  await expect(page.getByText('Imported 1 BOM item.')).toBeVisible();
  await expect(page.getByRole('row').filter({ hasText: 'DEMO-INV10' })).toBeVisible();

  await page.getByRole('button', { name: 'Add material' }).click();
  await page.getByRole('searchbox', { name: 'Search catalog' }).fill('DEMO-CAB6');
  await page.getByRole('button', { name: 'Select DEMO-CAB6' }).click();
  await page.getByLabel('Required quantity').fill('13.25');
  await page.getByRole('combobox', { name: 'Preferred warehouse' }).selectOption({ label: 'DEMO-PNQ · Pune Solar Depot' });
  await page.getByRole('button', { name: 'Save material' }).click();
  const added = page.getByRole('row').filter({ hasText: 'DEMO-CAB6' });
  await expect(added.getByText('13.25 m')).toBeVisible();
  await added.getByRole('button', { name: 'View stock' }).click();
  await expect(page.getByRole('region', { name: 'Stock by warehouse' })).toBeVisible();
  await page.getByRole('link', { name: 'Request stock transfer' }).click();
  await expect(page.getByRole('heading', { name: 'New transfer' })).toBeVisible();
  await expect(page.getByRole('combobox', { name: 'Destination warehouse' }).locator('option:checked')).toHaveText(/Pune Solar Depot/);
  await expect(page.getByLabel('Transfer reason')).toHaveValue(/DEMO-CAB6/);
});
