import assert from 'node:assert/strict';
import test from 'node:test';
import {resolveHostComponent} from './hostComponent.ts';
test('explicit host page identities use the local registry', () => {
  assert.equal(resolveHostComponent('host/Home'),'home');
  assert.equal(resolveHostComponent('host/TenantResources'),'resources');
  assert.equal(resolveHostComponent('host/TenantPackages'),'packages');
  assert.equal(resolveHostComponent('host/TenantSettings'),'settings');
  assert.equal(resolveHostComponent('host/TenantHome'),undefined);
  assert.equal(resolveHostComponent('common/Resources'),undefined);
  assert.equal(resolveHostComponent('host/Unknown'),undefined);
  assert.equal(resolveHostComponent('__proto__'),undefined);
});
