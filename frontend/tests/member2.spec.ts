import { randomUUID } from 'node:crypto';
import { expect, test, type Page } from '@playwright/test';

async function signIn(page: Page) {
  await page.goto('/');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();
}

test('navigates and interacts with all Member 2 modules', async ({ page }) => {
  await signIn(page);

  // Purchase Orders: inspect list, view detail modal, and create a draft PO
  await page.getByRole('link', { name: 'Purchase Orders' }).click();
  await expect(page.getByRole('heading', { name: 'Purchase Orders' })).toBeVisible();
  await expect(page.getByText('SunPeak Solar Supply Pvt Ltd').first()).toBeVisible();
  await page.getByRole('button', { name: /^PO-/ }).first().click();
  await expect(page.getByRole('dialog')).toBeVisible();
  await page.getByRole('button', { name: 'Close details' }).click();

  await page.getByRole('button', { name: 'New Purchase Order' }).click();
  const poDialog = page.getByRole('dialog');
  await poDialog.getByLabel('Supplier').selectOption({ index: 1 });
  await poDialog.getByLabel('Product variant').selectOption({ index: 1 });
  await poDialog.getByLabel('Quantity').fill('2');
  await poDialog.getByLabel('Unit price (₹)').fill('500');
  await poDialog.getByRole('button', { name: 'Create Draft' }).click();
  await expect(page.getByText('Purchase order created successfully.')).toBeVisible();

  // Goods Receipts
  await page.getByRole('link', { name: 'Goods Receipts' }).click();
  await expect(page.getByRole('heading', { name: 'Goods Receipt Notes (GRN)' })).toBeVisible();
  await expect(page.getByText('GRN-DEMO-001')).toBeVisible();

  // Customers: verify list and create new customer
  const uid = randomUUID().slice(0, 6).toUpperCase();
  await page.getByRole('link', { name: 'Customers' }).click();
  await expect(page.getByRole('heading', { name: 'Customers' })).toBeVisible();
  await expect(page.getByText('Example Solar Cooperative')).toBeVisible();
  await page.getByRole('button', { name: 'Add customer' }).click();
  const custDialog = page.getByRole('dialog');
  await custDialog.getByLabel('Company name').fill(`E2E Solar Buyer ${uid}`);
  await custDialog.getByLabel('Contact person').fill('Kiran Deshpande');
  await custDialog.getByLabel('Email').fill(`e2e-${uid.toLowerCase()}@example.org`);
  await custDialog.getByLabel('Phone').fill('+91 98220 55443');
  await custDialog.getByLabel('Street address').fill('45 Solar Park Road');
  await custDialog.getByRole('button', { name: 'Save customer' }).click();
  await expect(page.getByText('Customer added successfully.')).toBeVisible();
  await expect(page.getByText(`E2E Solar Buyer ${uid}`)).toBeVisible();

  // Quotations & Sales Orders
  await page.getByRole('link', { name: 'Quotations' }).click();
  await expect(page.getByRole('heading', { name: 'Quotations' })).toBeVisible();
  await expect(page.getByText('QT-DEMO-001')).toBeVisible();

  await page.getByRole('link', { name: 'Sales Orders' }).click();
  await expect(page.getByRole('heading', { name: 'Sales Orders' })).toBeVisible();
  await expect(page.getByText('SO-DEMO-001')).toBeVisible();

  // Analytics, Performance & Slow/Dead Stock (manager dev token has no inventory.cost.read -> DEC-10 restricted)
  await page.getByRole('link', { name: 'Sales & Inventory' }).click();
  await expect(page.getByRole('heading', { name: 'Sales & Inventory Analytics' })).toBeVisible();
  await expect(page.getByText('Inventory Value by Category')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Daily sales order value' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Sales Orders by Status' })).toBeVisible();
  await expect(page.getByText('Restricted').first()).toBeVisible();

  await page.getByRole('link', { name: 'Performance' }).click();
  await expect(page.getByRole('heading', { name: 'Supplier & Employee Performance' })).toBeVisible();
  await expect(page.getByText('SunPeak Solar Supply Pvt Ltd').first()).toBeVisible();
  await page.getByRole('tab', { name: 'Employee Performance' }).click();
  await expect(page.getByRole('heading', { name: 'Top employee scores' })).toBeVisible();
  await expect(page.getByRole('table').getByText('Arjun Rao', { exact: true })).toBeVisible();

  await page.getByRole('link', { name: 'Slow/Dead Stock' }).click();
  await expect(page.getByRole('heading', { name: 'Slow & Dead Stock Reports' })).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Stock positions by turnover' })).toBeVisible();
  await expect(page.getByText('DEMO-INV5-OLD')).toBeVisible();
  await expect(page.getByText('Restricted').first()).toBeVisible();

  // Portals
  await page.getByRole('link', { name: 'Supplier Portal' }).click();
  await expect(page.getByRole('heading', { name: 'Supplier Portal' })).toBeVisible();

  await page.getByRole('link', { name: 'Customer Portal' }).click();
  await expect(page.getByRole('heading', { name: 'Customer Portal' })).toBeVisible();
});
