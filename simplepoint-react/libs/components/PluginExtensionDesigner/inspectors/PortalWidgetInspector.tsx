import {arrayMove} from '@dnd-kit/sortable';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Card, Divider, Input, Segmented, Space, Tag, Typography, theme} from 'antd';
import TableActions from '../../Table/Actions';
import {nextDesignerId, type PortalWidgetConfig, type PortalWidgetSize, type PortalWidgetStyle} from '../types';
import {FieldRow} from './FieldRow';

const ACCENT_PRESETS = ['#1677ff', '#13c2c2', '#52c41a', '#722ed1', '#fa8c16', '#eb2f96'];

export default function PortalWidgetInspector({
  config,
  disabled,
  onChange,
}: {
  config: PortalWidgetConfig;
  disabled?: boolean;
  onChange: (next: PortalWidgetConfig) => void;
}) {
  const {t} = useI18n();
  const {token} = theme.useToken();

  const moveItem = (from: number, to: number) => {
    if (disabled || from < 0 || to < 0 || from >= config.items.length || to >= config.items.length) {
      return;
    }
    onChange({...config, items: arrayMove(config.items, from, to)});
  };

  const accentLabel = t('plugins.designer.portal.accentColor', '主题强调色');

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <FieldRow label={t('plugins.designer.portal.widgetStyle', '卡片样式')}>
        <Segmented
          block
          disabled={disabled}
          value={config.widgetStyle}
          onChange={(val) => onChange({...config, widgetStyle: val as PortalWidgetStyle})}
          options={[
            {label: 'KPI 指标', value: 'KPI'},
            {label: '快捷入口', value: 'QUICK_LINKS'},
            {label: '指标清单', value: 'METRIC_LIST'},
          ]}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.portal.defaultSize', '默认卡片尺寸')}>
        <Segmented
          block
          disabled={disabled}
          value={config.defaultSize}
          onChange={(val) => onChange({...config, defaultSize: val as PortalWidgetSize})}
          options={[
            {label: '1x1 (标准)', value: '1x1'},
            {label: '2x1 (宽幅)', value: '2x1'},
            {label: '2x2 (大卡片)', value: '2x2'},
          ]}
        />
      </FieldRow>

      <FieldRow label={accentLabel}>
        <Space size={8} wrap role="radiogroup" aria-label={accentLabel}>
          {ACCENT_PRESETS.map((hex) => (
            <span
              key={hex}
              role="radio"
              aria-label={`${accentLabel} ${hex}`}
              aria-checked={config.accentColor === hex}
              tabIndex={disabled ? -1 : 0}
              onClick={() => {
                if (!disabled) onChange({...config, accentColor: hex});
              }}
              onKeyDown={(e) => {
                if (!disabled && (e.key === 'Enter' || e.key === ' ')) {
                  e.preventDefault();
                  onChange({...config, accentColor: hex});
                }
              }}
              style={{
                width: 22,
                height: 22,
                borderRadius: '50%',
                background: hex,
                display: 'inline-block',
                cursor: disabled ? 'not-allowed' : 'pointer',
                border: config.accentColor === hex ? `2px solid ${token.colorText}` : `1px solid ${token.colorBorder}`,
              }}
            />
          ))}
          <Input
            size="small"
            disabled={disabled}
            value={config.accentColor}
            style={{width: 100}}
            onChange={(e) => onChange({...config, accentColor: e.target.value})}
          />
        </Space>
      </FieldRow>

      <FieldRow label={t('plugins.designer.portal.summaryText', '卡片副标题说明')}>
        <Input
          disabled={disabled}
          value={config.summaryText}
          placeholder="例如：汇总当前工作空间业务待办"
          onChange={(e) => onChange({...config, summaryText: e.target.value})}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.portal.dataEndpoint', '数据源接口（可选）')}>
        <Input
          disabled={disabled}
          value={config.dataEndpoint}
          placeholder="/common/plugins/extensions/active"
          onChange={(e) => onChange({...config, dataEndpoint: e.target.value})}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.portal.actionRoute', '点击跳转路由（可选）')}>
        <Input
          disabled={disabled}
          value={config.actionRoute}
          placeholder="/app/workbench"
          onChange={(e) => onChange({...config, actionRoute: e.target.value})}
        />
      </FieldRow>

      <Divider style={{margin: '4px 0'}} />

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
        <Typography.Text strong style={{fontSize: 13}}>
          {t('plugins.designer.portal.items', '卡片展示条目')} ({config.items.length})
        </Typography.Text>
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addPortalItem',
              sort: 1,
              icon: 'PlusOutlined',
              text: t('plugins.designer.addItem', '新增条目'),
              disabled,
              onClick: () =>
                onChange({
                  ...config,
                  items: [
                    ...config.items,
                    {
                      id: nextDesignerId('pi'),
                      label: `业务项 ${config.items.length + 1}`,
                      value: '0',
                      route: '',
                    },
                  ],
                }),
            },
          ]}
        />
      </div>

      <Space orientation="vertical" size={8} style={{width: '100%'}}>
        {config.items.map((item, idx) => (
          <Card key={item.id} size="small" styles={{body: {padding: 8}}}>
            <Space orientation="vertical" size={6} style={{width: '100%'}}>
              <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
                <Tag style={{marginInlineEnd: 0}}>#{idx + 1}</Tag>
                <TableActions
                  appearance="row"
                  selectedKeys={[item.id]}
                  selectedRows={[item]}
                  buttons={[
                    {
                      key: 'up',
                      sort: 1,
                      icon: 'ArrowUpOutlined',
                      text: t('plugins.designer.moveUp', '上移'),
                      disabled: disabled || idx === 0,
                      onClick: () => moveItem(idx, idx - 1),
                    },
                    {
                      key: 'down',
                      sort: 2,
                      icon: 'ArrowDownOutlined',
                      text: t('plugins.designer.moveDown', '下移'),
                      disabled: disabled || idx === config.items.length - 1,
                      onClick: () => moveItem(idx, idx + 1),
                    },
                    {
                      key: 'remove',
                      sort: 3,
                      danger: true,
                      icon: 'DeleteOutlined',
                      text: t('plugins.designer.remove', '删除'),
                      disabled,
                      onClick: () =>
                        onChange({
                          ...config,
                          items: config.items.filter((entry) => entry.id !== item.id),
                        }),
                    },
                  ]}
                />
              </div>
              <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6}}>
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="标签"
                  value={item.label}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      items: config.items.map((entry) =>
                        entry.id === item.id ? {...entry, label: e.target.value} : entry,
                      ),
                    })
                  }
                />
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="展示值 / 徽标"
                  value={item.value}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      items: config.items.map((entry) =>
                        entry.id === item.id ? {...entry, value: e.target.value} : entry,
                      ),
                    })
                  }
                />
              </div>
              <Input
                size="small"
                disabled={disabled}
                placeholder="路由路径（可选，如 /app/expense）"
                value={item.route ?? ''}
                onChange={(e) =>
                  onChange({
                    ...config,
                    items: config.items.map((entry) =>
                      entry.id === item.id ? {...entry, route: e.target.value} : entry,
                    ),
                  })
                }
              />
            </Space>
          </Card>
        ))}
      </Space>
    </Space>
  );
}
