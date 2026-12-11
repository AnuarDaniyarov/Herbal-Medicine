import { Injectable, computed, signal } from '@angular/core';
import { CompoundSummary } from './api.models';

const STORAGE_KEY = 'medicine-platform.compare-candidate-ids';

@Injectable({ providedIn: 'root' })
export class CandidateSelectionService {
  private readonly idsState = signal<number[]>(this.restore());
  readonly ids = this.idsState.asReadonly();
  readonly count = computed(() => this.idsState().length);

  has(id: number): boolean {
    return this.idsState().includes(id);
  }

  toggle(compound: CompoundSummary): void {
    const current = this.idsState();
    const next = current.includes(compound.id)
      ? current.filter((id) => id !== compound.id)
      : current.length >= 20
        ? current
        : [...current, compound.id];
    this.idsState.set(next);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
  }

  clear(): void {
    this.idsState.set([]);
    localStorage.removeItem(STORAGE_KEY);
  }

  /**
   * Drops ids the backend no longer knows. The selection outlives the page in
   * localStorage, so it can point at compounds from an earlier database
   * generation; without this the comparison tab stays stuck on a 404 until the
   * user clears the whole selection by hand. Returns the ids actually removed.
   */
  forget(ids: readonly number[]): number[] {
    const unwanted = new Set(ids);
    const current = this.idsState();
    const kept = current.filter((id) => !unwanted.has(id));
    const removed = current.filter((id) => unwanted.has(id));
    if (!removed.length) return [];
    this.idsState.set(kept);
    if (kept.length) localStorage.setItem(STORAGE_KEY, JSON.stringify(kept));
    else localStorage.removeItem(STORAGE_KEY);
    return removed;
  }

  private restore(): number[] {
    try {
      const parsed: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '[]');
      return Array.isArray(parsed)
        ? parsed.filter((id): id is number => Number.isInteger(id) && id > 0).slice(0, 20)
        : [];
    } catch {
      return [];
    }
  }
}
