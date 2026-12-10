import { expect, test } from '@playwright/test';

test('warehouse manager creates a transfer, ships a line and records a receipt', async ({ page }) => {
  await page.goto('/transfers');
  await page.getByLabel('Access token').fill(process.env.WAREHOUSE_E2E_MANAGER_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await page.getByRole('link', { name: 'New transfer' }).click();
  await page.getByRole('combobox', { name: 'Source warehouse', exact: true }).selectOption({ label: 'Pune Solar Depot · DEMO-PNQ' });
  await page.getByRole('combobox', { name: 'Destination warehouse', exact: true }).selectOption({ label: 'Nagpur Field Supply · DEMO-NGP' });
  await page.getByRole('combobox', { name: 'Destination bin', exact: true }).selectOption({ label: 'BIN-01 · Stock bin' });
  await page.getByLabel('Transfer reason').fill('Browser transfer test');
  await page.getByRole('button', { name: 'Add DEMO-PV550 from BIN-01' }).click();
  await page.getByRole('button', { name: 'Save draft' }).click();
  await expect(page.getByRole('heading', { name: /Transfer TR-/ })).toBeVisible();

  await page.getByRole('button', { name: 'Submit for approval', exact: true }).click();
  await page.getByRole('button', { name: 'Confirm submit for approval', exact: true }).click();
  await expect(page.getByText('Pending approval', { exact: true })).toBeVisible();
  // Maker-checker: creator does not see Approve or Reject buttons, but retains Cancel transfer.
  await expect(page.getByRole('button', { name: 'Approve', exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Cancel transfer', exact: true })).toBeVisible();

  // Separate checker signs in to approve, dispatch, receive, and complete the transfer.
  const approverToken = process.env.WAREHOUSE_E2E_APPROVER_TOKEN;
  if (!approverToken) {
    throw new Error('Set WAREHOUSE_E2E_APPROVER_TOKEN for dual-actor transfer approval.');
  }
  await page.getByRole('button', { name: 'Sign out' }).click();
  await page.getByLabel('Access token').fill(approverToken);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await expect(page.getByRole('heading', { name: /Transfer TR-/ })).toBeVisible();

  for (const action of ['Approve', 'Record dispatch', 'Mark in transit']) {
    await page.getByRole('button', { name: action, exact: true }).click();
    if (action === 'Record dispatch') await page.getByLabel('Dispatch reference').fill('TEST-TRUCK-01');
    await page.getByRole('button', { name: 'Confirm ' + action.toLowerCase(), exact: true }).click();
  }
  await page.getByRole('button', { name: 'Record receipt', exact: true }).click();
  await page.getByLabel('received for DEMO-PV550 from BIN-01', { exact: true }).fill('1');
  await page.getByRole('button', { name: 'Confirm record receipt', exact: true }).click();
  await page.getByRole('button', { name: 'Complete transfer', exact: true }).click();
  await page.getByRole('button', { name: 'Confirm complete transfer', exact: true }).click();
  await expect(page.getByText('Completed', { exact: true })).toBeVisible();
});
