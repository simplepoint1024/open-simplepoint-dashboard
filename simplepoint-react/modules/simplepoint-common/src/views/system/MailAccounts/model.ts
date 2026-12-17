import type {RJSFSchema} from '@rjsf/utils';
import type {StatusTone} from '@simplepoint/components/StatusTag';
import type {TableSchema} from '@simplepoint/shared/hooks/useSchema';

export type MailSecurityMode = 'STARTTLS' | 'SSL' | 'NONE';

export type MailAccountView = {
  id: string;
  code: string;
  name: string;
  description?: string | null;
  protocol: string;
  host: string;
  port: number;
  username?: string | null;
  hasPassword: boolean;
  fromAddress: string;
  fromName?: string | null;
  replyTo?: string | null;
  securityMode: MailSecurityMode;
  authEnabled: boolean;
  connectionTimeoutMs?: number;
  readTimeoutMs?: number;
  writeTimeoutMs?: number;
  enabled: boolean;
  defaultAccount: boolean;
  dailyLimit: number;
  extraProperties?: Record<string, string>;
  lastTestStatus?: string | null;
  lastTestMessage?: string | null;
  lastTestedAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
  version?: number | null;
};

export type MailAccountUpsertRequest = {
  code: string;
  name: string;
  description?: string;
  protocol: string;
  host: string;
  port: number;
  username?: string;
  password?: string;
  fromAddress: string;
  fromName?: string;
  replyTo?: string;
  securityMode: MailSecurityMode;
  authEnabled: boolean;
  enabled: boolean;
  defaultAccount: boolean;
  dailyLimit: number;
};

export type MailAccountTestRequest = {
  sendTestMail: boolean;
  testRecipient?: string;
};

export type MailAccountTestResult = {
  success: boolean;
  message: string;
  messageId?: string | null;
  testedAt?: string | null;
};

export type MailAccountFormValues = {
  code: string;
  name: string;
  description?: string;
  protocol?: string;
  host: string;
  port: number;
  securityMode: MailSecurityMode;
  authEnabled: boolean;
  username?: string;
  password?: string;
  fromAddress: string;
  fromName?: string;
  replyTo?: string;
  enabled: boolean;
  defaultAccount: boolean;
  dailyLimit: number;
};

export type MailAccountTestFormValues = {
  sendTestMail: boolean;
  testRecipient?: string;
};

export type MailAccountFormLabels = {
  code: string;
  name: string;
  description: string;
  protocol: string;
  host: string;
  port: string;
  securityMode: string;
  authEnabled: string;
  username: string;
  password: string;
  passwordKeepHint: string;
  fromAddress: string;
  fromName: string;
  replyTo: string;
  enabled: string;
  defaultAccount: string;
  dailyLimit: string;
};

export type MailAccountTestLabels = {
  sendTestMail: string;
  testRecipient: string;
};

const trimToUndefined = (value?: string | null): string | undefined => {
  if (typeof value !== 'string') return undefined;
  const trimmed = value.trim();
  return trimmed.length > 0 ? trimmed : undefined;
};

export function defaultPortForSecurityMode(mode: MailSecurityMode): number {
  switch (mode) {
    case 'SSL':
      return 465;
    case 'NONE':
      return 25;
    default:
      return 587;
  }
}

export function defaultMailAccountFormValues(): MailAccountFormValues {
  return {
    code: '',
    name: '',
    description: '',
    protocol: 'SMTP',
    host: '',
    port: 587,
    securityMode: 'STARTTLS',
    authEnabled: true,
    username: '',
    password: '',
    fromAddress: '',
    fromName: '',
    replyTo: '',
    enabled: true,
    defaultAccount: false,
    dailyLimit: 0,
  };
}

export function toMailAccountFormValues(account: MailAccountView): MailAccountFormValues {
  return {
    code: account.code,
    name: account.name,
    description: account.description ?? '',
    protocol: account.protocol || 'SMTP',
    host: account.host,
    port: account.port,
    securityMode: account.securityMode ?? 'STARTTLS',
    authEnabled: account.authEnabled,
    username: account.username ?? '',
    password: '',
    fromAddress: account.fromAddress,
    fromName: account.fromName ?? '',
    replyTo: account.replyTo ?? '',
    enabled: account.enabled,
    defaultAccount: account.defaultAccount,
    dailyLimit: account.dailyLimit ?? 0,
  };
}

export function toMailAccountUpsertPayload(values: MailAccountFormValues, isEdit: boolean): MailAccountUpsertRequest {
  const password = trimToUndefined(values.password);
  return {
    code: values.code.trim(),
    name: values.name.trim(),
    description: trimToUndefined(values.description),
    protocol: trimToUndefined(values.protocol) ?? 'SMTP',
    host: values.host.trim(),
    port: Number(values.port) || defaultPortForSecurityMode(values.securityMode),
    securityMode: values.securityMode,
    authEnabled: Boolean(values.authEnabled),
    username: trimToUndefined(values.username),
    ...(!isEdit || password !== undefined ? {password} : {}),
    fromAddress: values.fromAddress.trim(),
    fromName: trimToUndefined(values.fromName),
    replyTo: trimToUndefined(values.replyTo),
    enabled: Boolean(values.enabled),
    defaultAccount: Boolean(values.defaultAccount),
    dailyLimit: Math.max(0, Number(values.dailyLimit) || 0),
  };
}

