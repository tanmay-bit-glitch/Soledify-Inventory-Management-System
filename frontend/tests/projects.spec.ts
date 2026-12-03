import { randomUUID } from 'node:crypto';
import { test, expect } from '@playwright/test';

test('project-only manager creates a solar project and updates its status', async ({ page }) => {
  await page.goto('/');
  await page.getByLabel('Access token').fill(process.env.SOLEDIFY_E2E_PROJECT_TOKEN!);
  await page.getByRole('button', { name: 'Open workspace' }).click();
  await expect(page.getByRole('heading', { name: 'Projects', exact: true })).toBeVisible();
  await expect(page.getByRole('link', { name: 'Warehouses', exact: true })).toHaveCount(0);
  await page.getByRole('link', { name: 'New project' }).click();
  await page.getByLabel('Project code').fill('WEB-' + randomUUID().slice(0,8));
  await page.getByLabel('Project name').fill('Solar canopy trial');
  await page.getByLabel('Installation site').fill('Example test site');
  await page.getByLabel('Manager display name').fill('Test manager');
  await page.getByLabel('Manager user ID').fill('test-manager');
  await page.getByLabel('Installation capacity').fill('0.75');
  await page.getByRole('combobox', { name: 'Capacity unit' }).selectOption('MW');
  await page.getByRole('combobox', { name: 'Customer' }).selectOption('DEMO-C02');
  await page.getByLabel('Start date').fill('2027-01-01');
  await page.getByLabel('Deadline').fill('2027-03-01');
  await page.getByRole('button', { name: 'Save project' }).click();
  await expect(page.getByRole('heading', { name: 'Solar canopy trial' })).toBeVisible();
  await expect(page.getByText('0.75 MW', { exact: true })).toBeVisible();
  await page.getByRole('link', { name: 'Edit project' }).click();
  await page.getByRole('combobox', { name: 'Project status' }).selectOption('IN_PROGRESS');
  await page.getByRole('button', { name: 'Save project' }).click();
  await expect(page.getByText('In progress', { exact: true })).toBeVisible();
  await expect(page.getByRole('cell', { name: /Changed status/ })).toBeVisible();
});
