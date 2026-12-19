import { defineConfig } from 'vitest/config';

// Loaded by the Angular unit-test builder (angular.json: runnerConfig). The files
// measured are set there (coverageInclude), because the builder rewrites coverage
// paths. The threshold only applies with --coverage, which `npm run test:coverage`
// and CI pass.
export default defineConfig({
  test: {
    coverage: {
      // Spec item E4: line coverage of src/app/core at least 70 %.
      thresholds: { lines: 70 },
    },
  },
});
