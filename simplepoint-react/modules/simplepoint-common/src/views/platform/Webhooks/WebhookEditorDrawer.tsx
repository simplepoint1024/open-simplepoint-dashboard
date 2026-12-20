import type {FormValidation, RJSFSchema, UiSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {useCallback, useMemo, useRef} from 'react';
import type {WebhookSubscriptionView} from '@/api/webhooks';
import {DEFAULT_WEBHOOK_EVENTS, type WebhookFormValues, parseCustomHeadersJson, webhookEventLabel} from './model';

interface WebhookEditorDrawerProps {
  open: boolean;
  editing: WebhookSubscriptionView | null;
  supportedEventTypes: readonly string[];
  formData: WebhookFormValues;
  saving: boolean;
  onChange: (next: WebhookFormValues) => void;
  onSubmit: (values: WebhookFormValues) => void;
  onClose: () => void;
}

export default function WebhookEditorDrawer({
  open,
  editing,
  supportedEventTypes,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: WebhookEditorDrawerProps) {
  const {t} = useI18n();
  const pageSelected = usePageSelected();
  const formRef = useRef<SFormHandle>(null);

  const eventOptions = useMemo(() => {
    const base = supportedEventTypes.length > 0 ? supportedEventTypes : DEFAULT_WEBHOOK_EVENTS;
    const merged = new Set<string>(['*', ...base, ...(formData.eventTypes ?? [])]);
    return [...merged].map((evt) => ({const: evt, title: webhookEventLabel(evt, t)}));
  }, [formData.eventTypes, supportedEventTypes, t]);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['code', 'name', 'targetUrl', 'eventTypes'],
      properties: {
        code: {
          type: 'string',
          title: t('notifications.webhooks.field.code', '订阅编码'),
          pattern: '^[A-Za-z0-9._-]{2,64}$',
          maxLength: 64,
        },
        name: {
          type: 'string',
          title: t('notifications.webhooks.field.name', '订阅名称'),
          maxLength: 120,
        },
        targetUrl: {
          type: 'string',
          title: t('notifications.webhooks.field.targetUrl', '目标回调地址 (HTTPS / HTTP)'),
          maxLength: 512,
        },
        eventTypes: {
          type: 'array',
          title: t('notifications.webhooks.field.eventTypes', '订阅事件类型'),
          minItems: 1,
          uniqueItems: true,
          items: {
            type: 'string',
            oneOf: eventOptions,
          },
        },
        signingSecret: {
          type: 'string',
          title: editing?.signingSecretConfigured
            ? t(
                'notifications.webhooks.form.signingSecretKeep',
                'HMAC-SHA256 签名密钥（已配置 {masked}，留空保持不变）',
                {
                  masked: editing.signingSecretPreview ?? '****',
                },
              )
            : t('notifications.webhooks.form.signingSecret', 'HMAC-SHA256 签名密钥（选填，服务端加密存储）'),
          maxLength: 256,
        },
        customHeadersJson: {
          type: 'string',
          title: t('notifications.webhooks.field.customHeaders', '自定义请求头 JSON（选填）'),
          maxLength: 4000,
        },
        timeoutMillis: {
          type: 'integer',
          title: t('notifications.webhooks.field.timeoutMillis', '请求超时时间（毫秒，1000 - 30000）'),
          minimum: 1000,
          maximum: 30000,
        },
        maxRetries: {
          type: 'integer',
          title: t('notifications.webhooks.field.maxRetries', '失败最大重试次数（0 - 5）'),
          minimum: 0,
          maximum: 5,
        },
        enabled: {
          type: 'boolean',
          title: t('notifications.webhooks.field.enabled', '启用订阅'),
        },
      },
    }),
    [editing, eventOptions, t],
  );

  const uiSchema = useMemo<UiSchema>(
    () => ({
      code: {
        'ui:placeholder': t('notifications.webhooks.placeholder.code', '例如：erp-content-hook'),
      },
      targetUrl: {
        'ui:placeholder': 'https://hooks.example.com/simplepoint/events',
      },
      eventTypes: {
        'ui:widget': 'select',
        'ui:placeholder': t('notifications.webhooks.placeholder.eventTypes', '请选择至少一个事件类型'),
      },
      signingSecret: {
        'ui:widget': 'password',
        'ui:placeholder': editing?.signingSecretConfigured
          ? t('notifications.webhooks.placeholder.secretMasked', '已配置 {masked}，留空保持原密钥', {
              masked: editing.signingSecretPreview ?? '****',
            })
          : t('notifications.webhooks.placeholder.secretNew', '输入签名密钥，用于计算 X-SimplePoint-Signature'),
        'ui:options': {autoComplete: 'new-password'},
      },
      customHeadersJson: {
        'ui:widget': 'textarea',
        'ui:placeholder': '{"X-App-Channel":"ops-bridge"}',
        'ui:options': {rows: 3},
      },
      enabled: {'ui:widget': 'Switch'},
    }),
    [editing, t],
  );

  const customValidate = useCallback(
    (values: unknown, errors: FormValidation<unknown>) => {
      const data = values as Partial<WebhookFormValues> | undefined;
      const raw = data?.customHeadersJson?.trim();
      if (raw) {
        try {
          parseCustomHeadersJson(raw);
        } catch {
          const fieldError = (errors as unknown as Record<string, {addError?: (msg: string) => void}>)
            .customHeadersJson;
          fieldError?.addError?.(
            t('notifications.webhooks.error.invalidHeader', '自定义请求头必须为合法的 JSON 字符串键值对象'),
          );
        }
      }
      return errors;
    },
    [t],
  );

  const visible = pageSelected && open;

  return (
    <ResourceDrawer
      open={visible}
      placement="right"
      defaultWidth={640}
      locked={saving}
      title={
        editing
          ? t('notifications.webhooks.editTitle', '编辑出站 Webhook 订阅')
          : t('notifications.webhooks.createTitle', '新建出站 Webhook 订阅')
      }
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 0,
              text: t('common.cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('common.save', '保存'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {visible ? (
        <SForm
          key={editing?.id ?? 'new-webhook-subscription'}
          ref={formRef}
          hideSubmit
          i18nNamespaces={['notifications', 'common']}
          disabled={saving}
          schema={schema}
          uiSchema={uiSchema}
          formData={formData}
          customValidate={customValidate}
          onChange={(event) => onChange((event.formData ?? formData) as WebhookFormValues)}
          onSubmit={(event) => onSubmit(event.formData as WebhookFormValues)}
        />
      ) : null}
    </ResourceDrawer>
  );
}
