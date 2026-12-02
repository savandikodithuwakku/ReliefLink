import { expect, test } from '@playwright/test';
import { closeContexts, openRolePage, signIn } from './helpers.js';

test('resident incident moves through rescue assignment and coordinator closure', async ({ browser }) => {
  const users = [];
  const location = `E2E Incident ${Date.now()}`;

  try {
    const resident = await signIn(browser, 'resident', 'resident123');
    users.push(resident);
    const coordinator = await signIn(browser, 'coordinator', 'relief123');
    users.push(coordinator);
    const rescue = await signIn(browser, 'rescue', 'team123');
    users.push(rescue);

    await openRolePage(resident.page, 'Resident services', 'Resident portal');
    await openRolePage(coordinator.page, 'Incident management', 'Coordination console');
    await openRolePage(rescue.page, 'Rescue assignments', 'Rescue team operations');

    const busy = rescue.page.getByRole('button', { name: 'Set busy', exact: true });
    if (await busy.isEnabled()) {
      await busy.click();
      await expect(rescue.page.locator('.team-status-card')).toContainText('BUSY');
    }
    const available = rescue.page.getByRole('button', { name: 'Set available', exact: true });
    if (await available.isEnabled()) {
      await available.click();
      await expect(rescue.page.locator('.team-status-card')).toContainText('AVAILABLE');
    }

    await resident.page.getByLabel('Incident type').selectOption('LANDSLIDE');
    await resident.page.getByLabel('Severity').selectOption('CRITICAL');
    await resident.page.getByRole('textbox', { name: 'Location', exact: true }).fill(location);
    await resident.page.getByLabel('People affected').fill('2');
    await resident.page.getByLabel('Incident description').fill('Playwright rescue workflow verification');
    await resident.page.getByRole('button', { name: /Submit incident/ }).click();

    const coordinatorCase = coordinator.page.locator('.coord-row').filter({ hasText: location });
    await expect(coordinatorCase).toBeVisible();
    await coordinatorCase.getByLabel('Priority').selectOption('CRITICAL');
    await coordinatorCase.getByRole('button', { name: 'Set priority' }).click();
    await coordinatorCase.getByLabel('Response team').selectOption('TEAM-A');
    await coordinatorCase.getByRole('button', { name: 'Assign', exact: true }).click();

    await expect(rescue.page.locator('.offer-card')).toContainText(location);
    await rescue.page.getByRole('button', { name: 'Accept assignment' }).click();
    for (const [label, status] of [
      ['En Route', 'EN ROUTE'],
      ['In Progress', 'IN PROGRESS'],
      ['Resolved', 'RESOLVED'],
    ]) {
      await rescue.page.getByRole('button', { name: new RegExp(`Update to ${label}`) }).click();
      await expect(rescue.page.locator('.current-incident')).toContainText(status);
    }

    await coordinatorCase.getByRole('button', { name: 'Close case' }).click();
    const residentCase = resident.page.getByRole('row').filter({ hasText: location });
    await expect(residentCase).toContainText('CLOSED');
    await resident.page.reload();
    await expect(resident.page.getByRole('row').filter({ hasText: location })).toContainText('CLOSED');
  } finally {
    await closeContexts(users);
  }
});
