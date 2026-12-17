import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Card, Divider, Input, InputNumber, Segmented, Select, Space, Typography} from 'antd';
import TableActions from '../../Table/Actions';
import {
  nextDesignerId,
  type ProviderAuthType,
  type ProviderChannelCategory,
  type ProviderChannelConfig,
  type ProviderHttpMethod,
} from '../types';
import {FieldRow} from './FieldRow';

const AUTH_TYPE_OPTIONS: Array<{value: ProviderAuthType; label: string}> = [
  {value: 'NONE', label: '无鉴权 (NONE)'},
  {value: 'BEARER', label: 'Bearer Token'},
  {value: 'API_KEY_HEADER', label: 'API Key Header'},
  {value: 'HMAC_SHA256', label: 'HMAC-SHA256 签名'},
];

export default function ProviderChannelInspector({
  config,
  disabled,
  onChange,
}: {
  config: ProviderChannelConfig;
  disabled?: boolean;
  onChange: (next: ProviderChannelConfig) => void;
}) {
  const {t} = useI18n();

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <FieldRow label={t('plugins.designer.provider.category', '能力通道分类')}>
        <Segmented
          block
          disabled={disabled}
          value={config.category}
          onChange={(val) => onChange({...config, category: val as ProviderChannelCategory})}
          options={[
            {label: 'OCR', value: 'OCR'},
            {label: '验真', value: 'VERIFICATION'},
            {label: 'Webhook', value: 'WEBHOOK'},
            {label: '通知', value: 'NOTIFICATION'},
          ]}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.provider.httpMethod', 'HTTP 请求方法')}>
        <Segmented
          block
          disabled={disabled}
          value={config.httpMethod}
          onChange={(val) => onChange({...config, httpMethod: val as ProviderHttpMethod})}
          options={[
            {label: 'POST', value: 'POST'},
            {label: 'GET', value: 'GET'},
            {label: 'PUT', value: 'PUT'},
          ]}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.provider.pathTemplate', '相对路径模板')}>
        <Input
          disabled={disabled}
          value={config.pathTemplate}
          placeholder="/v1/ocr/parse"
          onChange={(e) => onChange({...config, pathTemplate: e.target.value})}
        />
      </FieldRow>

      <div style={{display: 'grid', gridTemplateColumns: '1fr 120px', gap: 8}}>
        <FieldRow label={t('plugins.designer.provider.authType', '鉴权方式')}>
          <Select<ProviderAuthType>
            disabled={disabled}
            value={config.authType}
            options={AUTH_TYPE_OPTIONS}
            onChange={(authType) => onChange({...config, authType})}
          />
        </FieldRow>

        <FieldRow label={t('plugins.designer.provider.timeoutMs', '超时 (ms)')}>
          <InputNumber
            disabled={disabled}
            min={500}
            max={60000}
            step={500}
            style={{width: '100%'}}
            value={config.timeoutMs}
            onChange={(val) => onChange({...config, timeoutMs: Number(val) || 5000})}
          />
        </FieldRow>
      </div>

      <Divider style={{margin: '4px 0'}} />

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
        <Typography.Text strong style={{fontSize: 13}}>
          {t('plugins.designer.provider.fieldMappings', 'JSONPath 字段映射')} ({config.fieldMappings.length})
        </Typography.Text>
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addMapping',
              sort: 1,
              icon: 'PlusOutlined',
              text: t('plugins.designer.provider.addMapping', '新增映射'),
              disabled,
              onClick: () =>
                onChange({
                  ...config,
                  fieldMappings: [
                    ...config.fieldMappings,
                    {
                      id: nextDesignerId('fm'),
                      targetField: `target_${config.fieldMappings.length + 1}`,
                      jsonPath: '$.data.value',
                    },
                  ],
                }),
            },
          ]}
        />
      </div>

      <Space orientation="vertical" size={8} style={{width: '100%'}}>
        {config.fieldMappings.map((mapping) => (
          <Card key={mapping.id} size="small" styles={{body: {padding: 8}}}>
            <Space orientation="vertical" size={6} style={{width: '100%'}}>
              <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6}}>
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="目标字段名"
                  value={mapping.targetField}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      fieldMappings: config.fieldMappings.map((m) =>
                        m.id === mapping.id ? {...m, targetField: e.target.value} : m,
                      ),
                    })
                  }
                />
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="$.data.field"
                  value={mapping.jsonPath}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      fieldMappings: config.fieldMappings.map((m) =>
                        m.id === mapping.id ? {...m, jsonPath: e.target.value} : m,
                      ),
                    })
                  }
                />
              </div>
              <div style={{display: 'flex', justifyContent: 'flex-end'}}>
                <TableActions
                  appearance="row"
                  selectedKeys={[mapping.id]}
                  selectedRows={[mapping]}
                  buttons={[
                    {
                      key: 'removeMapping',
                      sort: 1,
                      danger: true,
                      icon: 'DeleteOutlined',
                      text: t('plugins.designer.remove', '删除'),
                      disabled,
                      onClick: () =>
                        onChange({
                          ...config,
                          fieldMappings: config.fieldMappings.filter((m) => m.id !== mapping.id),
                        }),
                    },
                  ]}
                />
              </div>
            </Space>
          </Card>
        ))}
      </Space>
    </Space>
  );
}
