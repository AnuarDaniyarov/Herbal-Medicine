import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { ActivityMeasurement, ComparisonResponse } from '../core/api.models';
import { CandidateSelectionService } from '../core/candidate-selection.service';

interface SharedAssayComparison {
  key: string;
  name: string;
  unit: string;
  byCandidate: Record<number, ActivityMeasurement[]>;
}

@Component({
  selector: 'app-comparison',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './comparison.html',
  styleUrl: './comparison.scss',
})
export class ComparisonPage {
  readonly selection = inject(CandidateSelectionService);
  private readonly api = inject(ApiService);
  readonly result = signal<ComparisonResponse | null>(null);
  readonly loading = signal(false);
  readonly error = signal('');

  readonly sharedAssays = computed<SharedAssayComparison[]>(() => {
    const candidates = this.result()?.candidates ?? [];
    if (candidates.length < 2) return [];

    const measurementsByCandidate = candidates.map((candidate) => {
      const grouped = new Map<string, ActivityMeasurement[]>();
      for (const measurement of candidate.measurements) {
        const key = `${measurement.assay.activityCode}|${measurement.unit}`;
        grouped.set(key, [...(grouped.get(key) ?? []), measurement]);
      }
      return grouped;
    });

    return [...measurementsByCandidate[0].keys()]
      .filter((key) => measurementsByCandidate.every((grouped) => grouped.has(key)))
      .map((key) => {
        const first = measurementsByCandidate[0].get(key)![0];
        return {
          key,
          name: first.assay.name,
          unit: first.unit,
          byCandidate: Object.fromEntries(candidates.map((candidate, index) => [
            candidate.compound.id,
            measurementsByCandidate[index].get(key) ?? [],
          ])),
        };
      });
  });

  compare(): void {
    if (this.selection.count() < 2 || this.loading()) return;
    this.loading.set(true);
    this.error.set('');
    this.result.set(null);
    this.api.compare(this.selection.ids()).subscribe({
      next: (response) => {
        this.result.set(response);
        this.loading.set(false);
      },
      error: (error) => {
        this.error.set(error.error?.message ?? error.error?.detail ?? error.message ?? 'Не удалось выполнить сравнение.');
        this.loading.set(false);
      },
    });
  }

  clear(): void {
    this.selection.clear();
    this.result.set(null);
    this.error.set('');
  }
}
