import type {
  PortalAudienceOrgOptionView,
  PortalPresetFilterItem,
  PortalWidgetVisibility,
} from './types.ts';

export interface OrgTreeNode {
  value: string;
  title: string;
  children: OrgTreeNode[];
}

export const FILTER_OPERATORS = [
  {value: 'EQ', label: '等于 (=)'},
  {value: 'NE', label: '不等于 (!=)'},
  {value: 'CONTAINS', label: '包含 (LIKE)'},
  {value: 'IN', label: '属于 (IN)'},
  {value: 'GT', label: '大于 (>)'},
  {value: 'GTE', label: '大于等于 (>=)'},
  {value: 'LT', label: '小于 (<)'},
  {value: 'LTE', label: '小于等于 (<=)'},
  {value: 'IS_NULL', label: '为空'},
  {value: 'IS_NOT_NULL', label: '不为空'},
] as const;

export const TONE_OPTIONS = [
  {value: 'PRIMARY', label: '主题蓝'},
  {value: 'SUCCESS', label: '成功绿'},
  {value: 'WARNING', label: '警示橙'},
  {value: 'DANGER', label: '风险红'},
  {value: 'PURPLE', label: '商务紫'},
] as const;

export const V2_CONFIGURABLE_WIDGET_TYPES = new Set([
  'workflow.approval-center',
  'app.form-quick-create',
  'app.metric-card',
  'layout.tabs',
  'ai.assistant-entry',
  'ai.agent-chat',
  'content.banner-carousel',
  'content.announcements',
  'content.policies',
  'content.news-feed',
  'personal.schedule-agenda',
  'contacts.team-directory',
  'storage.featured-docs',
  'ops.admin-health',
  'extension.trusted-embed',
]);

export function buildOrgTree(orgs: readonly PortalAudienceOrgOptionView[]): OrgTreeNode[] {
  const byId = new Map<string, OrgTreeNode>();
  for (const org of orgs) {
    byId.set(org.id, {value: org.id, title: org.name, children: []});
  }
  const roots: OrgTreeNode[] = [];
  for (const org of orgs) {
    const node = byId.get(org.id)!;
    if (org.parentId && byId.has(org.parentId)) {
      byId.get(org.parentId)!.children.push(node);
    } else {
      roots.push(node);
    }
  }
  return roots;
}

export function formatTargetKey(applicationId: unknown, pageId: unknown): string | undefined {
  const app = typeof applicationId === 'string' ? applicationId.trim() : '';
  const page = typeof pageId === 'string' ? pageId.trim() : '';
  return app && page ? `${app}::${page}` : undefined;
}

export function parseTargetKey(value: unknown): {applicationId: string; pageId: string} | null {
  if (typeof value !== 'string') return null;
  const sep = value.indexOf('::');
  if (sep <= 0) return null;
  const applicationId = value.slice(0, sep).trim();
  const pageId = value.slice(sep + 2).trim();
  if (!applicationId || !pageId) return null;
  return {applicationId, pageId};
}

export function parseAllowedHostsInput(raw: string): string[] {
  const seen = new Set<string>();
  const result: string[] = [];
  for (const item of raw.split(/[,，\s]+/)) {
    const host = item.trim().toLowerCase();
    if (host && !seen.has(host)) {
      seen.add(host);
      result.push(host);
    }
  }
  return result;
}

export function parseQuickPromptsInput(raw: string, max = 8): string[] {
  return raw
    .split('\n')
    .map(line => line.trim())
    .filter(Boolean)
    .slice(0, Math.max(0, max));
}

export function clampNumericConfig(value: unknown, fallback: number, min: number, max: number): number {
  if (typeof value !== 'number' || !Number.isFinite(value)) return fallback;
  return Math.max(min, Math.min(max, value));
}

export function normalizePresetFilters(raw: unknown, max = 5): PortalPresetFilterItem[] {
  if (!Array.isArray(raw)) return [];
  const validOps = new Set<string>(FILTER_OPERATORS.map(op => op.value));
  const result: PortalPresetFilterItem[] = [];
  for (const entry of raw) {
    if (!entry || typeof entry !== 'object') continue;
    const item = entry as Partial<PortalPresetFilterItem>;
    const field = typeof item.field === 'string' ? item.field.trim() : '';
    const operator = typeof item.operator === 'string' && validOps.has(item.operator) ? item.operator : 'EQ';
    const isNullOp = operator === 'IS_NULL' || operator === 'IS_NOT_NULL';
    result.push({
      field,
      operator,
      ...(isNullOp ? {} : {value: typeof item.value === 'string' ? item.value : ''}),
    });
    if (result.length >= max) break;
  }
  return result;
}

export function normalizeWidgetVisibility(
  next: PortalWidgetVisibility,
): PortalWidgetVisibility | null {
  const roleAuthorities = (next.roleAuthorities ?? []).map(r => r.trim()).filter(Boolean);
  const departmentIds = (next.departmentIds ?? []).map(d => d.trim()).filter(Boolean);
  const effectiveFrom = next.effectiveFrom?.trim() || null;
  const effectiveTo = next.effectiveTo?.trim() || null;
  const empty =
    roleAuthorities.length === 0 &&
    departmentIds.length === 0 &&
    !effectiveFrom &&
    !effectiveTo;
  if (empty) return null;
  return {
    roleAuthorities,
    departmentIds,
    includeSubDepartments: next.includeSubDepartments ?? true,
    effectiveFrom,
    effectiveTo,
  };
}

export type TrustedEmbedValidationResult =
  | 'ok'
  | 'missing_url'
  | 'invalid_url'
  | 'must_be_https'
  | 'missing_allowlist'
  | 'host_not_allowed';

export function validateTrustedEmbedConfig(
  config: Record<string, unknown> | null | undefined,
): TrustedEmbedValidationResult {
  const url = typeof config?.url === 'string' ? config.url.trim() : '';
  const hosts = Array.isArray(config?.allowedHosts)
    ? config.allowedHosts.map(h => String(h).trim().toLowerCase()).filter(Boolean)
    : [];
  if (!url) return 'missing_url';
  let parsed: URL;
  try {
    parsed = new URL(url);
  } catch {
    return 'invalid_url';
  }
  if (parsed.protocol !== 'https:') return 'must_be_https';
  if (hosts.length === 0) return 'missing_allowlist';
  const host = parsed.hostname.toLowerCase();
  const matched = hosts.some(allowed =>
    allowed.startsWith('*.')
      ? host === allowed.slice(2) || host.endsWith(allowed.slice(1))
      : host === allowed,
  );
  return matched ? 'ok' : 'host_not_allowed';
}

export type TabContainerValidationResult = 'ok' | 'empty_tabs' | 'nested_tabs_forbidden';

export function validateTabContainerConfig(
  config: Record<string, unknown> | null | undefined,
): TabContainerValidationResult {
  const tabs = Array.isArray(config?.tabs) ? config.tabs : [];
  if (tabs.length === 0) return 'empty_tabs';
  for (const tab of tabs) {
    if (!tab || typeof tab !== 'object') continue;
    const item = tab as {widgetType?: unknown; widget?: {widgetType?: unknown}};
    const childType = item.widgetType ?? item.widget?.widgetType;
    if (childType === 'layout.tabs') {
      return 'nested_tabs_forbidden';
    }
  }
  return 'ok';
}
