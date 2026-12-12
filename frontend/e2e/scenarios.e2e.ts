import { Page, expect, test } from '@playwright/test';
import {
  ApiSession,
  adminCredentials,
  loginViaUi,
  registerViaUi,
  signedInUser,
  submitLogin,
  uniqueEmail,
} from './support';

// The five scenarios of spec item E4, run against the real stack.

test('register, log in and ask the assistant a question with a cited answer', async ({ page }) => {
  const email = uniqueEmail('assistant');
  await registerViaUi(page, email, 'E2E researcher');

  await loginViaUi(page, email, undefined, '/assistant');
  await expect(page).toHaveURL(/\/assistant$/);

  await page.locator('#assistant-question').fill('Помогает ли валериана при бессоннице?');
  await page.getByRole('button', { name: 'Отправить вопрос' }).click();

  const answer = page.locator('.assistant-answer').last();
  await expect(answer).toBeVisible();
  // The seeded knowledge base answers this; the answer must cite its claims.
  await expect(answer.locator('.citation').first()).toContainText('Valeriana officinalis');
  await expect(answer.locator('.citation').first()).toContainText('Источник');
});

test('an expert approves a submitted claim and it appears in public search', async ({
  browser,
}) => {
  // Four eyes: the author may not review their own claim, so a second expert
  // submits it and the bootstrap admin approves it.
  const marker = `e2e${Date.now()}`;
  const title = `Проверочное утверждение ${marker}`;
  const authorEmail = uniqueEmail('author');

  const admin = await ApiSession.create();
  await admin.login(adminCredentials().email, adminCredentials().password);
  const author = await ApiSession.create();
  const authorAccount = await author.register(authorEmail, 'E2E author');
  await admin.send('PATCH', `/api/admin/users/${authorAccount.id}/role`, { role: 'EXPERT' });
  await author.login(authorEmail);

  const plant = (await author.get('/api/plants?query=Valeriana&size=1')).content[0];
  const cited = (await author.get(`/api/knowledge/claims?plantId=${plant.id}`)).content[0];
  await author.send('POST', '/api/expert/claims', {
    plantId: plant.id,
    claimType: 'GENERAL_INFO',
    title,
    claimText: `Текст проверочного утверждения ${marker}.`,
    sourceId: cited.source.id,
    sourceLocator: 'e2e',
  });
  await Promise.all([admin.dispose(), author.dispose()]);

  // Not public yet.
  const visitor = await browser.newPage();
  await visitor.goto(`/search?q=${marker}`);
  await expect(visitor.getByText(title)).toHaveCount(0);

  // The admin reviews it in the expert queue.
  const reviewer = await browser.newPage();
  await loginViaUi(
    reviewer,
    adminCredentials().email,
    adminCredentials().password,
    '/expert/review',
  );
  await expect(reviewer).toHaveURL(/\/expert\/review$/);
  // The queue also holds every SOURCE_CITED seed claim awaiting an expert, 25 per
  // page, so the new claim is usually not on the first page.
  const card = reviewer.locator('.claim-card', { hasText: title });
  const next = reviewer.getByRole('button', { name: 'Далее' });
  await expect(reviewer.locator('.claim-card').first()).toBeVisible();
  while (!(await card.isVisible()) && (await next.isEnabled())) {
    await next.click();
    await expect(reviewer.locator('.claim-card').first()).toBeVisible();
  }
  await expect(card).toBeVisible();
  await card.getByRole('button', { name: /Утвердить/ }).click();
  await expect(reviewer.locator('.claim-card', { hasText: title })).toHaveCount(0);

  // Now anyone finds it.
  await visitor.goto(`/search?q=${marker}`);
  await expect(visitor.getByText(title).first()).toBeVisible();
});

// Registration is limited to 5 per hour per IP (spec item A3), so the two scenarios
// below share one account instead of registering their own.
let sharedUser: string | undefined;

