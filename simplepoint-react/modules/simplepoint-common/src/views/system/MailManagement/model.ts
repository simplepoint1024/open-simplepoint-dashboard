import type {StatusTone} from '@simplepoint/components/StatusTag';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn';
import type {RJSFSchema} from '@rjsf/utils';

export type MailScopeType = 'SYSTEM' | 'PLATFORM' | 'TENANT';
export type MailSendSource = 'SYSTEM' | 'MANUAL';
export type MailMessageStatus = 'PENDING' | 'SENDING' | 'SENT' | 'FAILED' | 'CANCELLED';
export type MailContentType = 'HTML' | 'TEXT' | 'MULTIPART';
export type MailPriority = 'HIGH' | 'NORMAL' | 'LOW';

export type MailAccountOption = {
  id: string;
  code: string;
  name: string;
  fromAddress: string;
  fromName?: string | null;
  defaultAccount: boolean;
  enabled: boolean;
};

export type MailAttachmentSpec = {
  storageObjectId: string;
  fileName: string;
  contentType?: string | null;
  sizeBytes?: number | null;
};

export type UploadedStorageObject = {
  id: string;
  originalFileName?: string;
  contentType?: string;
  contentLength?: number;
};

export type MailMessageView = {
  id: string;
  scopeType: MailScopeType;
  tenantId?: string | null;
  accountId?: string | null;
  accountCode?: string | null;
  accountName?: string | null;
  sendSource: MailSendSource;
  triggerKey?: string | null;
  templateCode?: string | null;
  fromAddress?: string | null;
  fromName?: string | null;
  to: string[];
  cc: string[];
  bcc: string[];
  replyTo?: string | null;
  subject?: string | null;
  htmlBody?: string | null;
  textBody?: string | null;
  contentType?: MailContentType | null;
  attachments: MailAttachmentSpec[];
  customHeaders?: Record<string, string>;
  priority?: MailPriority | null;
  status: MailMessageStatus;
  retryCount: number;
  providerMessageId?: string | null;
  errorCode?: string | null;
  errorMessage?: string | null;
  sentAt?: string | null;
  operatorId?: string | null;
  operatorName?: string | null;
  correlationId?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
};

