import {parseComponent} from '../utils/parseComponent.ts';
import {AI_WORKBENCH_ROOT_PATH, LEGACY_AI_WORKSPACE_PATH} from './legacyAiWorkspace.ts';
import {LEGACY_WORKFLOW_INSTANCES, LEGACY_WORKFLOW_TASKS, resolveWorkflowTargets} from './legacyWorkflow.ts';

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
  AI_WORKBENCH_ROOT_PATH,
  LEGACY_AI_WORKSPACE_PATH,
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
  const workflowTargets = resolveWorkflowTargets(leafRoutes);
  if (workflowTargets.tasks) paths.add(LEGACY_WORKFLOW_TASKS);
  if (workflowTargets.items || workflowTargets.management) paths.add(LEGACY_WORKFLOW_INSTANCES);
  for (const route of leafRoutes) {
    if (!route.path || route.disabled) continue;
    if (route.requireOrgTenant && tenantType === 'PERSONAL') continue;
    if (parseComponent(route.component).type === 'external') continue;
    paths.add(normalizeRoutePath(route.path));
  }
  return paths;
}
