export async function signIn(browser, username, password) {
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  const page = await context.newPage();
  await page.goto('/');
  await page.getByLabel('Username').fill(username);
  await page.getByLabel('Password').fill(password);
  await page.getByRole('button', { name: /Sign in securely/ }).click();
  await page.locator('header .topbar-signout').waitFor({ timeout: 15000 });
  return { context, page };
}

export async function openRolePage(page, navigationLabel, heading) {
  await page.getByRole('navigation', { name: 'Main navigation' })
    .getByRole('button', { name: new RegExp(navigationLabel) })
    .click();
  await page.getByRole('heading', { name: heading, exact: true }).waitFor({ timeout: 10000 });
}

export async function closeContexts(users) {
  await Promise.all(users.map(({ context }) => context.close()));
}
