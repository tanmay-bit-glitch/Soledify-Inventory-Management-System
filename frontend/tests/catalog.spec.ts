import { expect, test } from '@playwright/test';

const readerToken = process.env.SOLEDIFY_E2E_CATALOG_READ_TOKEN;
const managerToken = process.env.SOLEDIFY_E2E_CATALOG_MANAGE_TOKEN;
const outsiderToken = process.env.SOLEDIFY_E2E_OUTSIDER_TOKEN;

test.describe('Phase 2 Product & Material Catalogue UI', () => {
  test('permission-aware sidebar hides Catalogue when unauthorized and shows read-only view for catalog.read', async ({
    page,
  }) => {
    test.skip(!outsiderToken || !readerToken, 'Set SOLEDIFY_E2E_OUTSIDER_TOKEN and SOLEDIFY_E2E_CATALOG_READ_TOKEN.');

    await page.goto('/warehouses');
    await page.getByLabel('Access token').fill(outsiderToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();
    await expect(page.getByRole('heading', { name: 'Warehouse overview' })).toBeVisible();
    await expect(page.getByRole('link', { name: 'Catalogue' })).toHaveCount(0);

    await page.getByRole('button', { name: 'Sign out' }).click();
    await page.getByLabel('Access token').fill(readerToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();
    await expect(page.getByRole('link', { name: 'Catalogue' })).toBeVisible();
    await page.getByRole('link', { name: 'Catalogue' }).click();
    await expect(page.getByRole('heading', { name: 'Product & material catalogue' })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Add product' })).toHaveCount(0);
  });

  test('catalog manager can create category, product, variant, preserve variant ID on edit, search, and fit 390px viewport', async ({
    page,
  }) => {
    test.skip(!managerToken, 'Set SOLEDIFY_E2E_CATALOG_MANAGE_TOKEN.');

    const tag = Date.now().toString(36).toUpperCase();
    const catName = `E2E Inverters ${tag}`;
    const prodName = `E2E Hybrid 8kW ${tag}`;
    const sku1 = `E2E-${tag}-1`;
    const skuEdited = `E2E-${tag}-1A`;

    await page.setViewportSize({ width: 390, height: 844 });
    await page.goto('/');
    await page.getByLabel('Access token').fill(managerToken!);
    await page.getByRole('button', { name: 'Open workspace' }).click();

    await page.getByRole('link', { name: 'Catalogue' }).click();
    await expect(page.getByRole('heading', { name: 'Product & material catalogue' })).toBeVisible();
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

    // Create category
    await page.getByRole('tab', { name: 'Categories' }).click();
    await page.getByLabel('New category name').fill(catName);
    await page.getByRole('button', { name: 'Add category' }).click();
    await expect(page.getByText(`Created category ${catName}.`)).toBeVisible();

    // Create product
    await page.getByRole('tab', { name: 'Products' }).click();
    await page.getByRole('button', { name: 'Add product' }).click();
    await page.getByLabel('Category *').selectOption({ label: catName });
    await page.getByLabel('Product name *').fill(prodName);
    await page.getByRole('button', { name: 'Create product' }).click();
    await expect(page.getByText(`Created product ${prodName}.`)).toBeVisible();

    // Open product detail and add/edit variant preserving ID
    await page.getByRole('link', { name: prodName }).click();
    await expect(page.getByRole('heading', { name: prodName })).toBeVisible();

    await page.getByRole('button', { name: 'Add variant' }).click();
    await page.getByLabel('SKU *').fill(sku1);
    await page.getByLabel('Inventory unit *').selectOption('each');
    await page.locator('form.location-form').getByRole('button', { name: 'Add variant' }).click();
    await expect(page.getByText(new RegExp(`Created variant ${sku1}`))).toBeVisible();

    await page.getByRole('button', { name: 'Edit variant' }).click();
    await page.locator('.variant-card form').getByLabel('SKU *').fill(skuEdited);
    await page.getByRole('button', { name: 'Save changes' }).click();
    await expect(page.getByText(new RegExp(`Updated variant ${skuEdited} \\(ID #\\d+ preserved\\)`))).toBeVisible();

    // Return to directory & verify SKU search + V16 lifecycle filter/toggle work cleanly
    await page.getByRole('link', { name: 'Back to catalogue' }).click();
    await page.getByLabel('Search products or SKUs').fill(skuEdited);
    await expect(page.getByRole('link', { name: prodName })).toBeVisible();
    await page.locator('tr', { hasText: prodName }).getByRole('button', { name: 'Deactivate' }).click();
    await expect(page.getByText(`Deactivated product ${prodName}.`)).toBeVisible();
    await page.getByLabel('Filter product status').selectOption('false');
    await expect(page.getByRole('link', { name: prodName })).toBeVisible();
    await page.locator('tr', { hasText: prodName }).getByRole('button', { name: 'Activate' }).click();
    await expect(page.getByText(`Activated product ${prodName}.`)).toBeVisible();
    await page.getByLabel('Filter product status').selectOption('');
    expect(await page.evaluate(() => document.documentElement.scrollWidth)).toBeLessThanOrEqual(390);

    // Clean up test records via UI (delete variant -> delete product -> delete category)
    await page.getByRole('link', { name: prodName }).click();
    await page.getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText(`Deleted unreferenced variant ${skuEdited}.`)).toBeVisible();
    await page.getByRole('button', { name: 'Delete product' }).click();
    await expect(page.getByRole('heading', { name: 'Product & material catalogue' })).toBeVisible();
    await page.getByRole('tab', { name: 'Categories' }).click();
    await page.locator('tr', { hasText: catName }).getByRole('button', { name: 'Delete' }).click();
    await expect(page.getByText(`Deleted category ${catName}.`)).toBeVisible();
  });
});
