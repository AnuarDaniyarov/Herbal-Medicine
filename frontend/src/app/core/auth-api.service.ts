import { HttpClient } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, catchError, map, of, shareReplay, switchMap, tap } from 'rxjs';
import {
  ClaimReviewRequest,
  CreateSourceRequest,
  KnowledgeClaim,
  PageResponse,
  PlatformStats,
  Source,
  UserAccountView,
  UserRole,
  LoginRequest,
  RegisterRequest,
} from './api.models';

@Injectable({ providedIn: 'root' })
export class AuthApiService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/auth';
  readonly currentUser = signal<UserAccountView | null>(null);
  readonly initialized = signal(false);
  private initialization?: Observable<UserAccountView | null>;

  currentAccount(): UserAccountView | null {
    return this.currentUser();
  }

  initialize(): Observable<UserAccountView | null> {
    if (!this.initialization) {
      this.initialization = this.http.get<UserAccountView>(`${this.base}/me`).pipe(
        catchError(() => of(null)),
        tap((user) => {
          this.currentUser.set(user);
          this.initialized.set(true);
        }),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    }
    return this.initialization;
  }

  register(request: RegisterRequest): Observable<UserAccountView> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.post<UserAccountView>(`${this.base}/register`, request, this.csrfOptions(token)),
      ),
    );
  }

  login(request: LoginRequest): Observable<UserAccountView> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.post<UserAccountView>(`${this.base}/login`, request, this.csrfOptions(token)),
      ),
      tap((user) => {
        this.currentUser.set(user);
        this.initialized.set(true);
      }),
    );
  }

  logout(): Observable<void> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.post<void>(`${this.base}/logout`, {}, this.csrfOptions(token)),
      ),
      tap(() => this.currentUser.set(null)),
    );
  }

  adminUsers(page = 0, size = 25): Observable<PageResponse<UserAccountView>> {
    return this.http.get<PageResponse<UserAccountView>>('/api/admin/users', {
      params: { page, size },
    });
  }

  updateUserRole(id: number, role: UserRole): Observable<UserAccountView> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.patch<UserAccountView>(
          `/api/admin/users/${id}/role`,
          { role },
          this.csrfOptions(token),
        ),
      ),
    );
  }

  adminSources(page = 0, size = 25): Observable<PageResponse<Source>> {
    return this.http.get<PageResponse<Source>>('/api/admin/sources', { params: { page, size } });
  }

  createSource(request: CreateSourceRequest): Observable<Source> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.post<Source>('/api/admin/sources', request, this.csrfOptions(token)),
      ),
    );
  }

  adminStats(): Observable<PlatformStats> {
    return this.http.get<PlatformStats>('/api/admin/stats');
  }

  adminReindex(): Observable<{ success: boolean; indexedCount: number; message: string }> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.post<{ success: boolean; indexedCount: number; message: string }>(
          '/api/admin/import/reindex-embeddings',
          {},
          this.csrfOptions(token),
        ),
      ),
    );
  }

  expertQueue(page = 0, size = 25): Observable<PageResponse<KnowledgeClaim>> {
    return this.http.get<PageResponse<KnowledgeClaim>>('/api/expert/claims/queue', {
      params: { page, size },
    });
  }

  reviewClaim(id: number, request: ClaimReviewRequest): Observable<KnowledgeClaim> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.patch<KnowledgeClaim>(
          `/api/expert/claims/${id}`,
          request,
          this.csrfOptions(token),
        ),
      ),
    );
  }

  updateClaim(id: number, request: ClaimReviewRequest): Observable<KnowledgeClaim> {
    return this.csrf().pipe(
      switchMap((token) =>
        this.http.put<KnowledgeClaim>(`/api/expert/claims/${id}`, request, this.csrfOptions(token)),
      ),
    );
  }

  private csrf(): Observable<string> {
    return this.http
      .get<{ token: string }>(`${this.base}/csrf`)
      .pipe(map((response) => response.token));
  }

  private csrfOptions(token: string) {
    return { headers: { 'X-XSRF-TOKEN': token } };
  }
}
