import {hasOwn} from '@simplepoint/shared/utils/hasOwn';

/** Host-owned pages are resolved locally; they must never enter remote prefetch. */
const hostComponents = {
  'host/Home': 'home',
  'host/TenantResources': 'resources',
  'host/TenantPackages': 'packages',
  'host/TenantSettings': 'settings',
} as const;

export function resolveHostComponent(spec?: string): 'home' | 'resources' | 'packages' | 'settings' | undefined {
  return spec && hasOwn(hostComponents, spec)
    ? hostComponents[spec as keyof typeof hostComponents]
    : undefined;
}
