import {QueryClient} from '@tanstack/react-query';
import {afterEach, beforeEach, describe, expect, it} from 'vitest';
import {setStoredContextId, setStoredRoleId, setStoredTenantId} from './contextId';
import {type PermissionCatalog, permissionCatalogKey, permissionCatalogSeed} from './permissionCatalog';
import {type QueryScope, scopedQueryKey} from './queryScope';

describe('permissionCatalogSeed', () => {
  let client: QueryClient;
  const scope: QueryScope = ['tenant-1', 'role-1', 'ctx-1'];

  beforeEach(() => {
    localStorage.clear();
    setStoredTenantId('tenant-1');
    setStoredRoleId('role-1', 'tenant-1');
    setStoredContextId('ctx-1', 'tenant-1', 'role-1');
    client = new QueryClient();
  });

  afterEach(() => {
    client.clear();
    localStorage.clear();
  });

  it('returns empty seed when resourceCode is missing or scope does not match active snapshot', () => {
    expect(permissionCatalogSeed(client, scope, undefined)).toEqual({});
    expect(permissionCatalogSeed(client, scope, '')).toEqual({});
    expect(permissionCatalogSeed(client, ['tenant-2', 'role-1', 'ctx-1'], 'users.view')).toEqual({});
  });

  it('returns empty seed when full snapshot is absent, not successful, or missing the resource', () => {
    expect(permissionCatalogSeed(client, scope, 'users.view')).toEqual({});

    const key = scopedQueryKey(scope, permissionCatalogKey);
    client.setQueryData<PermissionCatalog>(key, {
      'roles.view': {models: [{properties: {}}]},
    });

    expect(permissionCatalogSeed(client, scope, 'users.view')).toEqual({});
    // Prototype property names must never be treated as catalog entries
    expect(permissionCatalogSeed(client, scope, 'toString')).toEqual({});
  });

  it('derives a single-resource initialData seed with preserved dataUpdatedAt from the full scoped catalog', () => {
    const usersPage = {
      models: [
        {
          properties: {
            name: {type: 'string', title: 'Name', operators: ['EQ'], values: []},
          },
        },
      ],
    };
    const key = scopedQueryKey(scope, permissionCatalogKey);
    client.setQueryData<PermissionCatalog>(
      key,
      {'users.view': usersPage},
      {updatedAt: 1_700_000_000_000},
    );

    const seed = permissionCatalogSeed(client, scope, 'users.view');
    expect(seed).toEqual({
      initialData: {'users.view': usersPage},
      initialDataUpdatedAt: 1_700_000_000_000,
    });
  });
});
