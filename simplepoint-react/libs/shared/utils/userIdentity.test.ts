import {describe, expect, it} from 'vitest';
import {userDisplayName, userFullName, type UserIdentity} from './userIdentity.ts';

describe('userFullName and userDisplayName', () => {
  it('returns undefined for null, undefined, or empty identity objects', () => {
    expect(userFullName(null)).toBeUndefined();
    expect(userFullName(undefined)).toBeUndefined();
    expect(userFullName({})).toBeUndefined();
    expect(userDisplayName(null)).toBeUndefined();
    expect(userDisplayName(undefined)).toBeUndefined();
  });

  it('prefers explicit name over structured components and retains family/middle/given order', () => {
    expect(
      userFullName({
        name: '  Full Name  ',
        familyName: 'Family',
        givenName: 'Given',
      }),
    ).toBe('Full Name');

    // Blank explicit name falls back to structured components
    expect(
      userFullName({
        name: '   ',
        familyName: ' Family ',
        middleName: ' Middle ',
        givenName: ' Given ',
      }),
    ).toBe('Family Middle Given');

    expect(
      userFullName({
        familyName: 'Zhang',
        middleName: '   ',
        givenName: 'San',
      }),
    ).toBe('Zhang San');
  });

  it('supports OIDC snake_case claims while letting explicit camelCase clears override stale claims', () => {
    expect(
      userFullName({
        family_name: 'Li',
        middle_name: 'M',
        given_name: 'Si',
      }),
    ).toBe('Li M Si');

    // Explicit camelCase null overrides stale snake_case claim
    expect(
      userDisplayName({
        given_name: 'OldGiven',
        givenName: null,
        email: '  new@example.test  ',
      }),
    ).toBe('new@example.test');
  });

  it('falls back to trimmed email and never exposes nicknames, phones, or internal IDs', () => {
    const withExtraFields = {
      id: 'internal-1',
      nickname: 'Nick',
      phoneNumber: '13800138000',
      email: ' person@example.test ',
    } as UserIdentity;

    expect(userFullName(withExtraFields)).toBeUndefined();
    expect(userDisplayName(withExtraFields)).toBe('person@example.test');
    expect(userDisplayName({...withExtraFields, email: '   '})).toBeUndefined();
    expect(userDisplayName({email: 123 as unknown as string})).toBeUndefined();
  });
});
