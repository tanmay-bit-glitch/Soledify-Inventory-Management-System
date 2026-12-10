import { randomUUID } from 'node:crypto';
import { expect, test } from '@playwright/test';

test('readiness shows scoped supply and critical uncovered quantities', async ({ page, request }) => {
  const token = process.env.WAREHOUSE_E2E_MANAGER_TOKEN!;
  const headers = { Authorization: 'Bearer ' + token };
  const created = await request.post('/api/projects', { headers, data: {
    code: 'READY-' + randomUUID().slice(0,8), name: 'Readiness browser project', site: 'Example site',
    managerName: 'Test manager', managerSubject: 'readiness-test', capacity: 45, capacityUnit: 'KW',
    startDate: '2026-01-01', deadline: '2090-12-01', status: 'PLANNING',
  } });
  expect(created.status()).toBe(201);
  const project = await created.json();
  const path = '/api/projects/' + project.id;
  const materials = await request.get(path + '/bom/materials?search=DEMO-PV550', { headers });
  const variant = (await materials.json()).items.find((item: {sku: string}) => item.sku === 'DEMO-PV550');
  const bom = await request.post(path + '/bom', { headers, data: {
    variantId: variant.variantId, required: 10, critical: true, requiredBy: '2026-01-02', readinessWeight: 2,
  } });
  expect(bom.status()).toBe(201);
  const line = await bom.json();
  const positions = await request.get(path + '/reservations/positions?bomItemId=' + line.id, { headers });
  const position = (await positions.json())[0];
  const held = await request.post(path + '/reservations', {
    headers: { ...headers, 'Idempotency-Key': randomUUID() },
    data: { bomItemId: line.id, positionId: position.id, quantity: 4 },
  });
  expect(held.status()).toBe(201);

  const suppliers = await request.get('/api/suppliers', { headers });
  const supplier = (await suppliers.json()).find((item: {status: string}) => item.status === 'ACTIVE');
  const expectedDate = new Date(Date.now() + 7 * 86_400_000).toISOString().slice(0, 10);
  const orderResponse = await request.post('/api/purchase-orders', { headers, data: {
    supplierId: supplier.id, warehouseId: position.warehouseId, expectedDeliveryDate: expectedDate,
    items: [{ variantId: variant.variantId, quantity: 8, unitPrice: 100 }],
  } });
  expect(orderResponse.status()).toBe(201);
  const order = await orderResponse.json();
  const purchasePath = '/api/purchase-orders/' + order.id;
  expect((await request.post(purchasePath + '/submit', { headers })).status()).toBe(200);
  expect((await request.post(purchasePath + '/approve', {
    headers: { Authorization: 'Bearer ' + process.env.WAREHOUSE_E2E_APPROVER_TOKEN },
  })).status()).toBe(200);

  await page.goto('/projects/' + project.id);
  await page.getByLabel('Access token').fill(token);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('link', { name: 'Material readiness' }).click();
  const summary = page.getByRole('region', { name: 'Readiness summary' });
  await expect(summary.getByText('40%')).toBeVisible();
  await expect(summary.getByText('At risk', { exact: true })).toBeVisible();
  await page.getByRole('checkbox', { name: 'Critical only' }).check();
  const row = page.getByRole('region', { name: 'Material coverage' }).getByRole('row').filter({ hasText: 'DEMO-PV550' });
  await expect(row.getByText('6 each')).toBeVisible();
  await row.getByRole('button', { name: 'View supply' }).click();
  await expect(page.getByRole('columnheader', { name: 'Forecast incoming' })).toBeVisible();
  await expect(page.getByText('DEMO-PV550-ALT', { exact: true })).toBeVisible();
  const delivery = page.getByRole('row').filter({ hasText: 'PO-' + order.id });
  await expect(delivery.getByText(expectedDate, { exact: true })).toBeVisible();
  await expect(delivery.getByText('8 each', { exact: true })).toBeVisible();
  await expect(summary.getByText('40%')).toBeVisible();
});
