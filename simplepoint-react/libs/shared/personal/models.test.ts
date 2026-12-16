import {describe, expect, it} from 'vitest';
import {
  isAuthorizedInternalPath,
  personalApi,
  personalItemIdFromPath,
  safePersonalPath,
} from './models.ts';

describe('personal/models path guards and deep-link helpers', () => {
  it('exposes the personal API base path', () => {
    expect(personalApi).toBe('/common/personal');
  });

  describe('safePersonalPath', () => {
    it('accepts safe same-origin router paths', () => {
      expect(safePersonalPath('/')).toBe(true);
      expect(safePersonalPath('/my/items?item=a')).toBe(true);
      expect(safePersonalPath('/workflow/task/1#details')).toBe(true);
    });

    it('rejects null, empty, external, protocol-relative, backslash, and control-character paths', () => {
      const unsafe = [
        null,
        undefined,
        '',
        'my/items',
        'javascript:alert(1)',
        'https://example.com',
        '//example.com',
        '///evil',
        '/\\example.com',
        '/x\ny',
        '/x\ry',
        '/x\u0000y',
        '/x\u001fy',
        '/x\u007fy',
      ];
      for (const path of unsafe) {
        expect(safePersonalPath(path)).toBe(false);
      }
    });
  });

  describe('isAuthorizedInternalPath', () => {
    it('guards against unsafe paths and routes absent from the active workspace', () => {
      const platformPaths = new Set(['/', '/dashboard', '/my/messages', '/profile', '/settings']);
      const tenantPaths = new Set(['/dashboard', '/my/items', '/my/todos', '/my/messages']);

      expect(isAuthorizedInternalPath('/my/items?item=abc', platformPaths)).toBe(false);
      expect(isAuthorizedInternalPath('/my/todos?task=1&instance=2', platformPaths)).toBe(false);
      expect(isAuthorizedInternalPath('/my/messages?id=msg-1', platformPaths)).toBe(true);
      expect(isAuthorizedInternalPath('/?tab=home', platformPaths)).toBe(true);
      expect(isAuthorizedInternalPath('/#section', platformPaths)).toBe(true);

      expect(isAuthorizedInternalPath('/my/items?item=abc', tenantPaths)).toBe(true);
      expect(isAuthorizedInternalPath('/my/items///?item=abc#top', tenantPaths)).toBe(true);
      expect(isAuthorizedInternalPath('/my/items?item=abc', undefined)).toBe(true);
      expect(isAuthorizedInternalPath('https://example.com', tenantPaths)).toBe(false);
      expect(isAuthorizedInternalPath(null, tenantPaths)).toBe(false);
    });
  });

  describe('personalItemIdFromPath', () => {
    it('extracts trimmed item IDs only from valid /my/items deep links', () => {
      expect(personalItemIdFromPath('/my/items?item=item-123')).toBe('item-123');
      expect(personalItemIdFromPath('/my/items/?legacy=1&item=item-456#detail')).toBe('item-456');
      expect(personalItemIdFromPath('/my/items?item=%20trimmed-id%20')).toBe('trimmed-id');

      expect(personalItemIdFromPath('/my/items')).toBeNull();
      expect(personalItemIdFromPath('/my/items#hash')).toBeNull();
      expect(personalItemIdFromPath('/my/items?instance=flow-1')).toBeNull();
      expect(personalItemIdFromPath('/my/items?item=   ')).toBeNull();
      expect(personalItemIdFromPath('/my/todos?item=item-123')).toBeNull();
      expect(personalItemIdFromPath('//evil.test/my/items?item=item-123')).toBeNull();
      expect(personalItemIdFromPath(null)).toBeNull();
      expect(personalItemIdFromPath(undefined)).toBeNull();
    });
  });
});
