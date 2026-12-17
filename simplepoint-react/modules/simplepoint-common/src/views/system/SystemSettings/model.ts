import type {RJSFSchema, UiSchema} from '@rjsf/utils';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';

export const SETTING_CATEGORY_ORDER = ['AUTH', 'SECURITY', 'GENERAL', 'NOTIFICATION', 'MOBILE'] as const;

export type SystemSettingCategory = (typeof SETTING_CATEGORY_ORDER)[number];

export const SETTING_VALUE_TYPE_ORDER = ['BOOLEAN', 'STRING', 'INTEGER', 'DECIMAL', 'ENUM', 'JSON', 'SECRET'] as const;

export type SystemSettingValueType = (typeof SETTING_VALUE_TYPE_ORDER)[number];

export type SystemSettingOption = {
  label: string;
  value: string;
};

export type SystemSettingView = {
  id: string;
  settingKey: string;
  category: string;
  name: string;
  description?: string | null;
  valueType: SystemSettingValueType;
  value?: string | null;
  hasValue: boolean;
  defaultValue?: string | null;
  optionsJson?: string | null;
  sensitive: boolean;
  builtIn: boolean;
  publicReadable: boolean;
  sortOrder: number;
  updatedAt?: string | null;
  updatedBy?: string | null;
  updatedByName?: string | null;
  version?: number | null;
};

/** Table row and loaded editing snapshot carrying typed form values for SForm while retaining row identity. */
export type SystemSettingRow = Omit<SystemSettingView, 'value' | 'defaultValue'> & {
  value?: string | number | boolean | null;
  defaultValue?: string | number | boolean | null;
};

export type SystemSettingCreateRequest = {
  settingKey: string;
  category: string;
  name: string;
  description?: string;
  valueType: SystemSettingValueType;
  value?: string | null;
  defaultValue?: string | null;
  optionsJson?: string;
  sensitive: boolean;
  publicReadable: boolean;
  sortOrder: number;
};

export type SystemSettingUpdateRequest = {
  name: string;
  description?: string;
  category: string;
  value?: string | null;
  optionsJson?: string;
  publicReadable: boolean;
  sortOrder: number;
};

export type SystemSettingFormValues = {
  settingKey: string;
  name: string;
  category: string;
  valueType: SystemSettingValueType;
  value?: string | number | boolean;
  defaultValue?: string | number | boolean;
  description?: string;
  optionsJson?: string;
  sensitive: boolean;
  publicReadable: boolean;
  sortOrder: number;
};

export type SettingFormLabels = {
  key: string;
  name: string;
  category: string;
  valueType: string;
  value: string;
  defaultValue: string;
  description: string;
  optionsJson: string;
  sensitive: string;
  publicReadable: string;
  sortOrder: string;
  secretPlaceholder: string;
  categories: Record<SystemSettingCategory, string>;
  valueTypes: Record<SystemSettingValueType, string>;
};

const trimToUndefined = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

export function isBooleanEnabled(
  value?: string | number | boolean | null,
  defaultValue?: string | number | boolean | null,
): boolean {
  const effective = value ?? defaultValue ?? false;
  if (typeof effective === 'boolean') return effective;
  return String(effective).trim().toLowerCase() === 'true';
}

export function canResetSetting(row: Pick<SystemSettingRow, 'builtIn' | 'defaultValue'>): boolean {
  return Boolean(row.builtIn) || row.defaultValue != null;
}

export function canDeleteSetting(row: Pick<SystemSettingRow, 'builtIn'>): boolean {
  return !row.builtIn;
}

export function parseEnumOptions(optionsJson?: string | null): SystemSettingOption[] {
  const raw = trimToUndefined(optionsJson);
  if (!raw) return [];
  try {
    const parsed: unknown = JSON.parse(raw);
    if (!Array.isArray(parsed)) return [];
    const options: SystemSettingOption[] = [];
    const seen = new Set<string>();
    for (const item of parsed) {
      if (!item || typeof item !== 'object' || Array.isArray(item)) continue;
      const record = item as {value?: unknown; label?: unknown};
      if (typeof record.value !== 'string') continue;
      const value = record.value.trim();
      if (!value || seen.has(value)) continue;
      seen.add(value);
      const label = typeof record.label === 'string' && record.label.trim().length > 0 ? record.label.trim() : value;
      options.push({value, label});
    }
    return options;
  } catch {
    return [];
  }
}

export function defaultCreateSettingFormValues(): SystemSettingFormValues {
  return {
    settingKey: '',
    name: '',
    category: 'GENERAL',
    valueType: 'STRING',
    value: '',
    defaultValue: '',
    description: '',
    optionsJson: '',
    sensitive: false,
    publicReadable: false,
    sortOrder: 100,
  };
}

