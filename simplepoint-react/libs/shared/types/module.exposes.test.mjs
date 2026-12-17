import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import test from 'node:test';
import {collectPageExposes} from './module.exposes.ts';

for (const [module, service, contribution, project] of [
  ['common', 'common', 'common-ui', 'simplepoint-plugin-common-ui'],
  ['audit', 'auditing', 'auditing-http', 'simplepoint-plugins-auditing/simplepoint-plugin-auditing-http'],
  ['dna', 'dna', 'dna-http', 'simplepoint-plugin-dna/simplepoint-plugin-dna-http'],
  ['ai', 'ai', 'ai-http', 'simplepoint-plugin-ai/simplepoint-plugin-ai-http'],
  ['app', 'app', 'app-http', 'simplepoint-plugin-app/simplepoint-plugin-app-http'],
  ['workflow', 'workflow', 'workflow-http', 'simplepoint-plugin-workflow/simplepoint-plugin-workflow-http'],
  ['scheduler', 'scheduler', 'scheduler-http', 'simplepoint-plugin-scheduler/simplepoint-plugin-scheduler-http'],
]) {
  test(`${service}: every declared backend route remains exposed; private drawers do not`, () => {
    const directory = fileURLToPath(new URL(`../../../modules/simplepoint-${module}/`, import.meta.url));
    const exposes = collectPageExposes(directory);
    const resources = JSON.parse(readFileSync(new URL(`../../../../simplepoint-plugins/${project}/src/main/resources/META-INF/simplepoint/modules/${contribution}/resources.json`, import.meta.url)));
    const walk = value => {
      if (!value || typeof value !== 'object') return;
      if (typeof value.component === 'string' && value.component.startsWith(`${service}/`)) {
        assert.ok(exposes[`./${value.component.slice(service.length + 1)}`], value.component);
      }
      Object.values(value).forEach(walk);
    };
    walk(resources);
    assert.ok(Object.keys(exposes).length > 0);
    assert.ok(Object.keys(exposes).every(key => !/\/(config|components)\//.test(key)));
    if (service === 'ai') {
      assert.equal(Object.keys(exposes).length, 15);
      assert.ok(Object.keys(exposes).every(key => !/\/(Skills|Agents|Workflows)(\/|$)/.test(key)));
    }
  });
}