async function signIn(page: Page, returnUrl: string) {
  if (!sharedUser) {
    sharedUser = await signedInUser(page, returnUrl);
    return;
  }
  await loginViaUi(page, sharedUser, undefined, returnUrl);
  await expect(page).toHaveURL(new RegExp(`${returnUrl}$`));
}

test('estimate activity: a result, or an honest explanation why not', async ({ page }) => {
  const ache = 'imppat_ic50_e662faf14ac2';
  const assays: { activityCode: string }[] = await (await page.request.get('/api/assays')).json();
  await signIn(page, '/prediction');
  const run = page.getByRole('button', { name: 'Запустить исследовательскую оценку' });

  if (!assays.some((assay) => assay.activityCode === ache)) {
    // The AChE assay row comes from the IMPPAT import, not from a migration, so a
    // stack without imported data cannot estimate. The page must say so and not
    // offer the button.
    await expect(page.getByRole('alert')).toContainText('не зарегистрирован');
    await expect(run).toBeDisabled();
    return;
  }

  await page.locator('[formcontrolname=smiles]').fill('O=c1ccc2ccccc2o1');
  const [response] = await Promise.all([
    page.waitForResponse(
      (r) => r.url().endsWith('/api/predictions') && r.request().method() === 'POST',
    ),
    run.click(),
  ]);

  if (response.status() === 503) {
    // A clean clone has no model artifact (data/processed is not in git): the page
    // must say so instead of showing a number.
    const body = await response.json();
    expect(body.errorCode).toBe('MODEL_NOT_LOADED');
    await expect(page.getByRole('alert')).toContainText(body.message);
    await expect(page).toHaveURL(/\/prediction$/);
  } else {
    expect(response.status()).toBe(200);
    await expect(page).toHaveURL(/\/predictions\/\d+$/);
    await expect(page.locator('.badge').first()).toContainText(/\d+\.\d+\.\d+/);
  }
});

test('compare two compounds and export the candidates as CSV', async ({ page }) => {
  await signIn(page, '/compounds');

  // Pick the first two catalogue rows by row, not by button label, and check each
  // row's own button, so a failure names the row and the text it really shows.
  const rows = page.locator('tbody tr');
  await expect(rows.nth(1)).toBeVisible();
  await page.waitForLoadState('networkidle');
  for (const index of [0, 1]) {
    const button = rows.nth(index).getByRole('button');
    await expect(button).toHaveText('Сравнить');
    await button.click();
    await expect(button).toHaveText('Убрать');
  }
  await expect(page.locator('a[href="/comparison"] .count')).toHaveText('2');

  await page.goto('/comparison');
  await expect(page.getByText('Выбрано кандидатов:')).toContainText('2');
  await page.getByRole('button', { name: 'Сравнить кандидатов' }).click();
  await expect(page.locator('.comparison-notice')).toBeVisible();
  await expect(page.locator('.error')).toHaveCount(0);

  await page.goto('/reports');
  const [download] = await Promise.all([
    page.waitForEvent('download'),
    page.getByRole('button', { name: 'Скачать CSV' }).click(),
  ]);
  expect(download.suggestedFilename()).toBe('plant-candidates.csv');
  const stream = await download.createReadStream();
  const chunks: Buffer[] = [];
  for await (const chunk of stream) chunks.push(chunk as Buffer);
  const lines = Buffer.concat(chunks).toString('utf8').trim().split(/\r?\n/);
  expect(lines.length).toBeGreaterThan(1);
  expect(lines[0].split(',').length).toBeGreaterThan(2);
});

test('an anonymous visitor cannot open /admin/users and returns there after login', async ({
  page,
}) => {
  await page.goto('/admin/users');
  await expect(page).toHaveURL(/\/login\?returnUrl=%2Fadmin%2Fusers$/);
  await expect(page.locator('table')).toHaveCount(0);

  await submitLogin(page, adminCredentials().email, adminCredentials().password);
  await expect(page).toHaveURL(/\/admin\/users$/);
});
