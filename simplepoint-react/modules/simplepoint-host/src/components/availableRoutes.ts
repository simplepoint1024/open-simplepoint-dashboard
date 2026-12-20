import {parseComponent} from '../utils/parseComponent.ts';

type RoutableNode = {
  path?: string;
  component?: string;
  disabled?: boolean;
  routeKind?: string;
  requireOrgTenant?: boolean;
  children?: RoutableNode[];
};

const STATIC_AVAILABLE_PATHS = [
  '/dashboard',
  '/profile',
  '/settings',
  '/tenant',
  '/m',
];

function normalizeRoutePath(path: string): string {
  const base = path.trim().replace(/^#/, '').split(/[?#]/, 1)[0] || '/';
  return base.length > 1 ? base.replace(/\/+$/, '') : base;
}

/** Collects every internal route path currently resolvable by RouteRenderer without hitting 404. */
export function collectAvailablePaths(
  leafRoutes: readonly RoutableNode[],
  tenantType?: 'SYSTEM' | 'PLATFORM' | 'PERSONAL' | 'ORGANIZATION',
): ReadonlySet<string> {
  const paths = new Set<string>(STATIC_AVAILABLE_PATHS);
  for (const route of leafRoutes) {
    if (!route.path || route.disabled) continue;
    if (route.requireOrgTenant && tenantType === 'PERSONAL') continue;
    if (parseComponent(route.component).type === 'external') continue;
    paths.add(normalizeRoutePath(route.path));
  }
  return paths;
}
