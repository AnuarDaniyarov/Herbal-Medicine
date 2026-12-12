import { APIRequestContext, Page, expect, request } from '@playwright/test';

export const BASE_URL = process.env['E2E_BASE_URL'] ?? 'http://127.0.0.1:4200';
export const PASSWORD = 'e2e-test-password';

export function adminCredentials(): { email: string; password: string } {
  const email = process.env['E2E_ADMIN_EMAIL'];
  const password = process.env['E2E_ADMIN_PASSWORD'];
  if (!email || !password) {
    throw new Error(
      'Set E2E_ADMIN_EMAIL and E2E_ADMIN_PASSWORD to the bootstrap admin of the stack',
    );
  }
  return { email, password };
}

/** A unique address per run, so scenarios can be re-run against the same database. */
export function uniqueEmail(prefix: string): string {
  return `${prefix}-${Date.now()}-${Math.floor(Math.random() * 1e6)}@example.test`;
}

/** An API session for setup steps; every write carries a fresh CSRF token, as the app does. */
export class ApiSession {
  private constructor(readonly context: APIRequestContext) {}

  static async create(): Promise<ApiSession> {
    return new ApiSession(await request.newContext({ baseURL: BASE_URL }));
  }

  private async csrf(): Promise<string> {
    const response = await this.context.get('/api/auth/csrf');
    expect(response.ok()).toBeTruthy();
    return (await response.json()).token;
  }

  async send(method: 'POST' | 'PATCH' | 'PUT', url: string, data: unknown) {
    const response = await this.context.fetch(url, {
      method,
      data,
      headers: { 'X-XSRF-TOKEN': await this.csrf() },
    });
    expect(
      response.ok(),
      `${method} ${url} -> ${response.status()} ${await response.text()}`,
    ).toBeTruthy();
    return response.status() === 204 ? null : response.json();
  }

  async get(url: string) {
    const response = await this.context.get(url);
    expect(response.ok(), `GET ${url} -> ${response.status()}`).toBeTruthy();
    return response.json();
  }

  async register(email: string, displayName: string) {
    return this.send('POST', '/api/auth/register', { email, displayName, password: PASSWORD });
  }

  async login(email: string, password = PASSWORD) {
    return this.send('POST', '/api/auth/login', { email, password });
  }

  async dispose() {
    await this.context.dispose();
  }
}

export async function registerViaUi(page: Page, email: string, displayName: string) {
  await page.goto('/register');
  await page.locator('input[formcontrolname=displayName]').fill(displayName);
  await page.locator('input[formcontrolname=email]').fill(email);
  await page.locator('input[formcontrolname=password]').fill(PASSWORD);
  await page.getByRole('button', { name: 'Зарегистрироваться' }).click();
  await expect(page.getByText('Аккаунт создан')).toBeVisible();
}

/** Logs in through the form; the caller decides where it should land via returnUrl. */
export async function loginViaUi(
  page: Page,
  email: string,
  password = PASSWORD,
  returnUrl?: string,
) {
  await page.goto(returnUrl ? `/login?returnUrl=${encodeURIComponent(returnUrl)}` : '/login');
  await submitLogin(page, email, password);
}

export async function submitLogin(page: Page, email: string, password = PASSWORD) {
  await page.locator('input[formcontrolname=email]').fill(email);
  await page.locator('input[formcontrolname=password]').fill(password);
  await page.locator('form').getByRole('button', { name: 'Войти' }).click();
}

/** Registers a fresh USER through the API and signs the page in through the form. */
export async function signedInUser(page: Page, returnUrl: string): Promise<string> {
  const email = uniqueEmail('user');
  const api = await ApiSession.create();
  await api.register(email, 'E2E user');
  await api.dispose();
  await loginViaUi(page, email, PASSWORD, returnUrl);
  await expect(page).toHaveURL(new RegExp(`${returnUrl.replace(/[/?]/g, '\\$&')}$`));
  return email;
}
