import type {RJSFSchema} from '@rjsf/utils';

export type SystemSettingValueType =
  | 'BOOLEAN'
  | 'STRING'
  | 'INTEGER'
  | 'DECIMAL'
  | 'ENUM'
  | 'JSON'
  | 'SECRET';

export type SystemSettingCategory = 'AUTH' | 'SECURITY' | 'GENERAL' | 'NOTIFICATION' | 'MOBILE';

export const SETTING_KEY_EMAIL_VERIFY = 'auth.registration.require_email_verification';
export const SETTING_KEY_PHONE_VERIFY = 'auth.registration.require_phone_verification';
export const SETTING_KEY_ENFORCE_2FA = 'auth.security.enforce_2fa';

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

export type AuthSecurityPolicySnapshot = {
  emailVerify: boolean;
  phoneVerify: boolean;
  enforce2fa: boolean;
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

export function isBooleanEnabled(value?: string | null, defaultValue?: string | null): boolean {
  const effective = value ?? defaultValue ?? 'false';
  return effective.trim().toLowerCase() === 'true';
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
      const label =
        typeof record.label === 'string' && record.label.trim().length > 0
          ? record.label.trim()
          : value;
      options.push({value, label});
    }
    return options;
  } catch {
    return [];
  }
}

export function mergeAuthPolicies(
  previous: AuthSecurityPolicySnapshot,
  items: readonly SystemSettingView[],
): AuthSecurityPolicySnapshot {
  let emailVerify = previous.emailVerify;
  let phoneVerify = previous.phoneVerify;
  let enforce2fa = previous.enforce2fa;

  for (const item of items) {
    if (item.settingKey === SETTING_KEY_EMAIL_VERIFY) {
      emailVerify = isBooleanEnabled(item.value, item.defaultValue);
    } else if (item.settingKey === SETTING_KEY_PHONE_VERIFY) {
      phoneVerify = isBooleanEnabled(item.value, item.defaultValue);
    } else if (item.settingKey === SETTING_KEY_ENFORCE_2FA) {
      enforce2fa = isBooleanEnabled(item.value, item.defaultValue);
    }
  }

  return {emailVerify, phoneVerify, enforce2fa};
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

export function toEditSettingFormValues(item: SystemSettingView): SystemSettingFormValues {
  let value: string | number | boolean = item.value ?? '';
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
    defaultValue: item.defaultValue ?? '',
    description: item.description ?? '',
    optionsJson: item.optionsJson ?? '',
    sensitive: item.sensitive,
    publicReadable: item.publicReadable,
    sortOrder: item.sortOrder ?? 100,
  };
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

export function buildCreateSettingPayload(
  values: SystemSettingFormValues,
): SystemSettingCreateRequest {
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
  existing: SystemSettingView,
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

export function buildBooleanTogglePayload(
  row: SystemSettingView,
  checked: boolean,
): SystemSettingUpdateRequest {
  return {
    name: row.name,
    description: row.description ?? undefined,
    category: row.category,
    value: checked ? 'true' : 'false',
    optionsJson: row.optionsJson ?? undefined,
    publicReadable: row.publicReadable,
    sortOrder: row.sortOrder,
  };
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
        oneOf: enumOptions.map(opt => ({const: opt.value, title: `${opt.label} (${opt.value})`})),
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
        oneOf: [
          {const: 'AUTH', title: labels.categories.AUTH},
          {const: 'SECURITY', title: labels.categories.SECURITY},
          {const: 'GENERAL', title: labels.categories.GENERAL},
          {const: 'NOTIFICATION', title: labels.categories.NOTIFICATION},
          {const: 'MOBILE', title: labels.categories.MOBILE},
        ],
        default: 'GENERAL',
      },
      valueType: {
        type: 'string',
        title: labels.valueType,
        oneOf: [
          {const: 'BOOLEAN', title: labels.valueTypes.BOOLEAN},
          {const: 'STRING', title: labels.valueTypes.STRING},
          {const: 'INTEGER', title: labels.valueTypes.INTEGER},
          {const: 'DECIMAL', title: labels.valueTypes.DECIMAL},
          {const: 'ENUM', title: labels.valueTypes.ENUM},
          {const: 'JSON', title: labels.valueTypes.JSON},
          {const: 'SECRET', title: labels.valueTypes.SECRET},
        ],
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
