import {describe, expect, it} from 'vitest';
import {classifySessionProbeResponse, isAuthenticationRedirectResponse} from './sessionProbe';

function makeResponse(overrides: Partial<{
  headers: HeadersInit;
  ok: boolean;
  redirected: boolean;
  status: number;
  type: ResponseType;
  url: string;
}> = {}) {
  return {
    headers: new Headers(overrides.headers ?? {}),
    ok: overrides.ok ?? true,
    redirected: overrides.redirected ?? false,
    status: overrides.status ?? 200,
    type: overrides.type ?? ('basic' as ResponseType),
    url: overrides.url ?? 'http://localhost/userinfo',
  };
}

describe('sessionProbe', () => {
  describe('isAuthenticationRedirectResponse', () => {
    it('detects opaque redirect responses immediately', () => {
      expect(isAuthenticationRedirectResponse(makeResponse({type: 'opaqueredirect', status: 0, ok: false}))).toBe(true);
    });

    it('returns false for non-redirected non-3xx responses', () => {
      expect(isAuthenticationRedirectResponse(makeResponse({status: 200, redirected: false}))).toBe(false);
      expect(isAuthenticationRedirectResponse(makeResponse({status: 500, ok: false, redirected: false}))).toBe(false);
    });

    it('detects redirects to login or oauth2 authorization paths', () => {
      expect(
        isAuthenticationRedirectResponse(makeResponse({redirected: true, url: 'http://localhost/login'})),
      ).toBe(true);
      expect(
        isAuthenticationRedirectResponse(
          makeResponse({redirected: true, url: 'http://localhost/oauth2/authorization/github'}),
        ),
      ).toBe(true);
      expect(
        isAuthenticationRedirectResponse(makeResponse({status: 302, ok: false, url: 'http://localhost/oauth2/authorize'})),
      ).toBe(true);
    });

    it('falls back to text/html content-type detection on redirected responses or malformed URLs', () => {
      expect(
        isAuthenticationRedirectResponse(
          makeResponse({
            redirected: true,
            url: 'http://localhost/sso/portal',
            headers: {'content-type': 'text/html; charset=utf-8'},
          }),
        ),
      ).toBe(true);

      expect(
        isAuthenticationRedirectResponse(
          makeResponse({
            redirected: true,
            url: 'http://localhost/api/v2/userinfo',
            headers: {'content-type': 'application/json'},
          }),
        ),
      ).toBe(false);

      expect(
        isAuthenticationRedirectResponse(
          makeResponse({
            redirected: true,
            url: 'http://[::1',
            headers: {'content-type': 'text/html'},
          }),
          'not a valid origin',
        ),
      ).toBe(true);
    });
  });

  describe('classifySessionProbeResponse', () => {
    it('classifies 401, 403, auth redirects, and HTML 200 responses as inactive', () => {
      expect(classifySessionProbeResponse(makeResponse({status: 401, ok: false}))).toBe('inactive');
      expect(classifySessionProbeResponse(makeResponse({status: 403, ok: false}))).toBe('inactive');
      expect(
        classifySessionProbeResponse(makeResponse({type: 'opaqueredirect', status: 0, ok: false})),
      ).toBe('inactive');
      expect(
        classifySessionProbeResponse(
          makeResponse({status: 200, ok: true, headers: {'content-type': 'Text/HTML; charset=utf-8'}}),
        ),
      ).toBe('inactive');
    });

    it('classifies server/transient non-ok responses as unknown', () => {
      expect(classifySessionProbeResponse(makeResponse({status: 500, ok: false}))).toBe('unknown');
      expect(classifySessionProbeResponse(makeResponse({status: 503, ok: false}))).toBe('unknown');
    });

    it('classifies ok non-HTML responses as active', () => {
      expect(
        classifySessionProbeResponse(
          makeResponse({status: 200, ok: true, headers: {'content-type': 'application/json'}}),
        ),
      ).toBe('active');
      expect(classifySessionProbeResponse(makeResponse({status: 200, ok: true}))).toBe('active');
    });
  });
});
