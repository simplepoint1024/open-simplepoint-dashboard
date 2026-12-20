import {
  MAX_PORTAL_WIDGETS,
  PORTAL_CONTRACT_VERSION,
  type ClientType,
  type PortalDocument,
  type PortalPersonalOverlayView,
  type PortalWidgetDefinition,
  type PortalWidgetInstance,
  type SavePersonalOverlayCommand,
} from './types.ts';

export interface PortalHistory {
  past: PortalWidgetInstance[][];
  present: PortalWidgetInstance[];
  future: PortalWidgetInstance[][];
}

export interface PortalDiagnostic {
  widgetId: string;
  widgetTitle: string;
  severity: 'error' | 'warning';
  message: string;
}

export interface PortalErrorEnvelope {
  messageKey?: string;
  message?: string;
}

const HISTORY_LIMIT = 40;

export function createPortalHistory(initial: readonly PortalWidgetInstance[]): PortalHistory {
  return {past: [], present: reindexWidgets(initial), future: []};
}

export function recordPortalHistory(history: PortalHistory, next: readonly PortalWidgetInstance[]): PortalHistory {
  const normalized = reindexWidgets(next);
  const past = [...history.past, history.present].slice(-HISTORY_LIMIT);
  return {past, present: normalized, future: []};
}

export function undoPortalHistory(history: PortalHistory): PortalHistory {
  if (history.past.length === 0) return history;
  const previous = history.past[history.past.length - 1];
  return {
    past: history.past.slice(0, -1),
    present: previous,
    future: [history.present, ...history.future].slice(0, HISTORY_LIMIT),
  };
}

export function redoPortalHistory(history: PortalHistory): PortalHistory {
  if (history.future.length === 0) return history;
  const [next, ...rest] = history.future;
  return {
    past: [...history.past, history.present].slice(-HISTORY_LIMIT),
    present: next,
    future: rest,
  };
}

export function reindexWidgets(widgets: readonly PortalWidgetInstance[]): PortalWidgetInstance[] {
  return widgets.map((widget, index) => ({
    ...widget,
    layout: {
      span: clampSpan(widget.layout?.span ?? 12),
      minHeight: widget.layout?.minHeight ?? null,
      order: index,
    },
    mobile: {
      visible: widget.mobile?.visible ?? true,
      order: widget.mobile?.order ?? index,
      mode: widget.mobile?.mode ?? 'FULL',
    },
    config: {...(widget.config ?? {})},
  }));
}

export function clampSpan(span: number): number {
  if (!Number.isFinite(span)) return 12;
  return Math.max(4, Math.min(24, Math.round(span)));
}

export function nextInstanceId(
  widgetType: string,
  existing: readonly PortalWidgetInstance[],
): string {
  const slug = widgetType.replace(/[^a-zA-Z0-9]+/g, '_').replace(/^_+|_+$/g, '').slice(0, 24) || 'widget';
  const used = new Set(existing.map(w => w.instanceId));
  let idx = existing.length + 1;
  while (used.has(`w_${slug}_${idx}`)) {
    idx += 1;
  }
  return `w_${slug}_${idx}`;
}

export function createInstanceFromDefinition(
  definition: PortalWidgetDefinition,
  existing: readonly PortalWidgetInstance[],
): PortalWidgetInstance {
  const instanceId = nextInstanceId(definition.widgetType, existing);
  return {
    instanceId,
    widgetType: definition.widgetType,
    widgetVersion: definition.version ?? '1',
    title: definition.title,
    titleLocalization: definition.titleLocalization ?? {
      defaultValue: definition.title,
      defaultLocale: 'zh-CN',
      translations: {'zh-CN': definition.title},
    },
    subtitle: null,
    subtitleLocalization: null,
    layout: {
      span: clampSpan(definition.defaultLayout?.span ?? 12),
      minHeight: definition.defaultLayout?.minHeight ?? null,
      order: existing.length,
    },
    mobile: {
      visible: definition.defaultMobile?.visible ?? true,
      order: existing.length,
      mode: definition.defaultMobile?.mode ?? 'FULL',
    },
    locked: false,
    config: {...(definition.defaultConfig ?? {})},
  };
}

