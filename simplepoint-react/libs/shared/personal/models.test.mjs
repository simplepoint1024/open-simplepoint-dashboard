import assert from 'node:assert/strict';
import {test} from 'node:test';
import {isAuthorizedInternalPath, personalItemIdFromPath, safePersonalPath} from './models.ts';

test('business links accept only same-origin router paths', () => {
  assert.equal(safePersonalPath('/my/items?item=a'), true);
  assert.equal(safePersonalPath('/workflow/task/1'), true);
  for (const path of [null, undefined, '', 'javascript:alert(1)', 'https://example.com', '//example.com', '/\\example.com', '/x\n', '/x\u007f']) {
    assert.equal(safePersonalPath(path), false, String(path));
  }
});

test('personalItemIdFromPath extracts legacy personal item links only', () => {
  assert.equal(personalItemIdFromPath('/my/items?item=item-123'), 'item-123');
  assert.equal(personalItemIdFromPath('/my/items/?legacy=1&item=item-456#detail'), 'item-456');
  assert.equal(personalItemIdFromPath('/my/items?instance=flow-1'), null);
  assert.equal(personalItemIdFromPath('/my/items?item=   '), null);
  assert.equal(personalItemIdFromPath('/my/todos?item=item-123'), null);
  assert.equal(personalItemIdFromPath('//evil.test/my/items?item=item-123'), null);
  assert.equal(personalItemIdFromPath(null), null);
});

test('isAuthorizedInternalPath guards against dead routes in non-tenant workspaces', () => {
  const platformPaths = new Set(['/dashboard', '/my/messages', '/profile', '/settings']);
  const tenantPaths = new Set(['/dashboard', '/my/items', '/my/todos', '/my/messages']);
  assert.equal(isAuthorizedInternalPath('/my/items?item=abc', platformPaths), false);
  assert.equal(isAuthorizedInternalPath('/my/todos?task=1&instance=2', platformPaths), false);
  assert.equal(isAuthorizedInternalPath('/my/messages?id=msg-1', platformPaths), true);
  assert.equal(isAuthorizedInternalPath('/my/items?item=abc', tenantPaths), true);
  assert.equal(isAuthorizedInternalPath('/my/items/?item=abc#top', tenantPaths), true);
  assert.equal(isAuthorizedInternalPath('/my/items?item=abc', undefined), true);
  assert.equal(isAuthorizedInternalPath('https://example.com', tenantPaths), false);
});