export function toEditSettingFormValues(item: SystemSettingRow): SystemSettingFormValues {
  let value: string | number | boolean = item.value == null ? '' : String(item.value);
  if (item.valueType === 'BOOLEAN') {
    value = isBooleanEnabled(item.value, item.defaultValue);
  } else if (item.valueType === 'INTEGER') {
    const parsed = Number(item.value ?? item.defaultValue ?? 0);
    value = Number.isFinite(parsed) ? Math.trunc(parsed) : 0;
  } else if (item.valueType === 'SECRET' || item.sensitive) {
    value = '';
  }

  return {
    settingKey: item.settingKey,
    name: item.name,
    category: item.category,
    valueType: item.valueType,
    value,
    defaultValue: item.defaultValue == null ? '' : String(item.defaultValue),
    description: item.description ?? '',
    optionsJson: item.optionsJson ?? '',
    sensitive: item.sensitive,
    publicReadable: item.publicReadable,
    sortOrder: item.sortOrder ?? 100,
  };
}

export function normalizeSettingDraftChange(
  next: SystemSettingFormValues,
  previous: SystemSettingFormValues,
  isEdit: boolean,
): SystemSettingFormValues {
  const normalized: SystemSettingFormValues = {...next};
  if (!isEdit && normalized.valueType !== previous.valueType) {
    const resetVal = normalized.valueType === 'BOOLEAN' ? false : normalized.valueType === 'INTEGER' ? 0 : '';
    normalized.value = resetVal;
    normalized.defaultValue = resetVal;
    if (normalized.valueType === 'SECRET') {
      normalized.sensitive = true;
      normalized.publicReadable = false;
    }
  }
  if (normalized.sensitive || normalized.valueType === 'SECRET') {
    normalized.publicReadable = false;
  }
  return normalized;
}

function serializeSettingValue(
  valueType: SystemSettingValueType,
  raw: string | number | boolean | undefined,
): string | null {
  if (valueType === 'BOOLEAN') {
    return raw === true || raw === 'true' ? 'true' : 'false';
  }
  if (raw == null) return null;
  if (typeof raw === 'number') {
    return Number.isFinite(raw) ? String(raw) : null;
  }
  const text = String(raw);
  if (valueType === 'STRING' || valueType === 'SECRET') {
    return text.length > 0 ? text : null;
  }
  const trimmed = text.trim();
  return trimmed.length > 0 ? trimmed : null;
}

export function buildCreateSettingPayload(values: SystemSettingFormValues): SystemSettingCreateRequest {
  const isSecret = values.valueType === 'SECRET';
  const sensitive = isSecret || Boolean(values.sensitive);
  return {
    settingKey: values.settingKey.trim(),
    category: values.category,
    name: values.name.trim(),
    description: trimToUndefined(values.description),
    valueType: values.valueType,
    value: serializeSettingValue(values.valueType, values.value),
    defaultValue: serializeSettingValue(values.valueType, values.defaultValue),
    optionsJson: trimToUndefined(values.optionsJson),
    sensitive,
    publicReadable: sensitive ? false : Boolean(values.publicReadable),
    sortOrder: Number.isFinite(Number(values.sortOrder)) ? Math.trunc(Number(values.sortOrder)) : 100,
  };
}

export function buildUpdateSettingPayload(
  values: SystemSettingFormValues,
  existing: Pick<SystemSettingRow, 'valueType' | 'sensitive' | 'sortOrder'>,
): SystemSettingUpdateRequest {
  const isSecret = existing.valueType === 'SECRET' || existing.sensitive;
  const serializedValue = serializeSettingValue(existing.valueType, values.value);
  return {
    name: values.name.trim(),
    description: trimToUndefined(values.description),
    category: values.category,
    ...(!isSecret || serializedValue !== null ? {value: serializedValue} : {}),
    optionsJson: trimToUndefined(values.optionsJson),
    publicReadable: isSecret ? false : Boolean(values.publicReadable),
    sortOrder: Number.isFinite(Number(values.sortOrder)) ? Math.trunc(Number(values.sortOrder)) : existing.sortOrder,
  };
}

/** Enriches server table schema enum fields with localized dropdown options for header and advanced filters. */
export function applySettingTableSchema(
  schema: TableSchema,
  categoryLabels: Record<SystemSettingCategory, string>,
  valueTypeLabels: Record<SystemSettingValueType, string>,
): TableSchema {
  const next = structuredClone(schema);
  const properties = next.properties;
  if (!properties) return next;

  if (properties.category) {
    const allowed = Array.isArray(properties.category.enum)
      ? properties.category.enum.filter(
          (value): value is SystemSettingCategory => typeof value === 'string' && value in categoryLabels,
        )
      : [];
    delete properties.category.enum;
    properties.category.oneOf = (allowed.length > 0 ? allowed : [...SETTING_CATEGORY_ORDER]).map((value) => ({
      const: value,
      title: categoryLabels[value],
    }));
  }

  if (properties.valueType) {
    const allowed = Array.isArray(properties.valueType.enum)
      ? properties.valueType.enum.filter(
          (value): value is SystemSettingValueType => typeof value === 'string' && value in valueTypeLabels,
        )
      : [];
    delete properties.valueType.enum;
    properties.valueType.oneOf = (allowed.length > 0 ? allowed : [...SETTING_VALUE_TYPE_ORDER]).map((value) => ({
      const: value,
      title: valueTypeLabels[value],
    }));
  }

  return next;
}

