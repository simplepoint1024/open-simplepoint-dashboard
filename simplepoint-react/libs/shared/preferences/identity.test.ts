import {describe, expect, it} from 'vitest';
import {tablePreferenceIdentity} from './identity';

describe('tablePreferenceIdentity', () => {
  it('prefers explicit resource identity and derives automatic identity from route and columns', () => {
    expect(tablePreferenceIdentity('users.table', '/users', 'name,email')).toBe('users.table');
    expect(tablePreferenceIdentity(undefined, '/users', 'name,email')).toBe('auto.["/users","name,email"]');
  });
});