export function insertPortalWidget(
  widgets: readonly PortalWidgetInstance[],
  widget: PortalWidgetInstance,
  index?: number,
): PortalWidgetInstance[] {
  if (widgets.length >= MAX_PORTAL_WIDGETS) {
    throw new Error(`单个门户最多配置 ${MAX_PORTAL_WIDGETS} 个区块组件`);
  }
  const copy = [...widgets];
  const at = typeof index === 'number' && index >= 0 && index <= copy.length ? index : copy.length;
  copy.splice(at, 0, widget);
  return reindexWidgets(copy);
}

export function movePortalWidget(
  widgets: readonly PortalWidgetInstance[],
  activeId: string,
  overId: string,
): PortalWidgetInstance[] {
  const from = widgets.findIndex(w => w.instanceId === activeId);
  const to = widgets.findIndex(w => w.instanceId === overId);
  if (from < 0 || to < 0 || from === to) return [...widgets];
  const copy = [...widgets];
  const [item] = copy.splice(from, 1);
  copy.splice(to, 0, item);
  return reindexWidgets(copy);
}

export function updatePortalWidget(
  widgets: readonly PortalWidgetInstance[],
  instanceId: string,
  patch: Partial<PortalWidgetInstance>,
): PortalWidgetInstance[] {
  return reindexWidgets(
    widgets.map(widget => {
      if (widget.instanceId !== instanceId) return widget;
      return {
        ...widget,
        ...patch,
        layout: patch.layout ? {...widget.layout, ...patch.layout} : widget.layout,
        mobile: patch.mobile ? {...widget.mobile, ...patch.mobile} : widget.mobile,
        config: patch.config ? {...patch.config} : widget.config,
      };
    }),
  );
}

export function resizePortalWidget(
  widgets: readonly PortalWidgetInstance[],
  instanceId: string,
  span: number,
): PortalWidgetInstance[] {
  return updatePortalWidget(widgets, instanceId, {
    layout: {
      span: clampSpan(span),
      minHeight: widgets.find(w => w.instanceId === instanceId)?.layout.minHeight ?? null,
      order: widgets.findIndex(w => w.instanceId === instanceId),
    },
  });
}

export function duplicatePortalWidget(
  widgets: readonly PortalWidgetInstance[],
  instanceId: string,
  definition?: PortalWidgetDefinition,
): {widgets: PortalWidgetInstance[]; duplicatedId: string} {
  if (definition && !definition.allowMultiple) {
    throw new Error('该组件在单个门户中仅允许配置一次');
  }
  const index = widgets.findIndex(w => w.instanceId === instanceId);
  if (index < 0) return {widgets: [...widgets], duplicatedId: instanceId};
  const source = widgets[index];
  const duplicatedId = nextInstanceId(source.widgetType, widgets);
  const copy: PortalWidgetInstance = {
    ...source,
    instanceId: duplicatedId,
    title: `${source.title} (副本)`,
    layout: {...source.layout},
    mobile: {...source.mobile, order: widgets.length},
    config: JSON.parse(JSON.stringify(source.config ?? {})) as Record<string, unknown>,
  };
  return {widgets: insertPortalWidget(widgets, copy, index + 1), duplicatedId};
}

export function removePortalWidget(
  widgets: readonly PortalWidgetInstance[],
  instanceId: string,
): PortalWidgetInstance[] {
  return reindexWidgets(widgets.filter(w => w.instanceId !== instanceId));
}

