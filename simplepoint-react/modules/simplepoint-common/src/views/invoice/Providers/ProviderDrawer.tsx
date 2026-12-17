import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import {
  type AiVisionModelOption,
  invoiceApi,
  type ProviderCategory,
  type ProviderConfigView,
  type ProviderScope,
} from '@/api/invoice';

export interface ProviderFormValues {
  scopeType: ProviderScope;
  category: ProviderCategory;
  code: string;
  name: string;
  providerType: string;
  endpointUrl?: string;
  appId?: string;
  appKey?: string;
  appSecret?: string;
  clearSecret?: boolean;
  aiVisionModelId?: string;
  promptOverride?: string;
  timeoutMs: number;
  enabled: boolean;
  defaultProvider: boolean;
}

export function defaultProviderFormValues(canManagePlatformProviders: boolean): ProviderFormValues {
  return {
    scopeType: canManagePlatformProviders ? 'PLATFORM' : 'TENANT',
    category: 'OCR',
    code: '',
    name: '',
    providerType: 'HTTP_WEBHOOK',
    endpointUrl: '',
    appId: '',
    appKey: '',
    appSecret: '',
    clearSecret: false,
    aiVisionModelId: '',
    promptOverride: '',
    timeoutMs: 8000,
    enabled: true,
    defaultProvider: false,
  };
}

export function toProviderFormValues(row: ProviderConfigView): ProviderFormValues {
  return {
    scopeType: row.scopeType,
    category: row.category,
    code: row.code,
    name: row.name,
    providerType: row.providerType,
    endpointUrl: row.endpointUrl ?? '',
    appId: row.appId ?? '',
    appKey: row.appKey ?? '',
    appSecret: '',
    clearSecret: false,
    aiVisionModelId: row.extraConfig?.modelDefinitionId ?? '',
    promptOverride: row.extraConfig?.promptOverride ?? '',
    timeoutMs: row.timeoutMs || 8000,
    enabled: row.enabled,
    defaultProvider: row.defaultProvider,
  };
}

interface ProviderDrawerProps {
  open: boolean;
  editing: ProviderConfigView | null;
  formData: ProviderFormValues;
  canManagePlatformProviders: boolean;
  saving: boolean;
  onChange: (next: ProviderFormValues) => void;
  onSubmit: (values: ProviderFormValues) => void;
  onClose: () => void;
}

