import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, switchMap } from 'rxjs';
import { environment } from '../../environments/environment';
import { Prediction, PredictionRequest } from './api.models';

@Injectable({ providedIn: 'root' })
export class PredictionApiService {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;
  predict(request: PredictionRequest): Observable<Prediction> {
    return this.http.get<{ token: string }>('/api/auth/csrf').pipe(
      switchMap(({ token }) =>
        this.http.post<Prediction>(`${this.base}/predictions`, request, {
          headers: { 'X-XSRF-TOKEN': token },
        }),
      ),
    );
  }
  prediction(id: number): Observable<Prediction> {
    return this.http.get<Prediction>(`${this.base}/predictions/${id}`);
  }
}
