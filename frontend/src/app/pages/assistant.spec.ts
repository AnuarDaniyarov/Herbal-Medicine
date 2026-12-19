import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { AssistantPage } from './assistant';
import { AssistantApiService } from '../core/assistant-api.service';
import { AssistantResponse } from '../core/api.models';

function response(overrides: Partial<AssistantResponse>): AssistantResponse {
  return {
    conversationId: 1,
    answer: '',
    status: 'NO_EVIDENCE',
    answerMode: 'SOURCE_EXTRACTIVE',
    isAiGenerated: false,
    safetyNotice: '',
    citations: [],
    ...overrides,
  };
}

describe('AssistantPage', () => {
  let reply: Observable<AssistantResponse>;
  const api = {
    ask: vi.fn(() => reply),
    history: vi.fn(() => of({ content: [] })),
    conversation: vi.fn(() => of([])),
  };

  beforeEach(() => {
    api.ask.mockClear();
    TestBed.configureTestingModule({
      imports: [AssistantPage],
      providers: [
        provideRouter([]),
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AssistantApiService, useValue: api },
      ],
    });
  });

  async function ask(question: string): Promise<HTMLElement> {
    const fixture = TestBed.createComponent(AssistantPage);
    fixture.detectChanges();
    fixture.componentInstance.form.controls.question.setValue(question);
    fixture.componentInstance.ask();
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders a safety redirect as a warning without citations', async () => {
    reply = of(
      response({
        status: 'SAFETY_REDIRECT',
        answerMode: 'SAFETY_RULE',
        answer: 'Обратитесь к врачу.',
        safetyNotice: 'Схемы лечения не выдаются.',
      }),
    );
    const page = await ask('Какая доза валерианы нужна?');

    expect(api.ask).toHaveBeenCalledWith({ question: 'Какая доза валерианы нужна?' });
    expect(page.querySelector('.safety-notice')?.textContent).toContain(
      'Схемы лечения не выдаются.',
    );
    expect(page.querySelector('.citations')).toBeNull();
  });

  it('renders NO_EVIDENCE as the answer, with no citations and no safety warning', async () => {
    reply = of(
      response({
        status: 'NO_EVIDENCE',
        answer: 'В базе знаний нет подходящих сведений с указанием источника.',
      }),
    );
    const page = await ask('Рецепт борща');

    expect(page.querySelector('.answer-text')?.textContent).toContain('нет подходящих сведений');
    expect(page.querySelector('.citations')).toBeNull();
    expect(page.querySelector('.safety-notice')).toBeNull();
  });

  it('renders EVIDENCE_FOUND with each citation, its source and DOI link', async () => {
    reply = of(
      response({
        status: 'EVIDENCE_FOUND',
        answer: 'Найдены сведения о валериане.',
        citations: [
          {
            claimId: 1,
            title: 'Нарушения сна и бессонница',
            claimText: 'Применяется при нарушениях сна.',
            subject: 'Valeriana officinalis',
            sourceLocator: 'с. 12',
            claimType: 'INDICATION',
            source: { id: 3, title: 'Фармакопея', doi: '10.1000/xyz' },
          },
          {
            claimId: 4,
            title: 'Потенцирование действия седативных средств',
            claimText: 'Усиливает седативные средства.',
            subject: 'Valeriana officinalis',
            sourceLocator: null,
            claimType: 'INTERACTION',
            source: { id: 5, title: 'EMA monograph', url: 'https://example.test/ema' },
          },
        ],
      } as never),
    );
    const page = await ask('Валериана при бессоннице');

    const citations = page.querySelectorAll('.citation');
    expect(citations.length).toBe(2);
    expect(citations[0].textContent).toContain('Нарушения сна и бессонница');
    expect(citations[0].textContent).toContain('Фармакопея');
    expect(citations[0].querySelector('a')?.getAttribute('href')).toBe(
      'https://doi.org/10.1000/xyz',
    );
    expect(citations[1].querySelector('a')?.getAttribute('href')).toBe('https://example.test/ema');
  });

  it('asks an anonymous visitor to log in on 401', async () => {
    reply = throwError(() => ({ status: 401 }));
    const page = await ask('Валериана при бессоннице');

    expect(page.querySelector('.assistant-error')?.textContent).toContain('войдите в аккаунт');
    expect(page.querySelector('.assistant-error a')?.getAttribute('href')).toBe('/login');
  });
});
