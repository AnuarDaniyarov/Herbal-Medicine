import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Observable } from 'rxjs';
import { ApiService } from './api.service';
import { AssistantApiService } from './assistant-api.service';
import { FavoriteApiService } from './favorite-api.service';
import { KnowledgeApiService } from './knowledge-api.service';
import { PreparationApiService } from './preparation-api.service';
import { toHttpParams } from './api-params';

/**
 * Contract of the HTTP clients with the backend: method, path and query string of
 * every call the pages make. A path or parameter renamed on one side only fails here
 * instead of as an empty page.
 */
describe('API client contract', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  type Call = [label: string, call: () => Observable<unknown>, method: string, url: string];

  function expectCall([, call, method, url]: Call) {
    call().subscribe();
    const request = http.expectOne((r) => decodeURIComponent(r.urlWithParams) === url);
    expect(request.request.method).toBe(method);
    // The CSV export is read as a Blob; everything else is JSON.
    request.flush(request.request.responseType === 'blob' ? new Blob(['id']) : {});
  }

  it('reads the catalogue with the expected paths and parameters', () => {
    const api = TestBed.inject(ApiService);
    const calls: Call[] = [
      [
        'plants',
        () => api.plants({ query: 'mentha', family: '', page: 1, size: 20 }),
        'GET',
        '/api/plants?query=mentha&page=1&size=20',
      ],
      ['plant', () => api.plant(3), 'GET', '/api/plants/3'],
      [
        'plant compounds',
        () => api.plantCompounds(3),
        'GET',
        '/api/plants/3/compounds?page=0&size=12&sort=name,asc',
      ],
      [
        'plant samples',
        () => api.plantSamples(3),
        'GET',
        '/api/plants/3/samples?page=0&size=100&sort=id,asc',
      ],
      ['sample extracts', () => api.sampleExtracts(8), 'GET', '/api/samples/8/extracts'],
      [
        'compounds',
        () => api.compounds({ query: 'quercetin', structureStatus: 'VERIFIED' }),
        'GET',
        '/api/compounds?query=quercetin&structureStatus=VERIFIED',
      ],
      ['compound', () => api.compound(5), 'GET', '/api/compounds/5'],
      ['measurements', () => api.measurements(5), 'GET', '/api/compounds/5/measurements'],
      ['assays', () => api.assays(), 'GET', '/api/assays'],
      ['targets', () => api.targets(), 'GET', '/api/targets'],
      ['source', () => api.source(2), 'GET', '/api/sources/2'],
      ['prediction', () => api.prediction(17), 'GET', '/api/predictions/17'],
      [
        'search',
        () =>
          api.search({ q: 'валериана', type: 'all', claimType: 'INDICATION', page: 0, size: 10 }),
        'GET',
        '/api/search?q=валериана&claimType=INDICATION&page=0&size=10',
      ],
      [
        'export',
        () => api.exportCandidates('ache', [4, 9]),
        'GET',
        '/api/reports/candidates?activityCode=ache&candidateIds=4&candidateIds=9',
      ],
    ];
    calls.forEach(expectCall);
  });

  it('fetches a CSRF token before every write', () => {
    const api = TestBed.inject(ApiService);

    api.predict({ smiles: 'CCO', activityCode: 'ache' }).subscribe();
    http.expectOne('/api/auth/csrf').flush({ token: 't1' });
    const predict = http.expectOne('/api/predictions');
    expect(predict.request.method).toBe('POST');
    expect(predict.request.headers.get('X-XSRF-TOKEN')).toBe('t1');
    predict.flush({});

    api.compare([1, 2], 'ache').subscribe();
    http.expectOne('/api/auth/csrf').flush({ token: 't2' });
    const compare = http.expectOne('/api/comparisons');
    expect(compare.request.method).toBe('POST');
    expect(compare.request.body).toEqual({ candidateIds: [1, 2], activityCode: 'ache' });
    compare.flush({});

    const assistant = TestBed.inject(AssistantApiService);
    assistant.ask({ question: 'Валериана' }).subscribe();
    http.expectOne('/api/auth/csrf').flush({ token: 't3' });
    const ask = http.expectOne('/api/assistant/questions');
    expect(ask.request.method).toBe('POST');
    expect(ask.request.body).toEqual({ question: 'Валериана' });
    ask.flush({});
  });

  it('covers knowledge, preparations, favourites and assistant history', () => {
    const knowledge = TestBed.inject(KnowledgeApiService);
    const preparations = TestBed.inject(PreparationApiService);
    const favorites = TestBed.inject(FavoriteApiService);
    const assistant = TestBed.inject(AssistantApiService);
    const calls: Call[] = [
      [
        'plant claims',
        () => knowledge.plantClaims(1, 'INDICATION'),
        'GET',
        '/api/knowledge/claims?plantId=1&type=INDICATION',
      ],
      [
        'preparation claims',
        () => knowledge.preparationClaims(2),
        'GET',
        '/api/knowledge/claims?preparationId=2',
      ],
      [
        'preparations',
        () => preparations.preparations({ query: 'синупрет' }),
        'GET',
        '/api/preparations?query=синупрет',
      ],
      ['preparation', () => preparations.preparation(2), 'GET', '/api/preparations/2'],
      ['ingredients', () => preparations.ingredients(2), 'GET', '/api/preparations/2/ingredients'],
      ['favorites', () => favorites.favorites(), 'GET', '/api/favorites'],
      ['add favorite', () => favorites.add({ plantId: 1 } as never), 'POST', '/api/favorites'],
      ['remove favorite', () => favorites.remove(6), 'DELETE', '/api/favorites/6'],
      [
        'check favorite',
        () => favorites.check({ compoundId: 5 }),
        'GET',
        '/api/favorites/check?compoundId=5',
      ],
      ['history', () => assistant.history(), 'GET', '/api/assistant/history?page=0&size=20'],
      ['conversation', () => assistant.conversation(4), 'GET', '/api/assistant/history/4'],
    ];
    calls.forEach(expectCall);
  });

  it('drops empty query parameters', () => {
    expect(toHttpParams({ query: ' ', page: 0, size: undefined }).toString()).toBe('page=0');
  });
});
