import { expect, test } from '@playwright/test';

test('manager compares a matching SKU and records an engineering approval', async ({ page }) => {
  await page.goto('/projects');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('region', { name: 'Project directory' }).getByRole('link', { name: 'Pune rooftop installation' }).click();
  await page.getByRole('link', { name: 'Bill of materials' }).click();
  await page.getByRole('row').filter({ hasText: /DEMO-PV550/ }).getByRole('link', { name: 'Recommendations' }).click();
  const match = page.getByRole('region', { name: 'Catalog matches' }).getByRole('row').filter({ hasText: 'DEMO-PV550-ALT' });
  await expect(match.getByText('Engineering approval required')).toBeVisible();
  await expect(match.getByText('INR -200')).toBeVisible();
  await match.getByRole('button', { name: 'Compare' }).click();
  await expect(page.getByRole('region', { name: 'Alternative stock' }).getByText(/DEMO-NSK/)).toBeVisible();
  await expect(page.getByRole('region', { name: 'Specification comparison' }).getByRole('cell', { name: 'Connector', exact: true })).toBeVisible();
  await match.getByRole('button', { name: 'Request review' }).click();
  await page.getByRole('combobox', { name: 'Decision' }).selectOption('APPROVE');
  await page.getByLabel('Review note').fill('Verified the sample electrical and mechanical profile.');
  await page.getByRole('button', { name: 'Save decision' }).click();
  await expect(page.getByRole('region', { name: 'Engineering reviews' }).getByRole('cell', { name: 'Approved' })).toBeVisible();
});
