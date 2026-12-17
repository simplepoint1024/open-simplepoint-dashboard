import {arrayMove} from '@dnd-kit/sortable';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Card, Divider, Input, Segmented, Select, Space, Tag, Typography} from 'antd';
import TableActions from '../../Table/Actions';
import {
  nextDesignerId,
  type AnalyticsChartType,
  type AnalyticsDataSourceConfig,
  type AnalyticsMetricFormat,
} from '../types';
import {FieldRow} from './FieldRow';

const METRIC_FORMAT_OPTIONS: Array<{value: AnalyticsMetricFormat; label: string}> = [
  {value: 'NUMBER', label: '数字 (NUMBER)'},
  {value: 'CURRENCY', label: '金额 (CURRENCY)'},
  {value: 'PERCENT', label: '百分比 (PERCENT)'},
];

export default function AnalyticsDataSourceInspector({
  config,
  disabled,
  onChange,
}: {
  config: AnalyticsDataSourceConfig;
  disabled?: boolean;
  onChange: (next: AnalyticsDataSourceConfig) => void;
}) {
  const {t} = useI18n();

  const moveMetric = (from: number, to: number) => {
    if (disabled || from < 0 || to < 0 || from >= config.metrics.length || to >= config.metrics.length) {
      return;
    }
    onChange({...config, metrics: arrayMove(config.metrics, from, to)});
  };

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <FieldRow label={t('plugins.designer.analytics.chartType', '默认图表类型')}>
        <Segmented
          block
          disabled={disabled}
          value={config.chartType}
          onChange={(val) => onChange({...config, chartType: val as AnalyticsChartType})}
          options={[
            {label: 'KPI', value: 'KPI'},
            {label: '柱状图', value: 'BAR'},
            {label: '趋势图', value: 'LINE'},
            {label: '环形图', value: 'DONUT'},
          ]}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.analytics.dataEndpoint', '查询接口端点')}>
        <Input
          disabled={disabled}
          value={config.dataEndpoint}
          placeholder="/app/analytics/query"
          onChange={(e) => onChange({...config, dataEndpoint: e.target.value})}
        />
      </FieldRow>

      <FieldRow
        label={t('plugins.designer.analytics.dimensions', '分组维度（逗号分隔）')}
        hint="例如 month, department, region"
      >
        <Input
          disabled={disabled}
          value={config.dimensions.join(', ')}
          placeholder="month, department"
          onChange={(e) =>
            onChange({
              ...config,
              dimensions: e.target.value
                .split(/[,，]/)
                .map((item) => item.trim())
                .filter(Boolean),
            })
          }
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.analytics.drillRoute', '点击下钻路由（可选）')}>
        <Input
          disabled={disabled}
          value={config.drillRoute}
          placeholder="/app/workbench"
          onChange={(e) => onChange({...config, drillRoute: e.target.value})}
        />
      </FieldRow>

      <Divider style={{margin: '4px 0'}} />

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
        <Typography.Text strong style={{fontSize: 13}}>
          {t('plugins.designer.analytics.metrics', '统计度量指标')} ({config.metrics.length})
        </Typography.Text>
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addMetric',
              sort: 1,
              icon: 'PlusOutlined',
              text: t('plugins.designer.analytics.addMetric', '新增指标'),
              disabled,
              onClick: () =>
                onChange({
                  ...config,
                  metrics: [
                    ...config.metrics,
                    {
                      id: nextDesignerId('am'),
                      key: `metric_${config.metrics.length + 1}`,
                      label: `新指标 ${config.metrics.length + 1}`,
                      unit: '',
                      format: 'NUMBER',
                    },
                  ],
                }),
            },
          ]}
        />
      </div>

      <Space orientation="vertical" size={8} style={{width: '100%'}}>
        {config.metrics.map((metric, idx) => (
          <Card key={metric.id} size="small" styles={{body: {padding: 8}}}>
            <Space orientation="vertical" size={6} style={{width: '100%'}}>
              <div style={{display: 'flex', justifyContent: 'space-between', alignItems: 'center'}}>
                <Tag style={{marginInlineEnd: 0}}>#{idx + 1}</Tag>
                <TableActions
                  appearance="row"
                  selectedKeys={[metric.id]}
                  selectedRows={[metric]}
                  buttons={[
                    {
                      key: 'up',
                      sort: 1,
                      icon: 'ArrowUpOutlined',
                      text: t('plugins.designer.moveUp', '上移'),
                      disabled: disabled || idx === 0,
                      onClick: () => moveMetric(idx, idx - 1),
                    },
                    {
                      key: 'down',
                      sort: 2,
                      icon: 'ArrowDownOutlined',
                      text: t('plugins.designer.moveDown', '下移'),
                      disabled: disabled || idx === config.metrics.length - 1,
                      onClick: () => moveMetric(idx, idx + 1),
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
                          metrics: config.metrics.filter((m) => m.id !== metric.id),
                        }),
                    },
                  ]}
                />
              </div>
              <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6}}>
                <Input
                  size="small"
                  disabled={disabled}
                  prefix={
                    <Typography.Text type="secondary" style={{fontSize: 11}}>
                      Key
                    </Typography.Text>
                  }
                  value={metric.key}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      metrics: config.metrics.map((m) => (m.id === metric.id ? {...m, key: e.target.value} : m)),
                    })
                  }
                />
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="指标名称"
                  value={metric.label}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      metrics: config.metrics.map((m) => (m.id === metric.id ? {...m, label: e.target.value} : m)),
                    })
                  }
                />
              </div>
              <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 6}}>
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="单位（如 元 / 笔）"
                  value={metric.unit ?? ''}
                  onChange={(e) =>
                    onChange({
                      ...config,
                      metrics: config.metrics.map((m) => (m.id === metric.id ? {...m, unit: e.target.value} : m)),
                    })
                  }
                />
                <Select<AnalyticsMetricFormat>
                  size="small"
                  disabled={disabled}
                  value={metric.format ?? 'NUMBER'}
                  options={METRIC_FORMAT_OPTIONS}
                  onChange={(format) =>
                    onChange({
                      ...config,
                      metrics: config.metrics.map((m) => (m.id === metric.id ? {...m, format} : m)),
                    })
                  }
                />
              </div>
            </Space>
          </Card>
        ))}
      </Space>
    </Space>
  );
}
