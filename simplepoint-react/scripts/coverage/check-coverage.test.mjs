import assert from 'node:assert/strict';
import test from 'node:test';
import {
  evaluateDiffCoverage,
  evaluateScopeRules,
  extractLineHits,
  parseChangedLinesFromDiff,
} from './check-coverage.mjs';

const sampleCoverage = {
  '/repo/simplepoint-react/libs/shared/math.ts': {
    statementMap: {
      '0': {start: {line: 2, column: 0}, end: {line: 2, column: 20}},
      '1': {start: {line: 4, column: 0}, end: {line: 4, column: 20}},
      '2': {start: {line: 6, column: 0}, end: {line: 6, column: 20}},
    },
    s: {'0': 1, '1': 1, '2': 0},
    b: {'0': [1, 0]},
  },
};

test('extractLineHits maps statement start lines to max execution count', () => {
  const hits = extractLineHits(sampleCoverage['/repo/simplepoint-react/libs/shared/math.ts']);
  assert.equal(hits.get(2), 1);
  assert.equal(hits.get(4), 1);
  assert.equal(hits.get(6), 0);
  assert.equal(hits.has(3), false);
});

test('parseChangedLinesFromDiff extracts added/modified line numbers per file', () => {
  const diff = [
    'diff --git a/simplepoint-react/libs/shared/math.ts b/simplepoint-react/libs/shared/math.ts',
    '--- a/simplepoint-react/libs/shared/math.ts',
    '+++ b/simplepoint-react/libs/shared/math.ts',
    '@@ -1,0 +2,3 @@',
    '+const a = 1;',
    '+// comment',
    '+const b = 2;',
    '@@ -5,0 +6 @@',
    '+const c = 3;',
  ].join('\n');
  const changed = parseChangedLinesFromDiff(diff);
  assert.deepEqual([...changed.get('simplepoint-react/libs/shared/math.ts')], [2, 3, 4, 6]);
});

test('evaluateDiffCoverage counts only executable changed lines and reports missed coordinates', () => {
  const changed = new Map([['simplepoint-react/libs/shared/math.ts', new Set([2, 3, 4, 6])]]);
  const stats = evaluateDiffCoverage(sampleCoverage, '/repo', changed);
  assert.equal(stats.executable, 3);
  assert.equal(stats.covered, 2);
  assert.deepEqual(stats.missed, ['simplepoint-react/libs/shared/math.ts:6']);
});

test('evaluateScopeRules enforces both floor and ratchet baselines', () => {
  const {failures} = evaluateScopeRules(sampleCoverage, '/repo/simplepoint-react', {
    ratchetTolerancePct: 0.2,
    scopes: [
      {
        id: 'libs/shared',
        tier: 'Tier-1',
        prefixes: ['libs/shared/'],
        floorLines: 70,
        ratchetLines: 75,
        floorBranches: 40,
        ratchetBranches: 50,
      },
    ],
  });
  assert.equal(failures.length, 1);
  assert.match(failures[0], /line coverage 66\.7% .* below minimum 74\.8%/);
});
