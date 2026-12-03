import { expect, test } from '@playwright/test';
import { randomUUID } from 'node:crypto';

test('read-only user follows an insight to readiness and a catalog comparison', async ({ page, request }) => {
  const headers = { Authorization: 'Bearer ' + process.env.WAREHOUSE_E2E_MANAGER_TOKEN! };
  const created = await request.post('/api/projects', { headers, data: {
    code: 'FLOW-' + randomUUID().slice(0,8), name: 'Browser integration solar project', site: 'Example site',
    managerName: 'Test manager', managerSubject: 'integration', capacity: 35, capacityUnit: 'KW',
    startDate: '2026-01-01', deadline: '2090-07-01', status: 'MATERIAL_PROCUREMENT',
  } });
  expect(created.status()).toBe(201);
  const { id } = await created.json();
  const path = '/api/projects/' + id + '/bom';
  const materials = await request.get(path + '/materials?search=DEMO-PV550', { headers });
  const variant = (await materials.json()).items.find((item: { sku: string }) => item.sku === 'DEMO-PV550');
  const bom = await request.post(path, { headers, data: {
    variantId: variant.variantId, required: 5, requiredBy: '2026-01-05', critical: true,
  } });
  expect(bom.status()).toBe(201);

  await page.goto('/insights');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_READER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('checkbox', { name: 'Delay risk only' }).check();
  const project = page.getByRole('region', { name: 'Project material risk' }).getByRole('row')
    .filter({ hasText: 'Browser integration solar project' });
  await project.getByRole('link', { name: 'Inspect materials' }).click();
  await expect(page.getByRole('region', { name: 'Readiness summary' }).getByText('At risk', { exact: true })).toBeVisible();
  await page.getByRole('region', { name: 'Material coverage' }).getByRole('link', { name: 'Recommendations' }).click();
  await page.getByRole('region', { name: 'Catalog matches' }).getByRole('button', { name: 'Compare' }).click();
  await expect(page.getByRole('region', { name: 'Specification comparison' }).getByRole('cell', { name: 'Connector', exact: true })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Request review' })).toHaveCount(0);
  await page.getByRole('link', { name: 'Bill of materials' }).click();
  await expect(page.getByRole('heading', { name: 'Bill of materials' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Add material' })).toHaveCount(0);
});
