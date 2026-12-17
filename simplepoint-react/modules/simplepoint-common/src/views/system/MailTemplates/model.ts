import type {RJSFSchema} from '@rjsf/utils';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn';

export type MailScopeType = 'SYSTEM' | 'PLATFORM' | 'TENANT';
export type MailContentType = 'HTML' | 'TEXT' | 'MULTIPART';

export type MailAccountOption = {
  id: string;
  code: string;
  name: string;
  fromAddress: string;
  fromName?: string | null;
  defaultAccount: boolean;
  enabled: boolean;
};

export type MailTemplateVariableSpec = {
  name: string;
  label?: string | null;
  required: boolean;
  defaultValue?: string | null;
  exampleValue?: string | null;
};

export type MailTemplateView = {
  id: string;
  scopeType: MailScopeType;
  tenantId?: string | null;
  code: string;
  name: string;
  category?: string | null;
  description?: string | null;
  subjectTemplate?: string | null;
  htmlBodyTemplate?: string | null;
  textBodyTemplate?: string | null;
  contentType: MailContentType;
  preferredAccountCode?: string | null;
  variables: MailTemplateVariableSpec[];
  builtIn: boolean;
  enabled: boolean;
  editable: boolean;
  deletable: boolean;
  createdAt?: string | null;
  updatedAt?: string | null;
};

export type MailTemplateUpsertRequest = {
  code: string;
  name: string;
  category?: string;
  description?: string;
  subjectTemplate?: string;
  htmlBodyTemplate?: string;
  textBodyTemplate?: string;
  contentType: MailContentType;
  preferredAccountCode?: string;
  variables?: MailTemplateVariableSpec[];
  enabled: boolean;
};

export type MailTemplatePreviewRequest = {
  templateId?: string;
  templateCode?: string;
  subjectTemplate?: string;
  htmlBodyTemplate?: string;
  textBodyTemplate?: string;
  contentType?: MailContentType;
  accountCode?: string;
  variables?: Record<string, unknown>;
};

export type MailPreviewResponse = {
  subject?: string | null;
  htmlBody?: string | null;
  textBody?: string | null;
  contentType?: MailContentType | null;
  resolvedAccountCode?: string | null;
  resolvedAccountName?: string | null;
  resolvedFromAddress?: string | null;
  resolvedFromName?: string | null;
  unresolvedVariables: string[];
  warnings: string[];
};

export type TemplateFormValues = {
  code: string;
  name: string;
  category?: string;
  description?: string;
  preferredAccountCode?: string;
  contentType: MailContentType;
  subjectTemplate?: string;
  htmlBodyTemplate?: string;
  textBodyTemplate?: string;
  enabled: boolean;
};

export type TemplatePreviewFormValues = {
  variables?: string;
};

const trimToUndefined = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

export function parseJsonObject(raw?: string | null): {ok: true; value: Record<string, unknown>} | {ok: false} {
  const trimmed = trimToUndefined(raw);
  if (!trimmed) {
    return {ok: true, value: {}};
  }
  try {
    const parsed: unknown = JSON.parse(trimmed);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return {ok: false};
    }
    const result: Record<string, unknown> = {};
    for (const key of Object.keys(parsed as Record<string, unknown>)) {
      if (hasOwn(parsed as Record<string, unknown>, key)) {
        result[key] = (parsed as Record<string, unknown>)[key];
      }
    }
    return {ok: true, value: result};
  } catch {
    return {ok: false};
  }
}

export function mailScopeColor(scope?: MailScopeType | null): string {
  switch (scope) {
    case 'SYSTEM':
      return 'volcano';
    case 'PLATFORM':
      return 'geekblue';
    case 'TENANT':
      return 'cyan';
    default:
      return 'default';
  }
}

export function defaultTemplateVariablesJson(template?: MailTemplateView | null): string {
  if (!template?.variables?.length) return '{}';
  const map: Record<string, string> = {};
  for (const item of template.variables) {
    if (!item.name) continue;
    map[item.name] = item.exampleValue ?? item.defaultValue ?? '';
  }
  return JSON.stringify(map, null, 2);
}

