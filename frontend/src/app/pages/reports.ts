import { Component, inject, signal } from '@angular/core';
import { ReactiveFormsModule, FormBuilder } from '@angular/forms';
import { ApiService } from '../core/api.service';
import { Assay } from '../core/api.models';
@Component({
  selector: 'app-reports',
  standalone: true,
  imports: [ReactiveFormsModule],
  templateUrl: './reports.html',
})
export class ReportsPage {
  private api = inject(ApiService);
  readonly assays = signal<Assay[]>([]);
  readonly form = inject(FormBuilder).nonNullable.group({ activityCode: [''] });
  readonly error = signal('');
  constructor() {
    this.api.assays().subscribe((a) => this.assays.set(a));
  }
  download() {
    this.error.set('');
    this.api.exportCandidates(this.form.controls.activityCode.value || undefined).subscribe({
      next: (b) => {
        const url = URL.createObjectURL(b);
        const a = document.createElement('a');
        a.href = url;
        a.download = 'plant-candidates.csv';
        a.click();
        URL.revokeObjectURL(url);
      },
      error: (e) => this.error.set(e.error?.message || 'Не удалось экспортировать CSV'),
    });
  }
}
