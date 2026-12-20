import assert from 'node:assert/strict';
import {test} from 'node:test';
import {collectAvailablePaths} from './availableRoutes.ts';

test('platform workspace routes expose messages without tenant-only /my/items or /my/todos', () => {
  const paths = collectAvailablePaths([
    {path: '/dashboard', component: 'common/Dashboard'},
    {path: '/my/messages', component: 'common/personal/Messages'},
    {path: '/platform/tenants', component: 'common/platform/Tenants'},
    {path: '/docs', component: 'external:https://example.com'},
    {path: '/disabled', component: 'common/Disabled', disabled: true},
  ], 'PLATFORM');
  assert.equal(paths.has('/my/messages'), true);
  assert.equal(paths.has('/platform/tenants'), true);
  assert.equal(paths.has('/my/items'), false);
  assert.equal(paths.has('/my/todos'), false);
  assert.equal(paths.has('/workflow/tasks'), false);
  assert.equal(paths.has('/workflow/instances'), false);
  assert.equal(paths.has('/docs'), false);
  assert.equal(paths.has('/disabled'), false);
});

test('personal workspace blocks requireOrgTenant routes even if present in leafRoutes', () => {
  const paths = collectAvailablePaths([
    {path: '/my/messages', component: 'common/personal/Messages', requireOrgTenant: false},
    {path: '/my/items', component: 'common/personal/Items', requireOrgTenant: true},
  ], 'PERSONAL');
  assert.equal(paths.has('/my/messages'), true);
  assert.equal(paths.has('/my/items'), false);
});

test('organization tenant workspace includes /my/items and /my/todos without legacy workflow aliases', () => {
  const paths = collectAvailablePaths([
    {path: '/my/items', component: 'common/personal/Items', requireOrgTenant: true},
    {path: '/my/todos', component: 'common/personal/Todos', requireOrgTenant: true},
    {path: '/my/messages', component: 'common/personal/Messages', requireOrgTenant: false},
  ], 'ORGANIZATION');
  assert.equal(paths.has('/my/items'), true);
  assert.equal(paths.has('/my/todos'), true);
  assert.equal(paths.has('/workflow/tasks'), false);
  assert.equal(paths.has('/workflow/instances'), false);
});