export function defaultTemplateFormValues(): TemplateFormValues {
  return {
    code: '',
    name: '',
    category: 'CUSTOM',
    description: '',
    preferredAccountCode: '',
    contentType: 'HTML',
    subjectTemplate: '',
    htmlBodyTemplate: '',
    textBodyTemplate: '',
    enabled: true,
  };
}

export function toTemplateFormValues(row: MailTemplateView): TemplateFormValues {
  return {
    code: row.code,
    name: row.name,
    category: row.category ?? 'CUSTOM',
    description: row.description ?? '',
    preferredAccountCode: row.preferredAccountCode ?? '',
    contentType: row.contentType ?? 'HTML',
    subjectTemplate: row.subjectTemplate ?? '',
    htmlBodyTemplate: row.htmlBodyTemplate ?? '',
    textBodyTemplate: row.textBodyTemplate ?? '',
    enabled: row.enabled,
  };
}

export function toTemplateUpsertPayload(values: TemplateFormValues): MailTemplateUpsertRequest {
  return {
    code: values.code.trim(),
    name: values.name.trim(),
    category: trimToUndefined(values.category) ?? 'CUSTOM',
    description: trimToUndefined(values.description),
    preferredAccountCode: trimToUndefined(values.preferredAccountCode),
    contentType: values.contentType || 'HTML',
    subjectTemplate: trimToUndefined(values.subjectTemplate),
    htmlBodyTemplate: trimToUndefined(values.htmlBodyTemplate),
    textBodyTemplate: trimToUndefined(values.textBodyTemplate),
    enabled: Boolean(values.enabled),
  };
}

export function buildTemplateSchema(options: {
  accountOptions: readonly MailAccountOption[];
  labels: {
    code: string;
    name: string;
    category: string;
    description: string;
    preferredAccount: string;
    accountAuto: string;
    contentType: string;
    contentTypeHtml: string;
    contentTypeText: string;
    contentTypeMultipart: string;
    subject: string;
    htmlBody: string;
    textBody: string;
    enabled: string;
  };
}): RJSFSchema {
  const {accountOptions, labels} = options;
  return {
    type: 'object',
    required: ['code', 'name', 'contentType'],
    properties: {
      code: {
        type: 'string',
        title: labels.code,
        minLength: 2,
        maxLength: 80,
        pattern: '^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,79}$',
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
        maxLength: 64,
        default: 'CUSTOM',
      },
      description: {
        type: 'string',
        title: labels.description,
        maxLength: 500,
      },
      preferredAccountCode: {
        type: 'string',
        title: labels.preferredAccount,
        oneOf: [
          {const: '', title: labels.accountAuto},
          ...accountOptions.map((item) => ({
            const: item.code,
            title: `${item.name} (${item.code})`,
          })),
        ],
        default: '',
      },
      contentType: {
        type: 'string',
        title: labels.contentType,
        oneOf: [
          {const: 'HTML', title: labels.contentTypeHtml},
          {const: 'TEXT', title: labels.contentTypeText},
          {const: 'MULTIPART', title: labels.contentTypeMultipart},
        ],
        default: 'HTML',
      },
      subjectTemplate: {
        type: 'string',
        title: labels.subject,
        maxLength: 500,
      },
      htmlBodyTemplate: {
        type: 'string',
        title: labels.htmlBody,
      },
      textBodyTemplate: {
        type: 'string',
        title: labels.textBody,
      },
      enabled: {
        type: 'boolean',
        title: labels.enabled,
        default: true,
      },
    },
  };
}

export function buildTemplatePreviewSchema(labels: {templateVariables: string}): RJSFSchema {
  return {
    type: 'object',
    properties: {
      variables: {
        type: 'string',
        title: labels.templateVariables,
      },
    },
  };
}

export function enrichMailTemplateTableSchema(
  schema: TableSchema,
  labels: {
    scopeSystem: string;
    scopePlatform: string;
    scopeTenant: string;
  },
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.scopeType) {
    delete next.properties.scopeType.enum;
    next.properties.scopeType.oneOf = [
      {const: 'SYSTEM', title: labels.scopeSystem},
      {const: 'PLATFORM', title: labels.scopePlatform},
      {const: 'TENANT', title: labels.scopeTenant},
    ];
  }
  return next;
}
