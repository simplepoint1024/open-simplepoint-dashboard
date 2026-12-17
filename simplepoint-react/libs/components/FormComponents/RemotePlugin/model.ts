export const REMOTE_PLUGIN_COMPONENT = 'field.remote-plugin';

export interface RemotePluginFallbackFieldSpec {
  key: string;
  label?: string;
}

export interface RemotePluginFallbackDisplaySpec {
  summaryField?: string;
  summaryTemplate?: string;
  fields?: RemotePluginFallbackFieldSpec[];
  emptyText?: string;
}

export interface RemotePluginComponentOptions {
  pluginId?: string;
  extensionKey?: string;
  remoteComponent?: string;
  fallbackDisplaySpec?: RemotePluginFallbackDisplaySpec | null;
  config?: Record<string, unknown>;
}

export interface RemotePluginFallbackSummary {
  summary: string;
  entries: Array<{label: string; value: string}>;
  isEmpty: boolean;
}

export function initializeRemotePluginComponent<
  T extends {properties: Record<string, {kind: string; value?: string | null}>},
>(node: T): T {
  return {
    ...node,
    properties: {
      ...node.properties,
      pluginId: node.properties.pluginId ?? {kind: 'STRING', value: ''},
      extensionKey: node.properties.extensionKey ?? {kind: 'STRING', value: ''},
      remoteComponent: node.properties.remoteComponent ?? {kind: 'STRING', value: ''},
    },
  };
}

function parseJsonObject(raw: unknown): Record<string, unknown> | null {
  if (raw && typeof raw === 'object' && !Array.isArray(raw)) {
    return raw as Record<string, unknown>;
  }
  if (typeof raw === 'string') {
    const trimmed = raw.trim();
    if (!trimmed.startsWith('{') && !trimmed.startsWith('[')) {
      return null;
    }
    try {
      const parsed = JSON.parse(trimmed);
      if (parsed && typeof parsed === 'object' && !Array.isArray(parsed)) {
        return parsed as Record<string, unknown>;
      }
    } catch {
      return null;
    }
  }
  return null;
}

function normalizeFallbackDisplaySpec(raw: unknown): RemotePluginFallbackDisplaySpec | null {
  const obj = parseJsonObject(raw);
  if (!obj) return null;

  const summaryField =
    typeof obj.summaryField === 'string' && obj.summaryField.trim() ? obj.summaryField.trim() : undefined;
  const summaryTemplate =
    typeof obj.summaryTemplate === 'string' && obj.summaryTemplate.trim() ? obj.summaryTemplate.trim() : undefined;
  const emptyText = typeof obj.emptyText === 'string' && obj.emptyText.trim() ? obj.emptyText.trim() : undefined;

  const fields: RemotePluginFallbackFieldSpec[] = [];
  if (Array.isArray(obj.fields)) {
    for (const item of obj.fields) {
      if (typeof item === 'string' && item.trim()) {
        fields.push({key: item.trim()});
      } else if (item && typeof item === 'object' && !Array.isArray(item)) {
        const rec = item as Record<string, unknown>;
        const key = typeof rec.key === 'string' ? rec.key.trim() : '';
        if (key) {
          fields.push({
            key,
            label: typeof rec.label === 'string' && rec.label.trim() ? rec.label.trim() : undefined,
          });
        }
      }
    }
  }

  if (!summaryField && !summaryTemplate && !emptyText && fields.length === 0) {
    return null;
  }

  return {
    summaryField,
    summaryTemplate,
    fields: fields.length > 0 ? fields : undefined,
    emptyText,
  };
}

export function readRemotePluginComponentOptions(
  properties?: Record<string, {kind?: string; value?: string | null} | undefined> | null,
  uiOptions?: Record<string, unknown>,
): RemotePluginComponentOptions {
  const readStr = (key: string): string | undefined => {
    const fromProp = properties?.[key]?.value;
    if (typeof fromProp === 'string' && fromProp.trim()) {
      return fromProp.trim();
    }
    const fromOpt = uiOptions?.[key];
    if (typeof fromOpt === 'string' && fromOpt.trim()) {
      return fromOpt.trim();
    }
    return undefined;
  };

  const fallbackRaw = properties?.fallbackDisplaySpec?.value ?? uiOptions?.fallbackDisplaySpec;
  const configRaw = properties?.config?.value ?? uiOptions?.config;
  const configObj = parseJsonObject(configRaw);

  return {
    pluginId: readStr('pluginId'),
    extensionKey: readStr('extensionKey'),
    remoteComponent: readStr('remoteComponent') ?? readStr('remoteSpec'),
    fallbackDisplaySpec: normalizeFallbackDisplaySpec(fallbackRaw),
    config: configObj ?? undefined,
  };
}

