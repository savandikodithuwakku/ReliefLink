import { expect, test } from '@playwright/test';
import { closeContexts, openRolePage, signIn } from './helpers.js';

test('four demo roles sign in from independent browser contexts', async ({ browser, baseURL }) => {
  const accounts = [
    { username: 'resident', password: 'resident123', navigation: 'Resident services', heading: 'Resident portal' },
    { username: 'rescue', password: 'team123', navigation: 'Rescue assignments', heading: 'Rescue team operations' },
    { username: 'coordinator', password: 'relief123', navigation: 'Incident management', heading: 'Coordination console' },
    { username: 'center', password: 'center123', navigation: 'Inventory & delivery', heading: 'Relief center' },
  ];
  const users = [];

  try {
    for (const account of accounts) {
      const user = await signIn(browser, account.username, account.password);
      users.push(user);
      await openRolePage(user.page, account.navigation, account.heading);
    }

    expect(new Set(users.map(({ context }) => context)).size).toBe(4);
    const resident = users[0];
    const token = await resident.page.evaluate(() =>
      JSON.parse(sessionStorage.getItem('relieflink.session')).token);
    const unauthorized = await resident.context.request.put(
      `${baseURL}/api/coordinator/incidents/INC-001/priority`,
      { headers: { Authorization: `Bearer ${token}` }, data: { priority: 'HIGH' } },
    );
    expect(unauthorized.status()).toBe(403);
  } finally {
    await closeContexts(users);
  }

  const invalid = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const page = await invalid.newPage();
    await page.goto('/');
    await page.getByLabel('Username').fill('resident');
    await page.getByLabel('Password').fill('incorrect-password');
    await page.getByRole('button', { name: /Sign in securely/ }).click();
    await expect(page.getByRole('alert')).toContainText('Invalid username or password');
  } finally {
    await invalid.close();
  }
});
