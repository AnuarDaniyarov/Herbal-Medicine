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
          byCandidate: Object.fromEntries(
            candidates.map((candidate, index) => [
              candidate.compound.id,
              measurementsByCandidate[index].get(key) ?? [],
            ]),
          ),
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
        const message = error.error?.message ?? error.error?.detail ?? error.message ?? '';
        const stale = this.staleIdsFrom(message);
        if (stale.length) {
          // The saved selection points at compounds this database does not have,
          // which happens when the catalogue was reimported. Drop them instead of
          // leaving the page stuck on a technical 404.
          const removed = this.selection.forget(stale);
          const left = this.selection.count();
          this.error.set(
            `Из сохранённого выбора удалено ${removed.length} ${this.plural(removed.length)}: в текущем каталоге их больше нет. ` +
              (left >= 2
                ? `Осталось кандидатов: ${left}. Нажмите «Сравнить кандидатов» ещё раз.`
                : 'Выберите кандидатов в каталоге соединений заново.'),
          );
        } else {
          this.error.set(message || 'Не удалось выполнить сравнение.');
        }
        this.loading.set(false);
      },
    });
  }

  /** Reads the ids out of the backend's "Unknown compound IDs: [1, 2]" message. */
  private staleIdsFrom(message: string): number[] {
    const match = /Unknown compound IDs:\s*\[([^\]]*)\]/i.exec(message ?? '');
    if (!match) return [];
    return match[1]
      .split(',')
      .map((part) => Number(part.trim()))
      .filter((id) => Number.isInteger(id) && id > 0);
  }

  private plural(count: number): string {
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) return 'кандидата';
    return 'кандидатов';
  }

  clear(): void {
    this.selection.clear();
    this.result.set(null);
    this.error.set('');
  }
}
