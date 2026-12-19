import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { LOGIN_REQUIRED, PredictionPage } from './prediction';
import { ApiService } from '../core/api.service';
import { Prediction } from '../core/api.models';

const ACHE = 'imppat_ic50_e662faf14ac2';

describe('PredictionPage', () => {
  let outcome: Observable<Prediction>;
  const api = {
    assays: vi.fn(() => of([{ activityCode: ACHE, name: 'AChE IC50' }])),
    compounds: vi.fn(() => of({ content: [] })),
    compound: vi.fn(),
    measurements: vi.fn(() => of([])),
    predict: vi.fn(() => outcome),
  };
  let navigate: ReturnType<typeof vi.spyOn>;

  beforeEach(() => {
    api.predict.mockClear();
    TestBed.configureTestingModule({
      imports: [PredictionPage],
      providers: [provideRouter([]), { provide: ApiService, useValue: api }],
    });
    navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
  });

  async function submit(
    smiles = 'c1ccccc1O',
  ): Promise<{ page: HTMLElement; component: PredictionPage }> {
    const fixture = TestBed.createComponent(PredictionPage);
    fixture.detectChanges();
    fixture.componentInstance.form.controls.smiles.setValue(smiles);
    fixture.componentInstance.submit();
    fixture.detectChanges();
    await fixture.whenStable();
    return { page: fixture.nativeElement as HTMLElement, component: fixture.componentInstance };
  }

  it('opens the result page after a successful estimate', async () => {
    outcome = of({ predictionId: 17 } as Prediction);
    const { component } = await submit();

    expect(api.predict).toHaveBeenCalledWith({ smiles: 'c1ccccc1O', activityCode: ACHE });
    expect(navigate).toHaveBeenCalledWith(['/predictions', 17]);
    expect(component.error()).toBe('');
  });

  it('offers to log in on 401', async () => {
    outcome = throwError(() => ({ status: 401, error: { message: 'Unauthorized' } }));
    const { page, component } = await submit();

    expect(component.error()).toBe(LOGIN_REQUIRED);
    expect(page.querySelector('[role=alert] a')?.getAttribute('href')).toContain('/login');
    expect(component.loading()).toBe(false);
    expect(navigate).not.toHaveBeenCalled();
  });

  it('shows the server explanation on 503 when the model is not loaded', async () => {
    outcome = throwError(() => ({
      status: 503,
      error: { errorCode: 'MODEL_NOT_LOADED', message: 'Модель не загружена.' },
    }));
    const { page, component } = await submit();

    expect(component.error()).toBe('Модель не загружена.');
    expect(page.querySelector('[role=alert]')?.textContent).toContain('Модель не загружена.');
    expect(page.querySelector('[role=alert] a')).toBeNull();
  });

  it('does not send an empty structure', async () => {
    outcome = of({ predictionId: 1 } as Prediction);
    await submit('');

    expect(api.predict).not.toHaveBeenCalled();
  });
});
