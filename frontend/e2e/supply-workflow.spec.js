import { expect, test } from '@playwright/test';
import { closeContexts, openRolePage, signIn } from './helpers.js';

test('resident supply request is approved, reserved, delivered and reported low-stock live', async ({ browser }) => {
  const users = [];
  const location = `E2E Supply ${Date.now()}`;
  let center;
  let initialStock;

  try {
    const resident = await signIn(browser, 'resident', 'resident123');
    users.push(resident);
    const coordinator = await signIn(browser, 'coordinator', 'relief123');
    users.push(coordinator);
    center = await signIn(browser, 'center', 'center123');
    users.push(center);

    await openRolePage(resident.page, 'Resident services', 'Resident portal');
    await openRolePage(coordinator.page, 'Incident management', 'Coordination console');
    await openRolePage(center.page, 'Inventory & delivery', 'Relief center');

    const waterCard = center.page.locator('.inventory-card').filter({ hasText: 'Water' });
    initialStock = Number(await waterCard.locator('.stock-count span').innerText());
    expect(initialStock).toBeGreaterThan(0);
    const quantity = Math.max(1, initialStock - 1);

    await resident.page.getByLabel('Supply item').selectOption('WATER');
    await resident.page.getByLabel('Quantity').fill(String(quantity));
    await resident.page.getByLabel('Delivery location').fill(location);
    await resident.page.getByRole('button', { name: /Send request/ }).click();

    const coordinatorRequest = coordinator.page.getByRole('row').filter({ hasText: location });
    await expect(coordinatorRequest).toContainText('PENDING');
    await coordinatorRequest.getByRole('button', { name: 'Approve' }).click();
    await expect(coordinatorRequest).toContainText('APPROVED');

    const centerRequest = center.page.getByRole('row').filter({ hasText: location });
    await expect(centerRequest).toContainText('APPROVED');
    await openRolePage(coordinator.page, 'Live operations', 'Live operations board');
    await coordinator.page.getByText('Live event stream connected').waitFor();
    await centerRequest.getByRole('button', { name: 'Reserve', exact: true }).click();
    await expect(centerRequest).toContainText('RESERVED');
    await expect(waterCard).toContainText(String(initialStock - quantity));
    const stockAlertText = coordinator.page.getByText(
      `LOW STOCK at RC-GALLE: only ${initialStock - quantity} WATER left`,
      { exact: true },
    );
    await expect(stockAlertText).toHaveCount(1);

    await centerRequest.getByRole('button', { name: 'Mark dispatched' }).click();
    await expect(centerRequest).toContainText('DISPATCHED');
    await centerRequest.getByRole('button', { name: 'Mark delivered' }).click();
    await expect(centerRequest).toContainText('DELIVERED');

    const residentRequest = resident.page.getByRole('row').filter({ hasText: location });
    await expect(residentRequest).toContainText('DELIVERED');
    await resident.page.reload();
    await openRolePage(resident.page, 'Resident services', 'Resident portal');
    await expect(resident.page.getByRole('row').filter({ hasText: location })).toContainText('DELIVERED');

    await center.page.getByLabel('Item').selectOption('WATER');
    await center.page.getByLabel('Quantity').fill(String(quantity));
    await center.page.getByRole('button', { name: 'Add stock' }).click();
    await expect(waterCard).toContainText(String(initialStock));
  } finally {
    if (center && initialStock !== undefined) {
      const request = center.page.getByRole('row').filter({ hasText: location });
      if (await request.count()) {
        let rowText = await request.innerText();
        if (rowText.includes('APPROVED')) {
          await request.getByRole('button', { name: 'Reserve', exact: true }).click();
          await expect(request).toContainText('RESERVED');
          rowText = await request.innerText();
        }
        if (rowText.includes('RESERVED')) {
          await request.getByRole('button', { name: 'Mark dispatched' }).click();
          await expect(request).toContainText('DISPATCHED');
          rowText = await request.innerText();
        }
        if (rowText.includes('DISPATCHED')) {
          await request.getByRole('button', { name: 'Mark delivered' }).click();
          await expect(request).toContainText('DELIVERED');
        }
      }

      const waterCard = center.page.locator('.inventory-card').filter({ hasText: 'Water' });
      const currentStock = Number(await waterCard.locator('.stock-count span').innerText());
      if (currentStock < initialStock) {
        await center.page.getByLabel('Item').selectOption('WATER');
        await center.page.getByLabel('Quantity').fill(String(initialStock - currentStock));
        await center.page.getByRole('button', { name: 'Add stock' }).click();
        await expect(waterCard).toContainText(String(initialStock));
      }
    }
    await closeContexts(users);
  }
});