function readNestedPath(source: Record<string, unknown>, pathExpr: string): unknown {
  const segments = pathExpr
    .split('.')
    .map((part) => part.trim())
    .filter(Boolean);
  let current: unknown = source;
  for (const seg of segments) {
    if (!current || typeof current !== 'object' || Array.isArray(current)) {
      return undefined;
    }
    current = (current as Record<string, unknown>)[seg];
  }
  return current;
}

function stringifySnapshotValue(value: unknown): string {
  if (value === null || value === undefined || value === '') return '';
  if (typeof value === 'string') return value;
  if (typeof value === 'number' || typeof value === 'boolean') return String(value);
  if (Array.isArray(value)) {
    return value
      .map((item) => stringifySnapshotValue(item))
      .filter(Boolean)
      .join(', ');
  }
  try {
    return JSON.stringify(value);
  } catch {
    return String(value);
  }
}

/**
 * Formats a stored Tier 2 remote form component value into a deterministic read-only snapshot
 * according to the extension's `fallbackDisplaySpec` when the plugin is uninstalled or unreachable.
 */
export function formatRemotePluginFallbackValue(
  rawValue: unknown,
  spec?: RemotePluginFallbackDisplaySpec | null,
): RemotePluginFallbackSummary {
  const emptyText = spec?.emptyText || '—';
  if (rawValue === null || rawValue === undefined || rawValue === '') {
    return {summary: emptyText, entries: [], isEmpty: true};
  }

  let parsed: unknown = rawValue;
  if (typeof rawValue === 'string') {
    const trimmed = rawValue.trim();
    if (!trimmed) {
      return {summary: emptyText, entries: [], isEmpty: true};
    }
    if (trimmed.startsWith('{') || trimmed.startsWith('[')) {
      try {
        parsed = JSON.parse(trimmed);
      } catch {
        parsed = trimmed;
      }
    } else {
      parsed = trimmed;
    }
  }

  if (parsed === null || parsed === undefined) {
    return {summary: emptyText, entries: [], isEmpty: true};
  }

  if (typeof parsed !== 'object') {
    return {summary: String(parsed), entries: [], isEmpty: false};
  }

  if (Array.isArray(parsed)) {
    if (parsed.length === 0) {
      return {summary: emptyText, entries: [], isEmpty: true};
    }
    const items = parsed.slice(0, 8).map((item, idx) => ({
      label: `#${idx + 1}`,
      value: stringifySnapshotValue(item) || emptyText,
    }));
    return {
      summary: `${parsed.length} 项记录`,
      entries: items,
      isEmpty: false,
    };
  }

  const record = parsed as Record<string, unknown>;
  const entries: Array<{label: string; value: string}> = [];

  if (spec?.fields && spec.fields.length > 0) {
    for (const field of spec.fields) {
      const val = stringifySnapshotValue(readNestedPath(record, field.key));
      if (val) {
        entries.push({label: field.label || field.key, value: val});
      }
    }
  } else {
    for (const [key, val] of Object.entries(record)) {
      if (entries.length >= 8) break;
      const formatted = stringifySnapshotValue(val);
      if (formatted) {
        entries.push({label: key, value: formatted});
      }
    }
  }

  let summary = '';
  if (spec?.summaryTemplate) {
    summary = spec.summaryTemplate
      .replace(/\{([^{}]+)\}/g, (_, token: string) => stringifySnapshotValue(readNestedPath(record, token)))
      .trim();
  }
  if (!summary && spec?.summaryField) {
    summary = stringifySnapshotValue(readNestedPath(record, spec.summaryField));
  }
  if (!summary) {
    for (const candidate of ['summary', 'title', 'displayName', 'label', 'name']) {
      const text = stringifySnapshotValue(record[candidate]);
      if (text) {
        summary = text;
        break;
      }
    }
  }
  if (!summary && entries.length > 0) {
    summary = entries
      .slice(0, 3)
      .map((item) => `${item.label}: ${item.value}`)
      .join(' · ');
  }

  if (!summary && entries.length === 0) {
    return {summary: emptyText, entries: [], isEmpty: true};
  }

  return {
    summary: summary || emptyText,
    entries,
    isEmpty: false,
  };
}
