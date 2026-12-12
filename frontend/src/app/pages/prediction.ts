import { Component, DestroyRef, inject, signal } from '@angular/core';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { ApiService } from '../core/api.service';
import { ActivityMeasurement, Assay, CompoundSummary } from '../core/api.models';
import { catchError, debounceTime, distinctUntilChanged, map, of, switchMap } from 'rxjs';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

const ACHE_ACTIVITY = 'imppat_ic50_e662faf14ac2';
export const LOGIN_REQUIRED = 'Чтобы получить оценку, войдите в аккаунт.';

@Component({
  selector: 'app-prediction',
  standalone: true,
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './prediction.html',
})
export class PredictionPage {
  readonly loginRequired = LOGIN_REQUIRED;
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  readonly assays = signal<Assay[]>([]);
  readonly compoundMatches = signal<CompoundSummary[]>([]);
  readonly selectedCompound = signal<CompoundSummary | null>(null);
  readonly databaseMeasurements = signal<ActivityMeasurement[]>([]);
  readonly error = signal('');
  readonly loading = signal(false);
  readonly compoundQuery = new FormControl('', { nonNullable: true });
  readonly form = inject(FormBuilder).nonNullable.group({
    smiles: ['', [Validators.required, Validators.maxLength(2000)]],
    activityCode: [ACHE_ACTIVITY, Validators.required],
  });

  constructor() {
    this.compoundQuery.valueChanges
      .pipe(
        debounceTime(250),
        distinctUntilChanged(),
        switchMap((query) =>
          query.trim().length < 2
            ? of([] as CompoundSummary[])
            : this.api.compounds({ query: query.trim(), page: 0, size: 8 }).pipe(
                map((page) => page.content),
                catchError(() => of([] as CompoundSummary[])),
              ),
        ),
        takeUntilDestroyed(this.destroyRef),
      )
      .subscribe((compounds) => this.compoundMatches.set(compounds));

    this.form.controls.smiles.valueChanges
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe((smiles) => {
        const selected = this.selectedCompound();
        if (selected && smiles.trim() !== selected.canonicalSmiles) {
          this.selectedCompound.set(null);
          this.databaseMeasurements.set([]);
          this.compoundQuery.setValue('', { emitEvent: false });
        }
      });

    const route = inject(ActivatedRoute);
    const compoundId = Number(route.snapshot.queryParamMap.get('compoundId'));
    this.api.assays().subscribe({
      next: (assays) => {
        const supported = assays.filter((assay) => assay.activityCode === ACHE_ACTIVITY);
        this.assays.set(supported);
        if (supported.length) this.form.controls.activityCode.setValue(ACHE_ACTIVITY);
        else
          this.error.set(
            'Сейчас доступен только исследовательский baseline для человеческой AChE IC50, но он не зарегистрирован в базе.',
          );
      },
      error: () => this.error.set('Не удалось загрузить список доступных типов оценки.'),
    });
    if (compoundId > 0) {
      this.api.compound(compoundId).subscribe({
        next: (compound) => this.selectCompound(compound),
        error: (err) =>
          this.error.set(err.error?.message || 'Не удалось загрузить структуру соединения.'),
      });
    }
  }

  selectCompound(compound: CompoundSummary): void {
    this.selectedCompound.set(compound);
    this.compoundMatches.set([]);
    this.compoundQuery.setValue(compound.name, { emitEvent: false });
    this.form.controls.smiles.setValue(compound.canonicalSmiles);
    this.api.measurements(compound.id).subscribe({
      next: (measurements) => this.databaseMeasurements.set(measurements),
      error: () => this.databaseMeasurements.set([]),
    });
  }

  clearCompound(): void {
    this.selectedCompound.set(null);
    this.databaseMeasurements.set([]);
    this.compoundQuery.setValue('');
  }

  submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    if (this.form.controls.activityCode.value !== ACHE_ACTIVITY) {
      this.error.set('Выберите поддерживаемую оценку AChE IC50.');
      return;
    }
    this.loading.set(true);
    this.error.set('');
    this.api
      .predict({
        ...this.form.getRawValue(),
        ...(this.selectedCompound() ? { compoundId: this.selectedCompound()!.id } : {}),
      })
      .subscribe({
        next: (result) => this.router.navigate(['/predictions', result.predictionId]),
        error: (error) => {
          // 401: POST /api/predictions needs a session (A2); offer to log in (E3).
          this.error.set(
            error.status === 401
              ? LOGIN_REQUIRED
              : error.error?.message || 'Не удалось получить оценку.',
          );
          this.loading.set(false);
        },
      });
  }
}
