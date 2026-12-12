import { TestBed } from '@angular/core/testing';
import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Router, provideRouter } from '@angular/router';
import { apiErrorInterceptor } from './api-error.interceptor';
import { ApiNoticeService } from './api-notice.service';
import { AuthApiService } from './auth-api.service';
import { UserAccountView } from './api.models';

describe('apiErrorInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let auth: AuthApiService;
  let notice: ApiNoticeService;
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        provideHttpClient(withInterceptors([apiErrorInterceptor])),
        provideHttpClientTesting(),
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthApiService);
    notice = TestBed.inject(ApiNoticeService);
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    auth.currentUser.set({ id: 1, role: 'USER' } as UserAccountView);
  });

  afterEach(() => backend.verify());

  function fail(url: string, status: number, headers: Record<string, string> = {}): unknown {
    let error: unknown;
    http.get(url).subscribe({ error: (e) => (error = e) });
    backend.expectOne(url).flush({ message: 'x' }, { status, statusText: 'Error', headers });
    return error;
  }

  it('on 401 forgets the user and sends them to login, and still rethrows', () => {
    const error = fail('/api/favorites', 401);

    expect(auth.currentUser()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { returnUrl: '/' } });
    expect(error).toBeTruthy();
  });

  it('leaves 401 from the auth endpoints to the login form', () => {
    fail('/api/auth/login', 401);

    expect(auth.currentUser()).not.toBeNull();
    expect(navigate).not.toHaveBeenCalled();
  });

  it('on 403 shows one insufficient-rights message', () => {
    fail('/api/admin/users', 403);

    expect(notice.message()).toBe('Недостаточно прав для выполнения действия.');
    expect(navigate).not.toHaveBeenCalled();
  });

  it('on 429 tells how long to wait from Retry-After', () => {
    fail('/api/assistant/questions', 429, { 'Retry-After': '42' });

    expect(notice.message()).toBe('Слишком много запросов, повторите через 42 с.');
  });

  it('on 429 without Retry-After asks to retry later', () => {
    fail('/api/predictions', 429);

    expect(notice.message()).toBe('Слишком много запросов. Повторите попытку позже.');
  });

  it('passes other errors through untouched', () => {
    fail('/api/plants', 500);

    expect(notice.message()).toBeFalsy();
    expect(auth.currentUser()).not.toBeNull();
  });
});
