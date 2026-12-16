export type SchemaOptionItem = {
  const?: unknown;
  value?: unknown;
  title?: unknown;
  label?: unknown;
};

export type SchemaPropertyDef = {
  name?: string;
  key?: string;
  id?: string;
  title?: unknown;
  type?: string | string[];
  format?: string;
  oneOf?: SchemaOptionItem[];
  anyOf?: SchemaOptionItem[];
  enum?: unknown[];
  items?: SchemaPropertyDef | SchemaPropertyDef[];
  'x-decimal'?: unknown;
  'x-dictionary-code'?: string;
  'x-reference-labels'?: string;
  'x-ui'?: Record<string, unknown>;
  [key: string]: unknown;
};

export type TableColumnFilterKind = 'string' | 'number' | 'integer' | 'boolean' | 'date' | 'unknown';

export const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

export const normalizeOptionValue = (value: unknown): string =>
  value == null ? '' : String(value);

export const schemaScalarType = (schemaDef: SchemaPropertyDef | undefined): string | undefined => {
  const type = schemaDef?.type;
  if (Array.isArray(type)) {
    return type.find((item): item is string => typeof item === 'string' && item !== 'null');
  }
  return typeof type === 'string' ? type : undefined;
};

function getOptionEntries(schemaDef: SchemaPropertyDef | undefined): SchemaOptionItem[] {
  const optionSchema = Array.isArray(schemaDef?.items) ? undefined : schemaDef?.items;
  const source = schemaScalarType(schemaDef) === 'array' && optionSchema ? optionSchema : schemaDef;
  if (Array.isArray(source?.oneOf)) return source.oneOf;
  if (Array.isArray(source?.anyOf)) return source.anyOf;
  return [];
}

export const resolveOptionLabel = (
  schemaDef: SchemaPropertyDef | undefined,
  value: unknown,
  resolveLabel: (raw: unknown) => string = raw => String(raw ?? ''),
): string | undefined => {
  const options = getOptionEntries(schemaDef);
  if (!options.length) return undefined;
  const matched = options.find(option => {
    const optionValue = option?.const ?? option?.value;
    return normalizeOptionValue(optionValue) === normalizeOptionValue(value);
  });
  if (!matched) return undefined;
  return resolveLabel(matched.title ?? matched.label ?? matched.const ?? value);
};

export const resolveDictionaryCode = (schemaDef: SchemaPropertyDef | undefined): string | undefined => {
  const xui = isRecord(schemaDef?.['x-ui']) ? schemaDef['x-ui'] : undefined;
  const code = schemaDef?.['x-dictionary-code']
    ?? xui?.dictCode
    ?? xui?.['dict-code'];
  return typeof code === 'string' && code.trim() ? code.trim() : undefined;
};

export const resolveDictionaryOptions = (
  schemaDef: SchemaPropertyDef | undefined,
  resolveLabel: (raw: unknown) => string = raw => String(raw ?? ''),
): Array<{value: string; label: string}> =>
  getOptionEntries(schemaDef)
    .filter(option => option?.const != null || option?.value != null)
    .map(option => ({
      value: normalizeOptionValue(option.const ?? option.value),
      label: resolveLabel(option.title ?? option.label ?? option.const ?? option.value),
    }));

export const inferColumnFilterKind = (
  schemaDef: SchemaPropertyDef | undefined,
  javaType?: string,
): TableColumnFilterKind => {
  if (schemaDef?.['x-decimal'] || javaType === 'BigDecimal') return 'number';
  const scalar = schemaScalarType(schemaDef);
  if (scalar === 'number') return 'number';
  if (scalar === 'integer') return 'integer';
  if (scalar === 'boolean') return 'boolean';
  if (schemaDef?.format === 'date-time' || schemaDef?.format === 'date') return 'date';
  if (scalar === 'string') return 'string';
  if (typeof schemaDef?.type === 'string') return 'string';
  return 'unknown';
};

export const extractSchemaProperties = (schema: unknown): Record<string, SchemaPropertyDef> => {
  if (Array.isArray(schema)) {
    const result: Record<string, SchemaPropertyDef> = {};
    for (const item of schema) {
      if (!isRecord(item)) continue;
      const key = item.name ?? item.key ?? item.id;
      if (typeof key === 'string' && key) {
        result[key] = item as SchemaPropertyDef;
      }
    }
    return result;
  }
  if (!isRecord(schema)) return {};
  if (isRecord(schema.properties)) {
    return schema.properties as Record<string, SchemaPropertyDef>;
  }
  return schema as Record<string, SchemaPropertyDef>;
};

export const normalizeTreeRows = <T extends object>(rows: T[]): T[] => {
  let changed = false;

  const normalize = (row: T): T => {
    const record = row as T & {children?: unknown};
    if (!record || typeof record !== 'object' || !Array.isArray(record.children)) {
      return row;
    }

    const normalizedChildren = normalizeTreeRows(record.children as T[]);
    if (normalizedChildren.length === 0) {
      changed = true;
      const {children: _children, ...rest} = record;
      return rest as T;
    }

    if (normalizedChildren !== record.children) {
      changed = true;
      return {...record, children: normalizedChildren} as T;
    }

    return row;
  };

  const normalizedRows = rows.map(normalize);
  return changed ? normalizedRows : rows;
};

export const toNumberWidth = (width: unknown): number | undefined => {
  if (typeof width === 'number' && Number.isFinite(width)) return width;
  if (typeof width !== 'string') return undefined;
  const matched = width.trim().match(/^(\d+(?:\.\d+)?)px$/);
  if (!matched) return undefined;
  const parsed = Number(matched[1]);
  return Number.isFinite(parsed) ? parsed : undefined;
};
