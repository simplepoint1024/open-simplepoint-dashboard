import assert from 'node:assert/strict';
import test from 'node:test';
import {auditWorkspaceArchitecture, findCycles} from './audit.mjs';

test('forbids libs importing from modules via package name or relative path', () => {
  const {issues} = auditWorkspaceArchitecture([
    {
      file: 'libs/components/Widget/index.tsx',
      source: `
        import {foo} from '@simplepoint/common/api';
        import {bar} from '../../../modules/simplepoint-app/src/utils';
        export const Widget = () => String(foo) + String(bar);
      `,
    },
  ]);
  const rules = issues.map(item => item.rule);
  assert.deepEqual(rules, ['no-lib-to-module-import', 'no-lib-to-module-import']);
});

test('forbids cross-module sibling imports while permitting audited host->mocks edge', () => {
  const {issues} = auditWorkspaceArchitecture([
    {
      file: 'modules/simplepoint-common/src/views/Demo.tsx',
      source: `import {x} from '../../../simplepoint-app/src/helper'; export const D = () => x;`,
    },
    {
      file: 'modules/simplepoint-host/src/bootstrap.tsx',
      source: `export async function boot() { return import('../../mocks'); }`,
    },
  ]);
  assert.equal(issues.length, 1);
  assert.equal(issues[0].rule, 'no-cross-remote-import');
});

test('forbids raw fetch() inside business views while allowing @simplepoint/shared/api', () => {
  const {issues} = auditWorkspaceArchitecture([
    {
      file: 'modules/simplepoint-common/src/views/demo/index.tsx',
      source: `
        export async function bad() {
          await fetch('/api/foo');
          await window.fetch('/api/bar');
        }
      `,
    },
    {
      file: 'libs/shared/api/client.ts',
      source: `export async function request(url: string) { return fetch(url); }`,
    },
  ]);
  assert.equal(issues.length, 2);
  assert.ok(issues.every(item => item.rule === 'no-raw-fetch-in-views'));
});

test('detects circular package dependencies and circular libs/shared file imports', () => {
  const {issues} = auditWorkspaceArchitecture([
    {file: 'libs/shared/a.ts', source: `import {b} from './b'; export const a = b + 1;`},
    {file: 'libs/shared/b.ts', source: `import {a} from './a'; export const b = a + 1;`},
    {file: 'libs/shared/bridge.ts', source: `import {c} from '@simplepoint/components/x'; export const br = c;`},
    {file: 'libs/components/x.ts', source: `import {br} from '@simplepoint/shared/bridge'; export const c = br;`},
  ]);
  const rules = new Set(issues.map(item => item.rule));
  assert.ok(rules.has('no-shared-file-cycle'));
  assert.ok(rules.has('no-package-cycle'));
});

test('findCycles deduplicates rotated representations of the same cycle', () => {
  const graph = new Map([
    ['a', new Set(['b'])],
    ['b', new Set(['c'])],
    ['c', new Set(['a'])],
  ]);
  const cycles = findCycles(graph);
  assert.deepEqual(cycles, [['a', 'b', 'c', 'a']]);
});
