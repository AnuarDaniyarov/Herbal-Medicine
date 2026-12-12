import { TestBed } from '@angular/core/testing';
import { CandidateSelectionService } from './candidate-selection.service';
import { CompoundSummary } from './api.models';

const compound: CompoundSummary = {
  id: 42,
  name: 'Demo compound',
  canonicalSmiles: 'CCO',
  structureStatus: 'DEMO',
};

describe('CandidateSelectionService', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ providers: [CandidateSelectionService] });
  });

  it('adds and removes comparison candidates', () => {
    const selection = TestBed.inject(CandidateSelectionService);
    selection.toggle(compound);
    expect(selection.ids()).toEqual([42]);
    expect(selection.has(42)).toBe(true);
    selection.toggle(compound);
    expect(selection.count()).toBe(0);
  });

  it('forgets ids the catalogue no longer has and keeps the rest', () => {
    const selection = TestBed.inject(CandidateSelectionService);
    selection.toggle(compound);
    selection.toggle({ ...compound, id: 7 });
    selection.toggle({ ...compound, id: 32141 });

    const removed = selection.forget([32141, 25393]);

    expect(removed).toEqual([32141]);
    expect(selection.ids()).toEqual([42, 7]);
    expect(
      JSON.parse(localStorage.getItem('medicine-platform.compare-candidate-ids') ?? '[]'),
    ).toEqual([42, 7]);
  });

  it('clears storage when forgetting the last remaining id', () => {
    const selection = TestBed.inject(CandidateSelectionService);
    selection.toggle(compound);

    expect(selection.forget([42])).toEqual([42]);
    expect(selection.count()).toBe(0);
    expect(localStorage.getItem('medicine-platform.compare-candidate-ids')).toBeNull();
  });

  it('reports nothing removed when every id is still known', () => {
    const selection = TestBed.inject(CandidateSelectionService);
    selection.toggle(compound);

    expect(selection.forget([999])).toEqual([]);
    expect(selection.ids()).toEqual([42]);
  });
});
