import { Component, computed, inject, signal } from '@angular/core';
import { DecimalPipe, PercentPipe, JsonPipe } from '@angular/common';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { ActivityMeasurement, Prediction } from '../core/api.models';

@Component({
  selector: 'app-prediction-result',
  standalone: true,
  imports: [RouterLink, DecimalPipe, PercentPipe, JsonPipe],
  templateUrl: './prediction-result.html',
})
export class PredictionResultPage {
  private readonly resultId = Number(inject(ActivatedRoute).snapshot.paramMap.get('id'));
  private readonly api = inject(ApiService);
  readonly result = signal<Prediction | null>(null);
  readonly measurements = signal<ActivityMeasurement[]>([]);
  readonly error = signal('');
  readonly parsedMetrics = computed(() => {
    const metrics = this.result()?.modelMetrics;
    if (!metrics) return null;
    try {
      return JSON.parse(metrics) as Record<string, unknown>;
    } catch {
      return null;
    }
  });

  constructor() {
    this.api.prediction(this.resultId).subscribe({
      next: (result) => {
        this.result.set(result);
        if (result.compoundId) {
          this.api
            .measurements(result.compoundId)
            .subscribe({ next: (items) => this.measurements.set(items) });
        }
      },
      error: (error) => this.error.set(error.error?.message || 'Результат не найден'),
    });
  }
}