export default function ProviderDrawer({
  open,
  editing,
  formData,
  canManagePlatformProviders,
  saving,
  onChange,
  onSubmit,
  onClose,
}: ProviderDrawerProps) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const [aiVisionModels, setAiVisionModels] = useState<AiVisionModelOption[]>([]);
  const [loadingAiModels, setLoadingAiModels] = useState(false);

  const isVerification = formData.category === 'VERIFICATION';
  const isAiVision = !isVerification && formData.providerType === 'AI_VISION';
  const isSandbox = formData.providerType === 'BUILTIN_SANDBOX';

  useEffect(() => {
    if (!open || !isAiVision) {
      return;
    }
    const controller = new AbortController();
    setLoadingAiModels(true);
    void invoiceApi
      .listAiVisionModels(controller.signal)
      .then((models) => {
        if (!controller.signal.aborted) {
          setAiVisionModels(Array.isArray(models) ? models : []);
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setAiVisionModels([]);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoadingAiModels(false);
        }
      });
    return () => controller.abort();
  }, [open, isAiVision]);

  const schema = useMemo<RJSFSchema>(() => {
    const savedModelId = formData.aiVisionModelId?.trim() || '';
    const modelOptions: Array<{const: string; title: string}> = [
      {
        const: '',
        title: t('invoice.provider.aiVisionModelAuto', '自动选用最佳可用多模态模型'),
      },
      ...aiVisionModels.map((model) => ({
        const: model.modelDefinitionId,
        title: `${model.displayName} (${model.modelId})${model.providerName ? ` · ${model.providerName}` : ''}${model.multimodal ? ' [多模态]' : ''}`,
      })),
      ...(savedModelId && !aiVisionModels.some((model) => model.modelDefinitionId === savedModelId)
        ? [{const: savedModelId, title: savedModelId}]
        : []),
    ];

    const scopeOptions = canManagePlatformProviders
      ? [
          {
            const: 'PLATFORM',
            title: t('invoice.providers.scopePlatformOption', '平台共享通道'),
          },
        ]
      : [
          {
            const: 'TENANT',
            title: t('invoice.providers.scopeTenantOption', '租户私有通道（覆盖平台默认）'),
          },
        ];

    return {
      type: 'object',
      required: ['scopeType', 'category', 'code', 'name', 'providerType'],
      properties: {
        scopeType: {
          type: 'string',
          title: t('invoice.providers.scopeType', '作用域层级'),
          oneOf: scopeOptions,
        },
        category: {
          type: 'string',
          title: t('invoice.providers.category', '通道类别'),
          oneOf: [
            {const: 'OCR', title: t('invoice.providers.categoryOcr', 'OCR 识别通道')},
            {
              const: 'VERIFICATION',
              title: t('invoice.providers.categoryVerification', '税局验真通道'),
            },
          ],
        },
        code: {
          type: 'string',
          title: t('invoice.providers.form.code', '通道编码（唯一标识）'),
          maxLength: 64,
        },
        name: {
          type: 'string',
          title: t('invoice.providers.name', '通道名称'),
          maxLength: 120,
        },
        providerType: {
          type: 'string',
          title: t('invoice.providers.providerType', '通道驱动类型'),
          oneOf: isVerification
            ? [
                {
                  const: 'BUILTIN_SANDBOX',
                  title: t('invoice.provider.type.builtinSandbox', 'BUILTIN_SANDBOX · 内置沙箱规则验真（免外部密钥）'),
                },
                {
                  const: 'HTTP_WEBHOOK',
                  title: t('invoice.provider.type.httpWebhookVerify', 'HTTP_WEBHOOK · 自定义外部税局/第三方查验接口'),
                },
              ]
            : [
                {
                  const: 'HTTP_WEBHOOK',
                  title: t('invoice.provider.type.httpWebhookOcr', 'HTTP_WEBHOOK · 自定义外部 OCR / 视觉识别接口'),
                },
                {
                  const: 'AI_VISION',
                  title: t('invoice.provider.type.aiVision', '平台 AI 视觉大模型兜底 (AI_VISION)'),
                },
              ],
        },
        ...(isAiVision
          ? {
              aiVisionModelId: {
                type: 'string',
                title: t('invoice.provider.aiVisionModel', 'AI 视觉识别模型（留空自动选用最佳可用多模态模型）'),
                oneOf: modelOptions,
              },
              promptOverride: {
                type: 'string',
                title: t(
                  'invoice.provider.aiVisionPromptOverride',
                  '自定义系统提示词（选填，留空使用内置发票结构化提取提示词）',
                ),
                maxLength: 4000,
              },
            }
          : !isSandbox
            ? {
                endpointUrl: {
                  type: 'string',
                  title: t('invoice.providers.form.endpointUrl', '外部接口地址 (Endpoint URL)'),
                  maxLength: 500,
                },
                appId: {
                  type: 'string',
                  title: t('invoice.providers.form.appId', 'AppId（选填）'),
                  maxLength: 128,
                },
                appKey: {
                  type: 'string',
                  title: t('invoice.providers.form.appKey', 'AppKey / Token（选填）'),
                  maxLength: 256,
                },
                appSecret: {
                  type: 'string',
                  title: editing?.hasSecret
                    ? t('invoice.providers.form.appSecretKeep', '密钥 AppSecret（已存储 {masked}，留空保持不变）', {
                        masked: editing.maskedSecret ?? '****',
                      })
                    : t('invoice.providers.form.appSecret', '密钥 AppSecret（加密落库，永不回显明文）'),
                  maxLength: 256,
                },
                ...(editing?.hasSecret
                  ? {
                      clearSecret: {
                        type: 'boolean',
                        title: t('invoice.providers.form.clearSecret', '清空已存储的密钥'),
                      },
                    }
                  : {}),
              }
            : {}),
        timeoutMs: {
          type: 'integer',
          title: t('invoice.providers.form.timeoutMs', '超时时间（毫秒）'),
          minimum: 1000,
          maximum: 60000,
        },
        enabled: {
          type: 'boolean',
          title: t('invoice.providers.form.enabled', '启用通道'),
        },
        defaultProvider: {
          type: 'boolean',
          title: t('invoice.providers.form.defaultProvider', '设为该类目默认通道'),
        },
      },
    };
  }, [
    aiVisionModels,
    canManagePlatformProviders,
    editing,
    formData.aiVisionModelId,
    isAiVision,
    isSandbox,
    isVerification,
    t,
  ]);

  const uiSchema = useMemo(
    () => ({
      scopeType: {'ui:disabled': true},
      category: {'ui:disabled': Boolean(editing)},
      appSecret: {'ui:widget': 'password'},
      clearSecret: {'ui:widget': 'Switch'},
      promptOverride: {'ui:widget': 'textarea'},
      enabled: {'ui:widget': 'Switch'},
      defaultProvider: {'ui:widget': 'Switch'},
    }),
    [editing],
  );

  const handleFormChange = (nextRaw: ProviderFormValues) => {
    let next = nextRaw;
    if (next.category !== formData.category) {
      const validTypes =
        next.category === 'VERIFICATION' ? ['BUILTIN_SANDBOX', 'HTTP_WEBHOOK'] : ['HTTP_WEBHOOK', 'AI_VISION'];
      if (!validTypes.includes(next.providerType)) {
        next = {
          ...next,
          providerType: next.category === 'VERIFICATION' ? 'BUILTIN_SANDBOX' : 'HTTP_WEBHOOK',
        };
      }
    }
    onChange(next);
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={580}
      locked={saving}
      title={
        editing
          ? t('invoice.providers.editTitle', '编辑通道配置')
          : t('invoice.providers.createTitle', '新增 OCR / 验真通道')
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
              text: t('cancel', '取消'),
              disabled: saving,
              onClick: onClose,
            },
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              icon: 'SaveOutlined',
              text: t('invoice.providers.save', '保存通道'),
              loading: saving,
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      {open ? (
        <>
          {isAiVision ? (
            <Alert
              type={aiVisionModels.length > 0 || loadingAiModels ? 'info' : 'warning'}
              showIcon
              style={{marginBottom: 14}}
              title={
                loadingAiModels
                  ? t('invoice.provider.aiVisionLoadingModels', '正在加载平台可用 AI 视觉模型...')
                  : aiVisionModels.length > 0
                    ? t(
                        'invoice.provider.aiVisionAvailableModels',
                        '当前作用域已发现 {count} 个可用 AI 视觉/多模态模型，无需配置外部 Webhook 地址或密钥',
                        {count: aiVisionModels.length},
                      )
                    : t(
                        'invoice.provider.aiVisionNoModels',
                        '暂未检测到可用的多模态视觉模型，保存后可在 AI 工作台启用多模态模型再测试连接',
                      )
              }
            />
          ) : null}
          <SForm
            key={editing?.id ?? 'new-invoice-provider'}
            ref={formRef}
            hideSubmit
            i18nNamespaces={['invoice', 'common']}
            disabled={saving}
            schema={schema}
            uiSchema={uiSchema}
            formData={formData}
            onChange={(event) => handleFormChange((event.formData ?? formData) as ProviderFormValues)}
            onSubmit={(event) => onSubmit(event.formData as ProviderFormValues)}
          />
        </>
      ) : null}
    </ResourceDrawer>
  );
}
