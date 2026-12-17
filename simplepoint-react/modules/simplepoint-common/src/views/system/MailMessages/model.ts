import type {RJSFSchema} from '@rjsf/utils';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn';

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

export type MailTemplateVariableSpec = {
  name: string;
  label?: string | null;
  required: boolean;
  defaultValue?: string | null;
  exampleValue?: string | null;
};

export type MailTemplateOption = {
  id: string;
  code: string;
  name: string;
  enabled: boolean;
  variables: MailTemplateVariableSpec[];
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

export function parseStringHeadersJson(raw?: string | null): {ok: true; value: Record<string, string>} | {ok: false} {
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

export function defaultTemplateVariablesJson(template?: MailTemplateOption | null): string {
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

export function buildComposeSchema(options: {
  accountOptions: readonly MailAccountOption[];
  templates: readonly MailTemplateOption[];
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
  const enabledTemplates = templates.filter((item) => item.enabled);
  return {
    type: 'object',
    required: ['to'],
    properties: {
      accountCode: {
        type: 'string',
        title: labels.accountCode,
        oneOf: [
          {const: '', title: labels.accountAuto},
          ...accountOptions.map((item) => ({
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
          ...enabledTemplates.map((item) => ({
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

export function enrichMailMessageTableSchema(
  schema: TableSchema,
  labels: {
    sourceSystem: string;
    sourceManual: string;
    statusPending: string;
    statusSending: string;
    statusSent: string;
    statusFailed: string;
    statusCancelled: string;
    scopeSystem: string;
    scopePlatform: string;
    scopeTenant: string;
  },
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.sendSource) {
    delete next.properties.sendSource.enum;
    next.properties.sendSource.oneOf = [
      {const: 'SYSTEM', title: labels.sourceSystem},
      {const: 'MANUAL', title: labels.sourceManual},
    ];
  }
  if (next.properties?.status) {
    delete next.properties.status.enum;
    next.properties.status.oneOf = [
      {const: 'PENDING', title: labels.statusPending},
      {const: 'SENDING', title: labels.statusSending},
      {const: 'SENT', title: labels.statusSent},
      {const: 'FAILED', title: labels.statusFailed},
      {const: 'CANCELLED', title: labels.statusCancelled},
    ];
  }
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