export function diagnosePortalDocument(widgets: readonly PortalWidgetInstance[]): PortalDiagnostic[] {
  const diagnostics: PortalDiagnostic[] = [];
  for (const widget of widgets) {
    const cfg = widget.config ?? {};
    if (widget.widgetType === 'analytics.dashboard' && !String(cfg.dashboardId ?? '').trim()) {
      diagnostics.push({
        widgetId: widget.instanceId,
        widgetTitle: widget.title,
        severity: 'error',
        message: '请选择要嵌入的经营分析驾驶舱',
      });
    }
    if (widget.widgetType === 'analytics.widget-slice' && !String(cfg.dashboardId ?? '').trim()) {
      diagnostics.push({
        widgetId: widget.instanceId,
        widgetTitle: widget.title,
        severity: 'error',
        message: '请选择来源经营分析驾驶舱',
      });
    }
    if (
      widget.widgetType === 'app.form-list' &&
      (!String(cfg.applicationId ?? '').trim() || !String(cfg.pageId ?? '').trim())
    ) {
      diagnostics.push({
        widgetId: widget.instanceId,
        widgetTitle: widget.title,
        severity: 'error',
        message: '请选择已发布的业务应用与表单页面',
      });
    }
    if (widget.widgetType === 'app.metric-card') {
      const appId = String(cfg.applicationId ?? '').trim();
      const pageId = String(cfg.pageId ?? '').trim();
      const agg = String(cfg.aggregation ?? 'COUNT').toUpperCase();
      if (!appId || !pageId) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'error',
          message: '请选择轻量指标卡绑定的业务应用与表单页面',
        });
      } else if (agg !== 'COUNT' && !String(cfg.valueFieldId ?? '').trim()) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'error',
          message: 'SUM/AVG 指标卡必须选择统计数值字段',
        });
      }
    }
    if (widget.widgetType === 'layout.tabs') {
      const tabs = Array.isArray(cfg.tabs) ? cfg.tabs : [];
      if (tabs.length === 0) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'error',
          message: '多页签容器发布前请至少配置 1 个页签子组件',
        });
      }
    }
    if (widget.widgetType === 'extension.trusted-embed') {
      const url = String(cfg.url ?? '').trim();
      const hosts = Array.isArray(cfg.allowedHosts) ? cfg.allowedHosts.filter(Boolean) : [];
      if (!url || !url.toLowerCase().startsWith('https://')) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'error',
          message: '受控外部嵌入必须配置 HTTPS 地址',
        });
      } else if (hosts.length === 0) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'error',
          message: '受控外部嵌入必须显式配置受信任域名白名单',
        });
      }
    }
    if (widget.widgetType === 'app.form-quick-create') {
      const items = Array.isArray(cfg.items) ? cfg.items : [];
      if (items.length === 0) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'warning',
          message: '尚未配置快捷发起表单入口，建议至少添加 1 个常用业务表单',
        });
      }
    }
    if (widget.widgetType === 'content.banner-carousel') {
      const sourceMode = String(cfg.sourceMode ?? 'STATIC').toUpperCase();
      const slides = Array.isArray(cfg.slides) ? cfg.slides : [];
      if (sourceMode === 'STATIC' && slides.length === 0) {
        diagnostics.push({
          widgetId: widget.instanceId,
          widgetTitle: widget.title,
          severity: 'warning',
          message: '轮播横幅尚未添加幻灯片条目',
        });
      }
    }
  }
  return diagnostics;
}

/**
 * Computes a sanitized personal overlay payload from the user's edited desktop widget list against
 * the portal's base document. Strictly guarantees locked widgets can never be hidden or resized.
 */
export function buildPersonalOverlayFromDesktop(
  baseDocument: PortalDocument,
  editedWidgets: readonly PortalWidgetInstance[],
): SavePersonalOverlayCommand {
  const baseById = new Map(baseDocument.widgets.map(w => [w.instanceId, w]));
  const visibleIds = new Set(editedWidgets.map(w => w.instanceId));

  const hiddenInstanceIds: string[] = [];
  for (const baseWidget of baseDocument.widgets) {
    if (!baseWidget.locked && !visibleIds.has(baseWidget.instanceId)) {
      hiddenInstanceIds.push(baseWidget.instanceId);
    }
  }

  const widgetOrder = editedWidgets
    .map(w => w.instanceId)
    .filter(id => baseById.has(id));

  const widgetSpans: Record<string, number> = {};
  for (const widget of editedWidgets) {
    const baseWidget = baseById.get(widget.instanceId);
    if (baseWidget && !baseWidget.locked && widget.layout.span !== baseWidget.layout.span) {
      widgetSpans[widget.instanceId] = clampSpan(widget.layout.span);
    }
  }

  return {
    hiddenInstanceIds,
    widgetOrder,
    widgetSpans,
  };
}

