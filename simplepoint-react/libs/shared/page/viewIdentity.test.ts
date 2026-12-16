import {describe, expect, it} from 'vitest';
import {
  PAGE_VIEW_PARAMETER,
  pageRoutePath,
  pageTabIdentity,
  pageViewLocation,
  pageViewSelection,
} from './viewIdentity';

describe('viewIdentity', () => {
  describe('pageRoutePath', () => {
    it('strips leading hash, query params, and fragments, defaulting to /', () => {
      expect(pageRoutePath(undefined)).toBe('/');
      expect(pageRoutePath('   ')).toBe('/');
      expect(pageRoutePath('#/users/list?page=2#top')).toBe('/users/list');
      expect(pageRoutePath('/workflow/tasks?status=open')).toBe('/workflow/tasks');
    });
  });

  describe('pageViewSelection', () => {
    it('returns none when location has no query string or no sp-view parameter', () => {
      expect(pageViewSelection('/users')).toEqual({state: 'none'});
      expect(pageViewSelection('/users?page=1&sort=asc')).toEqual({state: 'none'});
    });

    it('returns view with cloned identity for a valid sp-view payload', () => {
      const payload = JSON.stringify({version: 1, kind: 'record.detail', identity: ['row-1', 'sub_2']});
      const url = `#/users?${new URLSearchParams({[PAGE_VIEW_PARAMETER]: payload})}#ignored`;
      expect(pageViewSelection(url)).toEqual({
        state: 'view',
        view: {version: 1, kind: 'record.detail', identity: ['row-1', 'sub_2']},
      });
    });

    it('returns invalid for duplicate, oversized, malformed, or schema-violating sp-view parameters', () => {
      const valid = JSON.stringify({version: 1, kind: 'detail', identity: ['1']});
      // Duplicate parameters
      expect(
        pageViewSelection(`/users?${PAGE_VIEW_PARAMETER}=${encodeURIComponent(valid)}&${PAGE_VIEW_PARAMETER}=${encodeURIComponent(valid)}`),
      ).toEqual({state: 'invalid'});

      // Oversized (> 1024)
      expect(
        pageViewSelection(`/users?${PAGE_VIEW_PARAMETER}=${'a'.repeat(1025)}`),
      ).toEqual({state: 'invalid'});

      // Malformed JSON
      expect(pageViewSelection(`/users?${PAGE_VIEW_PARAMETER}=not-json`)).toEqual({state: 'invalid'});

      const invalidPayloads: unknown[] = [
        null,
        [],
        'str',
        {version: 2, kind: 'detail', identity: ['1']},
        {version: 1, kind: 'detail', identity: ['1'], extra: true},
        {version: 1, kind: 'UPPER', identity: ['1']},
        {version: 1, kind: 'detail', identity: []},
        {version: 1, kind: 'detail', identity: ['1', '2', '3', '4', '5', '6', '7']},
        {version: 1, kind: 'detail', identity: ['bad/char']},
        {version: 1, kind: 'detail', identity: [123]},
      ];
      for (const bad of invalidPayloads) {
        const qs = new URLSearchParams({[PAGE_VIEW_PARAMETER]: JSON.stringify(bad)});
        expect(pageViewSelection(`/users?${qs}`)).toEqual({state: 'invalid'});
      }
    });
  });

  describe('pageViewLocation and pageTabIdentity', () => {
    it('builds canonical view URLs and rejects invalid routes or views', () => {
      const view = {version: 1 as const, kind: 'wf.instance', identity: ['inst-1']};
      const location = pageViewLocation('/workflow/instances', view);
      expect(pageViewSelection(location)).toEqual({state: 'view', view});
      expect(pageTabIdentity(location)).toBe(location);

      expect(() => pageViewLocation('no-leading-slash', view)).toThrow('Invalid page view identity');
      expect(() => pageViewLocation('//evil.com/path', view)).toThrow('Invalid page view identity');
      expect(() => pageViewLocation('/bad path', view)).toThrow('Invalid page view identity');
      expect(() => pageViewLocation('/ok', {version: 1, kind: 'INVALID', identity: ['1']})).toThrow(
        'Invalid page view identity',
      );
    });

    it('derives stable tab identities for ordinary, invalid, and valid view links', () => {
      expect(pageTabIdentity('/users?page=2')).toBe('/users');
      expect(pageTabIdentity(`/users?${PAGE_VIEW_PARAMETER}=broken`)).toBe(`/users?${PAGE_VIEW_PARAMETER}=invalid`);
    });
  });
});
