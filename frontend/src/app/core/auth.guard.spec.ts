import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import {
  ActivatedRouteSnapshot,
  CanActivateFn,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { Observable, firstValueFrom, isObservable } from 'rxjs';
import { adminGuard, authenticatedGuard, expertGuard } from './auth.guard';
import { AuthApiService } from './auth-api.service';
import { UserAccountView, UserRole } from './api.models';

function account(role: UserRole): UserAccountView {
  return {
    id: 1,
    email: `${role.toLowerCase()}@example.test`,
    displayName: role,
    role,
    createdAt: '2026-12-01T00:00:00Z',
  } as UserAccountView;
}

describe('route guards', () => {
  let auth: AuthApiService;
  let router: Router;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    auth = TestBed.inject(AuthApiService);
    router = TestBed.inject(Router);
  });

  async function run(guard: CanActivateFn, url: string): Promise<boolean | UrlTree> {
    const result = TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    );
    return isObservable(result)
      ? firstValueFrom(result as Observable<boolean | UrlTree>)
      : (result as boolean | UrlTree);
  }

  function signIn(role: UserRole | null) {
    auth.currentUser.set(role ? account(role) : null);
    auth.initialized.set(true);
  }

  it('sends an anonymous visitor to login with the original address', async () => {
    signIn(null);
    const result = await run(adminGuard, '/admin/users');

    expect(result instanceof UrlTree).toBe(true);
    expect(router.serializeUrl(result as UrlTree)).toBe('/login?returnUrl=%2Fadmin%2Fusers');
  });

  it('shows the forbidden page to a USER on an expert route', async () => {
    signIn('USER');
    const result = await run(expertGuard, '/expert/review');

    expect(router.serializeUrl(result as UrlTree)).toBe('/forbidden');
  });

  it('lets experts and admins into expert routes, and only admins into admin routes', async () => {
    signIn('EXPERT');
    expect(await run(expertGuard, '/expert/review')).toBe(true);
    expect(router.serializeUrl((await run(adminGuard, '/admin/users')) as UrlTree)).toBe(
      '/forbidden',
    );

    signIn('ADMIN');
    expect(await run(expertGuard, '/expert/review')).toBe(true);
    expect(await run(adminGuard, '/admin/users')).toBe(true);
  });

  it('lets any signed-in user through the authenticated guard', async () => {
    signIn('USER');
    expect(await run(authenticatedGuard, '/favorites')).toBe(true);
  });

  it('waits for the session check before deciding', async () => {
    const http = TestBed.inject(HttpTestingController);
    const pending = run(adminGuard, '/admin/users');

    http.expectOne('/api/auth/me').flush(account('ADMIN'));

    expect(await pending).toBe(true);
    http.verify();
  });
});
