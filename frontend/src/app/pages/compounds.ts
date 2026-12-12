import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FormsModule } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { PageResponse, CompoundSummary } from '../core/api.models';
import { CandidateSelectionService } from '../core/candidate-selection.service';
@Component({
  selector: 'app-compounds',
  standalone: true,
  imports: [RouterLink, FormsModule],
  templateUrl: './compounds.html',
})
export class CompoundsPage {
  private api = inject(ApiService);
  readonly selection = inject(CandidateSelectionService);
  readonly result = signal<PageResponse<CompoundSummary> | null>(null);
  readonly loading = signal(true);
  readonly error = signal('');
  query = '';
  structureStatus = '';
  page = 0;
  constructor() {
    this.load();
  }
  load() {
    this.loading.set(true);
    this.api
      .compounds({
        query: this.query,
        structureStatus: this.structureStatus || undefined,
        page: this.page,
        size: 24,
        sort: 'name,asc',
      })
      .subscribe({
        next: (r) => {
          this.result.set(r);
          this.loading.set(false);
        },
        error: (e) => {
          this.error.set(e.error?.message || 'Не удалось загрузить каталог');
          this.loading.set(false);
        },
      });
  }
  search() {
    this.page = 0;
    this.load();
  }
  move(n: number) {
    this.page = Math.max(0, Math.min((this.result()?.totalPages || 1) - 1, this.page + n));
    this.load();
  }
}