export function toMailAccountTestPayload(values: MailAccountTestFormValues): MailAccountTestRequest {
  const sendTestMail = Boolean(values.sendTestMail);
  return {
    sendTestMail,
    ...(sendTestMail ? {testRecipient: trimToUndefined(values.testRecipient)} : {}),
  };
}

export function mailTestStatusTone(status?: string | null): StatusTone {
  const normalized = status?.trim().toUpperCase();
  if (normalized === 'SUCCESS' || normalized === 'OK' || normalized === 'PASSED') {
    return 'success';
  }
  if (normalized === 'FAILED' || normalized === 'ERROR') {
    return 'error';
  }
  return 'neutral';
}

export function buildMailAccountSchema(labels: MailAccountFormLabels, isEdit: boolean): RJSFSchema {
  return {
    type: 'object',
    required: ['code', 'name', 'host', 'port', 'securityMode', 'fromAddress'],
    properties: {
      code: {
        type: 'string',
        title: labels.code,
        minLength: 2,
        maxLength: 64,
        pattern: '^[a-zA-Z0-9][a-zA-Z0-9_.-]{1,63}$',
      },
      name: {
        type: 'string',
        title: labels.name,
        minLength: 1,
        maxLength: 120,
      },
      description: {
        type: 'string',
        title: labels.description,
        maxLength: 500,
      },
      host: {
        type: 'string',
        title: labels.host,
        minLength: 1,
        maxLength: 255,
      },
      port: {
        type: 'integer',
        title: labels.port,
        minimum: 1,
        maximum: 65535,
        default: 587,
      },
      securityMode: {
        type: 'string',
        title: labels.securityMode,
        oneOf: [
          {const: 'STARTTLS', title: 'STARTTLS (587)'},
          {const: 'SSL', title: 'SSL / TLS (465)'},
          {const: 'NONE', title: 'NONE (25)'},
        ],
        default: 'STARTTLS',
      },
      authEnabled: {
        type: 'boolean',
        title: labels.authEnabled,
        default: true,
      },
      username: {
        type: 'string',
        title: labels.username,
        maxLength: 255,
      },
      password: {
        type: 'string',
        title: labels.password,
        ...(isEdit ? {description: labels.passwordKeepHint} : {}),
        maxLength: 512,
      },
      fromAddress: {
        type: 'string',
        format: 'email',
        title: labels.fromAddress,
        maxLength: 255,
      },
      fromName: {
        type: 'string',
        title: labels.fromName,
        maxLength: 160,
      },
      replyTo: {
        type: 'string',
        title: labels.replyTo,
        maxLength: 255,
      },
      dailyLimit: {
        type: 'integer',
        title: labels.dailyLimit,
        minimum: 0,
        maximum: 10000000,
        default: 0,
      },
      enabled: {
        type: 'boolean',
        title: labels.enabled,
        default: true,
      },
      defaultAccount: {
        type: 'boolean',
        title: labels.defaultAccount,
        default: false,
      },
    },
  };
}

export function buildMailAccountTestSchema(labels: MailAccountTestLabels): RJSFSchema {
  return {
    type: 'object',
    properties: {
      sendTestMail: {
        type: 'boolean',
        title: labels.sendTestMail,
        default: false,
      },
      testRecipient: {
        type: 'string',
        format: 'email',
        title: labels.testRecipient,
        maxLength: 255,
      },
    },
    allOf: [
      {
        if: {
          properties: {sendTestMail: {const: true}},
          required: ['sendTestMail'],
        },
        then: {
          required: ['testRecipient'],
          properties: {
            testRecipient: {
              type: 'string',
              format: 'email',
              minLength: 3,
            },
          },
        },
      },
    ],
  };
}

export function enrichMailAccountTableSchema(
  schema: TableSchema,
  labels: {success: string; failure: string},
): TableSchema {
  const next = structuredClone(schema);
  if (next.properties?.securityMode) {
    delete next.properties.securityMode.enum;
    next.properties.securityMode.oneOf = [
      {const: 'STARTTLS', title: 'STARTTLS'},
      {const: 'SSL', title: 'SSL'},
      {const: 'NONE', title: 'NONE'},
    ];
  }
  if (next.properties?.lastTestStatus) {
    delete next.properties.lastTestStatus.enum;
    next.properties.lastTestStatus.oneOf = [
      {const: 'SUCCESS', title: labels.success},
      {const: 'FAILED', title: labels.failure},
    ];
  }
  return next;
}
