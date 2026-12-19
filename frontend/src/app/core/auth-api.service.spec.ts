import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthApiService } from './auth-api.service';
import { UserAccountView } from './api.models';

const user: UserAccountView = {
  id: 7,
  email: 'researcher@example.test',
  displayName: 'Researcher',
  role: 'USER',
  createdAt: '2026-12-01T00:00:00Z',
} as UserAccountView;

describe('AuthApiService', () => {
  let auth: AuthApiService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    auth = TestBed.inject(AuthApiService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function answerCsrf(token = 'csrf-123') {
    const csrf = http.expectOne('/api/auth/csrf');
    expect(csrf.request.method).toBe('GET');
    csrf.flush({ headerName: 'X-XSRF-TOKEN', token });
  }

  it('logs in with a fresh CSRF token and remembers the user', () => {
    let result: UserAccountView | undefined;
    auth.login({ email: user.email, password: 'secret-password' }).subscribe((u) => (result = u));

    answerCsrf('token-login');
    const login = http.expectOne('/api/auth/login');
    expect(login.request.method).toBe('POST');
    expect(login.request.headers.get('X-XSRF-TOKEN')).toBe('token-login');
    expect(login.request.body).toEqual({ email: user.email, password: 'secret-password' });
    login.flush(user);

    expect(result).toEqual(user);
    expect(auth.currentUser()).toEqual(user);
    expect(auth.initialized()).toBe(true);
  });

  it('does not remember a user when the login is rejected', () => {
    let failed = false;
    auth
      .login({ email: user.email, password: 'wrong' })
      .subscribe({ error: () => (failed = true) });

    answerCsrf();
    http
      .expectOne('/api/auth/login')
      .flush({ message: 'bad credentials' }, { status: 401, statusText: 'Unauthorized' });

    expect(failed).toBe(true);
    expect(auth.currentUser()).toBeNull();
  });

  it('logs out with a CSRF token and forgets the user', () => {
    auth.currentUser.set(user);
    auth.logout().subscribe();

    answerCsrf('token-logout');
    const logout = http.expectOne('/api/auth/logout');
    expect(logout.request.method).toBe('POST');
    expect(logout.request.headers.get('X-XSRF-TOKEN')).toBe('token-logout');
    logout.flush(null);

    expect(auth.currentUser()).toBeNull();
  });

  it('registers with a CSRF token without logging in', () => {
    auth
      .register({ email: user.email, displayName: 'Researcher', password: 'long-password-1' })
      .subscribe();

    answerCsrf('token-register');
    const register = http.expectOne('/api/auth/register');
    expect(register.request.headers.get('X-XSRF-TOKEN')).toBe('token-register');
    register.flush(user);

    expect(auth.currentUser()).toBeNull();
  });

  it('initializes once, treating an anonymous visitor as no user', () => {
    auth.initialize().subscribe();
    auth.initialize().subscribe();

    http
      .expectOne('/api/auth/me')
      .flush({ message: 'unauthorized' }, { status: 401, statusText: 'Unauthorized' });

    expect(auth.currentUser()).toBeNull();
    expect(auth.initialized()).toBe(true);
  });

  it('initializes with the signed-in user', () => {
    auth.initialize().subscribe();
    http.expectOne('/api/auth/me').flush(user);

    expect(auth.currentUser()).toEqual(user);
    expect(auth.currentAccount()).toEqual(user);
  });

  it('sends expert reviews and role changes with a CSRF token', () => {
    auth.reviewClaim(5, { reviewStatus: 'VERIFIED', reviewNote: 'checked' } as never).subscribe();
    answerCsrf('token-review');
    const review = http.expectOne('/api/expert/claims/5');
    expect(review.request.method).toBe('PATCH');
    expect(review.request.headers.get('X-XSRF-TOKEN')).toBe('token-review');
    review.flush({});

    auth.updateUserRole(9, 'EXPERT').subscribe();
    answerCsrf('token-role');
    const role = http.expectOne('/api/admin/users/9/role');
    expect(role.request.method).toBe('PATCH');
    expect(role.request.body).toEqual({ role: 'EXPERT' });
    role.flush({});
  });
});