/** Applies a personal overlay locally for instant optimistic preview, respecting locked widgets. */
export function applyPersonalOverlayLocally(
  baseDocument: PortalDocument,
  overlay: Partial<PortalPersonalOverlayView> | null | undefined,
): PortalDocument {
  if (!overlay) return baseDocument;
  const hidden = new Set(overlay.hiddenInstanceIds ?? []);
  const orderMap = new Map((overlay.widgetOrder ?? []).map((id, idx) => [id, idx]));
  const spans = overlay.widgetSpans ?? {};

  const merged: PortalWidgetInstance[] = [];
  baseDocument.widgets.forEach((widget, index) => {
    if (!widget.locked && hidden.has(widget.instanceId)) return;
    const span = !widget.locked && typeof spans[widget.instanceId] === 'number'
      ? clampSpan(spans[widget.instanceId])
      : widget.layout.span;
    const order = orderMap.has(widget.instanceId)
      ? orderMap.get(widget.instanceId)!
      : (overlay.widgetOrder?.length ?? 0) + index;
    merged.push({
      ...widget,
      layout: {...widget.layout, span, order},
    });
  });

  merged.sort((a, b) => a.layout.order - b.layout.order);
  return {
    contractVersion: baseDocument.contractVersion || PORTAL_CONTRACT_VERSION,
    layout: baseDocument.layout,
    widgets: reindexWidgets(merged),
  };
}

/** Filters widgets for local client/role/department preview when server simulation has not been run. */
export function filterPreviewWidgets(
  widgets: readonly PortalWidgetInstance[],
  catalogMap: ReadonlyMap<string, PortalWidgetDefinition>,
  previewClient: ClientType,
  previewRoles: readonly string[],
  previewDeptId?: string,
): PortalWidgetInstance[] {
  const norm = (role: string) => role.trim().toUpperCase().replace(/^ROLE_/, '');
  const simRoles = new Set(previewRoles.map(norm).filter(Boolean));
  return widgets.filter(widget => {
    const def = catalogMap.get(widget.widgetType);
    if (def && !def.supportedClients.includes(previewClient)) return false;
    if (previewClient === 'MOBILE' && !widget.mobile.visible) return false;
    const vis = widget.visibility;
    if (!vis) return true;
    if (vis.roleAuthorities.length > 0 && simRoles.size > 0) {
      if (!vis.roleAuthorities.some(role => simRoles.has(norm(role)))) return false;
    }
    if (vis.departmentIds.length > 0 && previewDeptId) {
      if (!vis.departmentIds.includes(previewDeptId)) return false;
    }
    return true;
  });
}

function nonEmptyString(value: unknown): string | undefined {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return value && typeof value === 'object' && !Array.isArray(value)
    ? (value as Record<string, unknown>)
    : undefined;
}

/** Extracts bounded messageKey and fallback message from portal API error envelopes. */
export function parsePortalErrorEnvelope(err: unknown): PortalErrorEnvelope {
  const root = asRecord(err);
  if (!root) {
    return {};
  }
  const body = asRecord(root.body);
  const data = asRecord(root.data);
  const messageKey =
    nonEmptyString(body?.messageKey) ??
    nonEmptyString(data?.messageKey) ??
    nonEmptyString(root.messageKey);
  const message =
    nonEmptyString(body?.message) ??
    nonEmptyString(data?.message) ??
    nonEmptyString(root.message);
  return {
    ...(messageKey ? {messageKey} : {}),
    ...(message ? {message} : {}),
  };
}