export function buildSettingSchema(options: {
  labels: SettingFormLabels;
  isEdit: boolean;
  valueType: SystemSettingValueType;
  optionsJson?: string;
  sensitive: boolean;
}): RJSFSchema {
  const {labels, isEdit, valueType, optionsJson, sensitive} = options;
  const enumOptions = valueType === 'ENUM' ? parseEnumOptions(optionsJson) : [];

  const valueProperty = (title: string): RJSFSchema => {
    if (valueType === 'BOOLEAN') {
      return {type: 'boolean', title, default: false};
    }
    if (valueType === 'INTEGER') {
      return {type: 'integer', title};
    }
    if (valueType === 'ENUM' && enumOptions.length > 0) {
      return {
        type: 'string',
        title,
        oneOf: enumOptions.map((opt) => ({const: opt.value, title: `${opt.label} (${opt.value})`})),
      };
    }
    if (valueType === 'SECRET' || sensitive) {
      return {
        type: 'string',
        title,
        ...(isEdit ? {description: labels.secretPlaceholder} : {}),
      };
    }
    return {type: 'string', title};
  };

  return {
    type: 'object',
    required: isEdit ? ['name', 'category'] : ['settingKey', 'name', 'category', 'valueType'],
    properties: {
      settingKey: {
        type: 'string',
        title: labels.key,
        minLength: 2,
        maxLength: 128,
        pattern: '^[a-z][a-z0-9._-]{1,127}$',
        ...(isEdit ? {readOnly: true} : {}),
      },
      name: {
        type: 'string',
        title: labels.name,
        minLength: 1,
        maxLength: 160,
      },
      category: {
        type: 'string',
        title: labels.category,
        oneOf: SETTING_CATEGORY_ORDER.map((key) => ({const: key, title: labels.categories[key]})),
        default: 'GENERAL',
      },
      valueType: {
        type: 'string',
        title: labels.valueType,
        oneOf: SETTING_VALUE_TYPE_ORDER.map((key) => ({const: key, title: labels.valueTypes[key]})),
        default: 'STRING',
        ...(isEdit ? {readOnly: true} : {}),
      },
      ...(valueType === 'ENUM' || !isEdit
        ? {
            optionsJson: {
              type: 'string',
              title: labels.optionsJson,
            },
          }
        : {}),
      value: valueProperty(labels.value),
      ...(!isEdit
        ? {
            defaultValue: valueProperty(labels.defaultValue),
            sensitive: {
              type: 'boolean',
              title: labels.sensitive,
              default: valueType === 'SECRET',
            },
          }
        : {}),
      description: {
        type: 'string',
        title: labels.description,
        maxLength: 500,
      },
      publicReadable: {
        type: 'boolean',
        title: labels.publicReadable,
        default: false,
      },
      sortOrder: {
        type: 'integer',
        title: labels.sortOrder,
        minimum: 0,
        maximum: 100000,
        default: 100,
      },
    },
  };
}

export function buildSettingUiSchema(options: {
  isEdit: boolean;
  valueType: SystemSettingValueType;
  optionsJson?: string;
  sensitive: boolean;
  secretPlaceholder: string;
}): UiSchema {
  const {isEdit, valueType, optionsJson, sensitive, secretPlaceholder} = options;
  const isEnumSelectable = valueType === 'ENUM' && parseEnumOptions(optionsJson).length > 0;
  const valueUi =
    valueType === 'BOOLEAN'
      ? {'ui:widget': 'Switch'}
      : valueType === 'JSON'
        ? {'ui:widget': 'textarea', 'ui:options': {rows: 4}}
        : valueType === 'SECRET' || sensitive
          ? {
              'ui:widget': 'password',
              'ui:placeholder': isEdit ? secretPlaceholder : undefined,
              'ui:options': {autoComplete: 'new-password'},
            }
          : isEnumSelectable
            ? {'ui:widget': 'SelectWidget'}
            : {};

  return {
    category: {'ui:widget': 'SelectWidget'},
    valueType: {'ui:widget': 'SelectWidget'},
    description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
    optionsJson: {
      'ui:widget': 'textarea',
      'ui:options': {rows: 3},
      'ui:placeholder': '[{"label":"选项一","value":"opt1"}]',
    },
    value: valueUi,
    defaultValue: valueUi,
    sensitive: {'ui:widget': 'Switch', 'ui:disabled': valueType === 'SECRET'},
    publicReadable: {'ui:widget': 'Switch', 'ui:disabled': sensitive},
  };
}
