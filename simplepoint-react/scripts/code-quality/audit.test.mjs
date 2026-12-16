import assert from 'node:assert/strict';
import test from 'node:test';
import {analyzeSource, runCodeQualityAudit} from './audit.mjs';

test('forbids dangerouslySetInnerHTML', () => {
  const result = analyzeSource({
    file: 'libs/demo/Bad.tsx',
    source: 'export function Bad({html}: {html: string}) { return <div dangerouslySetInnerHTML={{__html: html}} />; }',
  });
  assert.equal(result.issues.some(i => i.rule === 'no-dangerously-set-inner-html'), true);
});

test('flags hooks called inside branches, loops, and nested callbacks while allowing top-level hooks', () => {
  const ok = analyzeSource({
    file: 'libs/demo/Good.tsx',
    source: `
      import {useEffect, useState} from 'react';
      export function Good() {
        const [v, setV] = useState(0);
        useEffect(() => { setV(1); }, []);
        return <div>{v}</div>;
      }
    `,
  });
  assert.deepEqual(ok.issues, []);

  const conditional = analyzeSource({
    file: 'libs/demo/Cond.tsx',
    source: `
      export function Cond({flag}: {flag: boolean}) {
        if (flag) { useState(0); }
        return null;
      }
    `,
  });
  assert.equal(conditional.issues.some(i => i.rule === 'rules-of-hooks'), true);

  const nested = analyzeSource({
    file: 'libs/demo/Nested.tsx',
    source: `
      export function Nested() {
        const handler = () => { useEffect(() => {}, []); };
        return <div onClick={handler} />;
      }
    `,
  });
  assert.equal(nested.issues.some(i => i.rule === 'rules-of-hooks'), true);
});

test('requires explanatory comment inside empty catch blocks', () => {
  const bad = analyzeSource({
    file: 'libs/demo/EmptyCatch.ts',
    source: 'export function run() { try { doWork(); } catch {} }',
  });
  assert.equal(bad.issues.some(i => i.rule === 'no-uncommented-empty-catch'), true);

  const good = analyzeSource({
    file: 'libs/demo/CommentedCatch.ts',
    source: 'export function run() { try { doWork(); } catch { /* Best-effort telemetry */ } }',
  });
  assert.deepEqual(good.issues, []);
});

test('enforces explicit any, @ts-* suppression budgets, and file line ceiling', () => {
  const sources = [
    {
      file: 'libs/demo/Types.ts',
      source: '// @ts-ignore\nexport const x: any = 1;\nexport const y: any = 2;\n',
    },
  ];
  const failing = runCodeQualityAudit({
    sources,
    budget: {maxFileLines: 2, explicitAnyByFile: {'libs/demo/Types.ts': 1}, tsSuppressionsByFile: {}},
  });
  const rules = new Set(failing.issues.map(i => i.rule));
  assert.equal(rules.has('max-file-lines'), true);
  assert.equal(rules.has('no-explicit-any'), true);
  assert.equal(rules.has('no-ts-suppression'), true);

  const passing = runCodeQualityAudit({
    sources,
    budget: {
      maxFileLines: 100,
      explicitAnyByFile: {'libs/demo/Types.ts': 2},
      tsSuppressionsByFile: {'libs/demo/Types.ts': 1},
    },
  });
  assert.deepEqual(passing.issues, []);
});