export type MailMessagePageView = {
  content: MailMessageView[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
};

export type MailStatisticsView = {
  totalCount: number;
  sentCount: number;
  failedCount: number;
  pendingCount: number;
  systemCount: number;
  manualCount: number;
  enabledAccountCount: number;
  defaultAccountCode?: string | null;
  mailConfigured: boolean;
};

export type MailPreviewRequest = {
  accountCode?: string;
  templateCode?: string;
  templateVariables?: Record<string, unknown>;
  subject?: string;
  htmlBody?: string;
  textBody?: string;
  contentType?: MailContentType;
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

export type MailSendRequest = {
  accountCode?: string;
  templateCode?: string;
  templateVariables?: Record<string, unknown>;
  to: string[];
  cc?: string[];
  bcc?: string[];
  replyTo?: string;
  subject?: string;
  htmlBody?: string;
  textBody?: string;
  contentType?: MailContentType;
  attachments?: MailAttachmentSpec[];
  customHeaders?: Record<string, string>;
  priority?: MailPriority;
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

export type ComposeMailFormValues = {
  accountCode?: string;
  templateCode?: string;
  templateVariables?: string;
  to: string;
  cc?: string;
  bcc?: string;
  replyTo?: string;
  subject?: string;
  contentType: MailContentType;
  priority: MailPriority;
  htmlBody?: string;
  textBody?: string;
  customHeaders?: string;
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

const trimToUndefined = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

export function parseRecipientList(raw?: string | null): string[] {
  if (!raw) return [];
  const seen = new Set<string>();
  const list: string[] = [];
  for (const token of raw.split(/[,;，；\r\n]+/)) {
    const trimmed = token.trim();
    if (!trimmed || seen.has(trimmed)) continue;
    seen.add(trimmed);
    list.push(trimmed);
  }
  return list;
}

export function parseJsonObject(
  raw?: string | null,
): {ok: true; value: Record<string, unknown>} | {ok: false} {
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

export function parseStringHeadersJson(
  raw?: string | null,
): {ok: true; value: Record<string, string>} | {ok: false} {
  const parsed = parseJsonObject(raw);
  if (!parsed.ok) return {ok: false};
  const headers: Record<string, string> = {};
  for (const key of Object.keys(parsed.value)) {
    if (hasOwn(parsed.value, key)) {
      const val = parsed.value[key];
      if (val != null) {
        headers[key] = String(val);
      }
    }
  }
  return {ok: true, value: headers};
}

export function mailStatusTone(status?: MailMessageStatus | null): StatusTone {
  switch (status) {
    case 'SENT':
      return 'success';
    case 'FAILED':
      return 'error';
    case 'SENDING':
      return 'processing';
    case 'PENDING':
      return 'warning';
    default:
      return 'neutral';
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

export function formatByteSize(bytes?: number | null): string {
  if (bytes == null || !Number.isFinite(bytes) || bytes < 0) return '—';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`;
}

export function defaultComposeFormValues(): ComposeMailFormValues {
  return {
    accountCode: '',
    templateCode: '',
    templateVariables: '',
    to: '',
    cc: '',
    bcc: '',
    replyTo: '',
    subject: '',
    contentType: 'HTML',
    priority: 'NORMAL',
    htmlBody: '',
    textBody: '',
    customHeaders: '',
  };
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

export function buildPreviewRequest(
  values: ComposeMailFormValues,
): {ok: true; payload: MailPreviewRequest} | {ok: false; reason: 'invalidVariables'} {
  const vars = parseJsonObject(values.templateVariables);
  if (!vars.ok) return {ok: false, reason: 'invalidVariables'};
  return {
    ok: true,
    payload: {
      accountCode: trimToUndefined(values.accountCode),
      templateCode: trimToUndefined(values.templateCode),
      templateVariables: vars.value,
      subject: trimToUndefined(values.subject),
      htmlBody: trimToUndefined(values.htmlBody),
      textBody: trimToUndefined(values.textBody),
      contentType: values.contentType || 'HTML',
    },
  };
}

export function buildSendRequest(
  values: ComposeMailFormValues,
  attachments: readonly MailAttachmentSpec[],
): {ok: true; payload: MailSendRequest} | {ok: false; reason: 'invalidVariables' | 'invalidHeaders' | 'missingTo'} {
  const to = parseRecipientList(values.to);
  if (to.length === 0) return {ok: false, reason: 'missingTo'};
  const vars = parseJsonObject(values.templateVariables);
  if (!vars.ok) return {ok: false, reason: 'invalidVariables'};
  const headers = parseStringHeadersJson(values.customHeaders);
  if (!headers.ok) return {ok: false, reason: 'invalidHeaders'};
  return {
    ok: true,
    payload: {
      accountCode: trimToUndefined(values.accountCode),
      templateCode: trimToUndefined(values.templateCode),
      templateVariables: vars.value,
      to,
      cc: parseRecipientList(values.cc),
      bcc: parseRecipientList(values.bcc),
      replyTo: trimToUndefined(values.replyTo),
      subject: trimToUndefined(values.subject),
      htmlBody: trimToUndefined(values.htmlBody),
      textBody: trimToUndefined(values.textBody),
      contentType: values.contentType || 'HTML',
      attachments: [...attachments],
      customHeaders: headers.value,
      priority: values.priority || 'NORMAL',
    },
  };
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

export function buildComposeSchema(options: {
  accountOptions: readonly MailAccountOption[];
  templates: readonly MailTemplateView[];
  labels: {
    accountCode: string;
    accountAuto: string;
    templateCode: string;
    noTemplate: string;
    templateVariables: string;
    to: string;
    cc: string;
    bcc: string;
    replyTo: string;
    subject: string;
    contentType: string;
    contentTypeHtml: string;
    contentTypeText: string;
    contentTypeMultipart: string;
    priority: string;
    priorityNormal: string;
    priorityHigh: string;
    priorityLow: string;
    htmlBody: string;
    textBody: string;
    customHeaders: string;
  };
}): RJSFSchema {
  const {accountOptions, templates, labels} = options;
  const enabledTemplates = templates.filter(item => item.enabled);
  return {
    type: 'object',
    required: ['to'],
    properties: {
      accountCode: {
        type: 'string',
        title: labels.accountCode,
        oneOf: [
          {const: '', title: labels.accountAuto},
          ...accountOptions.map(item => ({
            const: item.code,
            title: `${item.name} (${item.code}) · ${item.fromAddress}`,
          })),
        ],
        default: '',
      },
      templateCode: {
        type: 'string',
        title: labels.templateCode,
        oneOf: [
          {const: '', title: labels.noTemplate},
          ...enabledTemplates.map(item => ({
            const: item.code,
            title: `${item.name} (${item.code})`,
          })),
        ],
        default: '',
      },
      templateVariables: {
        type: 'string',
        title: labels.templateVariables,
      },
      to: {
        type: 'string',
        title: labels.to,
        minLength: 3,
      },
      cc: {
        type: 'string',
        title: labels.cc,
      },
      bcc: {
        type: 'string',
        title: labels.bcc,
      },
      replyTo: {
        type: 'string',
        title: labels.replyTo,
      },
      subject: {
        type: 'string',
        title: labels.subject,
        maxLength: 500,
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
      priority: {
        type: 'string',
        title: labels.priority,
        oneOf: [
          {const: 'NORMAL', title: labels.priorityNormal},
          {const: 'HIGH', title: labels.priorityHigh},
          {const: 'LOW', title: labels.priorityLow},
        ],
        default: 'NORMAL',
      },
      htmlBody: {
        type: 'string',
        title: labels.htmlBody,
      },
      textBody: {
        type: 'string',
        title: labels.textBody,
      },
      customHeaders: {
        type: 'string',
        title: labels.customHeaders,
      },
    },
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
          ...accountOptions.map(item => ({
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
