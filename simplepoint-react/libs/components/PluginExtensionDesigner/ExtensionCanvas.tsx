import {useDroppable} from '@dnd-kit/core';
import {SortableContext, useSortable, verticalListSortingStrategy} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import TableActions from '../Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {HolderOutlined, LockOutlined, RightOutlined, createIcon} from '@simplepoint/shared/types/icon';
import {Badge, Card, Divider, Empty, Space, Tag, Tooltip, Typography, theme} from 'antd';
import type {KeyboardEvent} from 'react';
import {
  EXTENSION_KIND_META,
  type AnalyticsDataSourceConfig,
  type DesignerExtensionItem,
  type FormComponentConfig,
  type PortalWidgetConfig,
  type ProviderChannelConfig,
} from './types';

export interface ExtensionCanvasProps {
  extensions: DesignerExtensionItem[];
  selectedId: string | null;
  disabled?: boolean;
  onSelect: (id: string) => void;
  onMove: (fromIndex: number, toIndex: number) => void;
  onDuplicate: (id: string) => void;
  onRemove: (id: string) => void;
}

function summarizeExtension(item: DesignerExtensionItem): string {
  switch (item.extensionType) {
    case 'FORM_COMPONENT':
      return `${item.config.subFields.length} 个子字段 · ${item.config.layoutColumns} 列布局`;
    case 'PORTAL_WIDGET':
      return `${item.config.widgetStyle} · ${item.config.defaultSize} · ${item.config.items.length} 项`;
    case 'ANALYTICS_DATASOURCE':
      return `${item.config.chartType} · ${item.config.metrics.length} 指标 · ${item.config.dimensions.length} 维度`;
    case 'PROVIDER_CHANNEL':
      return `${item.config.category} · ${item.config.httpMethod} · ${item.config.authType}`;
  }
}

function renderFallbackSnapshotPreview(config: FormComponentConfig): string {
  const template = config.fallbackDisplayTemplate?.trim();
  if (!template) {
    return '未配置降级模板（建议配置 {{fieldKey}} 摘要）';
  }
  const sampleMap = new Map<string, string>();
  for (const field of config.subFields) {
    const sample =
      field.defaultValue?.trim() ||
      (field.fieldType === 'DECIMAL'
        ? '1,280.00'
        : field.fieldType === 'INTEGER'
          ? '3'
          : field.fieldType === 'DATE'
            ? '2026-12-17'
            : field.fieldType === 'CHOICE'
              ? (field.choices?.[0] ?? '默认选项')
              : field.fieldType === 'ATTACHMENT'
                ? 'voucher.pdf'
                : `${field.label || field.key}示例`);
    sampleMap.set(field.key, sample);
  }
  return template.replace(/\{\{\s*([a-zA-Z0-9_.-]+)\s*\}\}/g, (_, key: string) => {
    return sampleMap.get(key) ?? `[${key}]`;
  });
}

function FormComponentLivePreview({title, config}: {title: string; config: FormComponentConfig}) {
  const {token} = theme.useToken();
  const snapshotText = renderFallbackSnapshotPreview(config);

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: config.layoutColumns === 2 ? 'repeat(2, minmax(0, 1fr))' : 'minmax(0, 1fr)',
          gap: 12,
        }}
      >
        {config.subFields.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无子字段，请在右侧属性栏添加" />
        ) : (
          config.subFields.map((field) => (
            <div
              key={field.id}
              style={{
                padding: '10px 12px',
                borderRadius: token.borderRadius,
                border: `1px solid ${token.colorBorderSecondary}`,
                background: token.colorBgLayout,
              }}
            >
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: 6,
                  marginBottom: 6,
                }}
              >
                <Space size={4}>
                  {field.required ? <Typography.Text type="danger">*</Typography.Text> : null}
                  <Typography.Text strong style={{fontSize: 13}}>
                    {field.label || field.key}
                  </Typography.Text>
                </Space>
                <Tag style={{marginInlineEnd: 0, fontSize: 11}}>{field.fieldType}</Tag>
              </div>

              <div
                style={{
                  minHeight: 30,
                  padding: '4px 10px',
                  borderRadius: token.borderRadiusSM,
                  border: `1px solid ${token.colorBorder}`,
                  background: token.colorBgContainer,
                  color: field.defaultValue ? token.colorText : token.colorTextQuaternary,
                  fontSize: 12,
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                }}
              >
                <span>
                  {field.defaultValue ||
                    (field.fieldType === 'DATE'
                      ? 'YYYY-MM-DD'
                      : field.fieldType === 'ATTACHMENT'
                        ? '点击上传凭证附件...'
                        : field.fieldType === 'CHOICE'
                          ? field.choices?.join(' / ') || '请选择选项'
                          : `请输入${field.label || field.key}`)}
                </span>
                {field.autoFillTarget ? (
                  <Tooltip title={`自动回填目标字段: ${field.autoFillTarget}`}>
                    <Tag color="blue" style={{marginInlineEnd: 0, fontSize: 10}}>
                      → {field.autoFillTarget}
                    </Tag>
                  </Tooltip>
                ) : null}
              </div>
            </div>
          ))
        )}
      </div>

      <div
        style={{
          padding: '8px 12px',
          borderRadius: token.borderRadius,
          background: token.colorWarningBg,
          border: `1px dashed ${token.colorWarningBorder}`,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 8,
          flexWrap: 'wrap',
        }}
      >
        <Space size={6}>
          <Tag color="warning" style={{marginInlineEnd: 0}}>
            只读降级快照
          </Tag>
          <Typography.Text style={{fontSize: 12}}>
            {title}：{snapshotText}
          </Typography.Text>
        </Space>
        <Typography.Text type="secondary" code style={{fontSize: 11}}>
          {config.fallbackDisplayTemplate || '—'}
        </Typography.Text>
      </div>
    </Space>
  );
}

function PortalWidgetLivePreview({title, config}: {title: string; config: PortalWidgetConfig}) {
  const {token} = theme.useToken();
  const accent = config.accentColor?.trim() || token.colorPrimary;

  return (
    <div
      style={{
        borderRadius: token.borderRadiusLG,
        border: `1px solid ${token.colorBorderSecondary}`,
        overflow: 'hidden',
        background: token.colorBgContainer,
      }}
    >
      <div
        style={{
          height: 5,
          background: accent,
        }}
      />
      <div style={{padding: '12px 14px'}}>
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 8,
            marginBottom: 6,
          }}
        >
          <Space size={8}>
            <Badge color={accent} />
            <Typography.Text strong style={{fontSize: 14}}>
              {title}
            </Typography.Text>
          </Space>
          <Space size={4}>
            <Tag color="green" style={{marginInlineEnd: 0}}>
              {config.widgetStyle}
            </Tag>
            <Tag style={{marginInlineEnd: 0}}>{config.defaultSize}</Tag>
          </Space>
        </div>

        {config.summaryText ? (
          <Typography.Paragraph type="secondary" style={{fontSize: 12, marginBottom: 12}}>
            {config.summaryText}
          </Typography.Paragraph>
        ) : null}

        {config.items.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无卡片数据项" />
        ) : config.widgetStyle === 'KPI' ? (
          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(120px, 1fr))',
              gap: 10,
            }}
          >
            {config.items.map((entry) => (
              <div
                key={entry.id}
                style={{
                  padding: '10px 12px',
                  borderRadius: token.borderRadius,
                  background: token.colorFillAlter,
                  border: `1px solid ${token.colorBorderSecondary}`,
                }}
              >
                <Typography.Text type="secondary" style={{fontSize: 12, display: 'block'}}>
                  {entry.label || '未命名指标'}
                </Typography.Text>
                <Typography.Text strong style={{fontSize: 22, color: accent}}>
                  {entry.value || '0'}
                </Typography.Text>
              </div>
            ))}
          </div>
        ) : config.widgetStyle === 'QUICK_LINKS' ? (
          <Space size={[8, 8]} wrap>
            {config.items.map((entry) => (
              <div
                key={entry.id}
                style={{
                  padding: '8px 12px',
                  borderRadius: token.borderRadius,
                  border: `1px solid ${token.colorBorderSecondary}`,
                  background: token.colorBgLayout,
                  display: 'inline-flex',
                  alignItems: 'center',
                  gap: 8,
                }}
              >
                <Typography.Text strong style={{fontSize: 13}}>
                  {entry.label || '快捷入口'}
                </Typography.Text>
                {entry.value ? <Tag style={{marginInlineEnd: 0}}>{entry.value}</Tag> : null}
                {entry.route ? (
                  <Typography.Text type="secondary" code style={{fontSize: 11}}>
                    {entry.route}
                  </Typography.Text>
                ) : null}
              </div>
            ))}
          </Space>
        ) : (
          <Space orientation="vertical" size={6} style={{width: '100%'}}>
            {config.items.map((entry) => (
              <div
                key={entry.id}
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  padding: '6px 10px',
                  borderRadius: token.borderRadiusSM,
                  background: token.colorFillAlter,
                }}
              >
                <Typography.Text style={{fontSize: 13}}>{entry.label || '条目'}</Typography.Text>
                <Typography.Text strong style={{color: accent}}>
                  {entry.value || '—'}
                </Typography.Text>
              </div>
            ))}
          </Space>
        )}

        {config.dataEndpoint || config.actionRoute ? (
          <>
            <Divider style={{margin: '10px 0 8px'}} />
            <Space size={8} wrap>
              {config.dataEndpoint ? (
                <Typography.Text type="secondary" style={{fontSize: 11}}>
                  数据接口: <Typography.Text code>{config.dataEndpoint}</Typography.Text>
                </Typography.Text>
              ) : null}
              {config.actionRoute ? (
                <Typography.Text type="secondary" style={{fontSize: 11}}>
                  跳转路由: <Typography.Text code>{config.actionRoute}</Typography.Text>
                </Typography.Text>
              ) : null}
            </Space>
          </>
        ) : null}
      </div>
    </div>
  );
}

function formatPreviewMetricValue(format?: string, unit?: string, index = 0): string {
  if (format === 'CURRENCY') {
    return `¥${(128400 + index * 34200).toLocaleString()}`;
  }
  if (format === 'PERCENT') {
    return `${(94.6 - index * 4.2).toFixed(1)}%`;
  }
  return `${(320 + index * 85).toLocaleString()}${unit ? ` ${unit}` : ''}`;
}

function AnalyticsDataSourceLivePreview({title, config}: {title: string; config: AnalyticsDataSourceConfig}) {
  const {token} = theme.useToken();
  const sampleBars = [68, 92, 54, 84, 76];

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8}}>
        <Space size={6} wrap>
          <Typography.Text strong>{title}</Typography.Text>
          <Tag color="gold" style={{marginInlineEnd: 0}}>
            {config.chartType}
          </Tag>
        </Space>
        {config.drillRoute ? (
          <Typography.Text type="secondary" style={{fontSize: 11}}>
            下钻: <Typography.Text code>{config.drillRoute}</Typography.Text>
          </Typography.Text>
        ) : null}
      </div>

      {/* Metrics KPI strip */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fit, minmax(140px, 1fr))',
          gap: 10,
        }}
      >
        {config.metrics.length === 0 ? (
          <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="请在右侧添加统计指标" />
        ) : (
          config.metrics.map((metric, idx) => (
            <div
              key={metric.id}
              style={{
                padding: '10px 12px',
                borderRadius: token.borderRadius,
                background: token.colorFillAlter,
                border: `1px solid ${token.colorBorderSecondary}`,
              }}
            >
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                {metric.label || metric.key}
              </Typography.Text>
              <div style={{fontSize: 18, fontWeight: 600, color: token.colorPrimary, marginTop: 2}}>
                {formatPreviewMetricValue(metric.format, metric.unit, idx)}
              </div>
              <Space size={4} style={{marginTop: 4}}>
                <Typography.Text code style={{fontSize: 10}}>
                  {metric.key}
                </Typography.Text>
                {metric.format ? <Tag style={{marginInlineEnd: 0, fontSize: 10}}>{metric.format}</Tag> : null}
              </Space>
            </div>
          ))
        )}
      </div>

      {/* Lightweight chart preview */}
      <div
        style={{
          padding: '12px 14px',
          borderRadius: token.borderRadius,
          border: `1px solid ${token.colorBorderSecondary}`,
          background: token.colorBgLayout,
        }}
      >
        {config.chartType === 'DONUT' ? (
          <Space size={16} align="center">
            <div
              style={{
                width: 64,
                height: 64,
                borderRadius: '50%',
                background: `conic-gradient(${token.colorPrimary} 0deg 210deg, #13c2c2 210deg 305deg, ${token.colorBorder} 305deg 360deg)`,
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <div
                style={{
                  width: 38,
                  height: 38,
                  borderRadius: '50%',
                  background: token.colorBgContainer,
                }}
              />
            </div>
            <Space orientation="vertical" size={2}>
              <Typography.Text strong style={{fontSize: 12}}>
                占比环形图预览
              </Typography.Text>
              <Typography.Text type="secondary" style={{fontSize: 12}}>
                维度：{config.dimensions.length > 0 ? config.dimensions.join(' / ') : '未配置维度'}
              </Typography.Text>
            </Space>
          </Space>
        ) : (
          <div style={{display: 'flex', alignItems: 'flex-end', gap: 10, height: 68}}>
            {sampleBars.map((heightPct, idx) => (
              <div
                key={idx}
                style={{
                  flex: 1,
                  height: `${heightPct}%`,
                  borderRadius: `${token.borderRadiusSM}px ${token.borderRadiusSM}px 0 0`,
                  background:
                    config.chartType === 'LINE'
                      ? `linear-gradient(180deg, ${token.colorPrimary} 0%, ${token.colorPrimaryBg} 100%)`
                      : idx % 2 === 0
                        ? token.colorPrimary
                        : '#13c2c2',
                  opacity: 0.85,
                }}
              />
            ))}
          </div>
        )}
      </div>

      <Space size={6} wrap>
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          维度切片:
        </Typography.Text>
        {config.dimensions.length > 0 ? (
          config.dimensions.map((dim) => (
            <Tag key={dim} style={{marginInlineEnd: 0}}>
              {dim}
            </Tag>
          ))
        ) : (
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            无
          </Typography.Text>
        )}
        {config.dataEndpoint ? (
          <Typography.Text type="secondary" style={{fontSize: 11}}>
            · 接口 <Typography.Text code>{config.dataEndpoint}</Typography.Text>
          </Typography.Text>
        ) : null}
      </Space>
    </Space>
  );
}

function ProviderChannelLivePreview({title, config}: {title: string; config: ProviderChannelConfig}) {
  const {token} = theme.useToken();

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8}}>
        <Space size={6}>
          <Typography.Text strong>{title}</Typography.Text>
          <Tag color="purple" style={{marginInlineEnd: 0}}>
            {config.category}
          </Tag>
        </Space>
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          超时 {config.timeoutMs} ms
        </Typography.Text>
      </div>

      {/* Visual Request Flow Diagram */}
      <div
        style={{
          display: 'flex',
          alignItems: 'center',
          gap: 10,
          flexWrap: 'wrap',
          padding: 12,
          borderRadius: token.borderRadius,
          border: `1px solid ${token.colorBorderSecondary}`,
          background: token.colorBgLayout,
        }}
      >
        <div
          style={{
            padding: '8px 10px',
            borderRadius: token.borderRadiusSM,
            background: token.colorBgContainer,
            border: `1px solid ${token.colorPrimaryBorder}`,
          }}
        >
          <Tag color="blue" style={{marginInlineEnd: 6}}>
            {config.httpMethod}
          </Tag>
          <Typography.Text code style={{fontSize: 12}}>
            {config.pathTemplate || '/v1/endpoint'}
          </Typography.Text>
        </div>

        <RightOutlined style={{color: token.colorTextTertiary}} />

        <div
          style={{
            padding: '8px 10px',
            borderRadius: token.borderRadiusSM,
            background: token.colorBgContainer,
            border: `1px solid ${token.colorBorderSecondary}`,
            display: 'inline-flex',
            alignItems: 'center',
            gap: 6,
          }}
        >
          <LockOutlined style={{color: token.colorPrimary}} />
          <Typography.Text style={{fontSize: 12}}>{config.authType}</Typography.Text>
        </div>

        <RightOutlined style={{color: token.colorTextTertiary}} />

        <div
          style={{
            padding: '8px 10px',
            borderRadius: token.borderRadiusSM,
            background: token.colorBgContainer,
            border: `1px solid ${token.colorBorderSecondary}`,
          }}
        >
          <Typography.Text style={{fontSize: 12}}>{config.fieldMappings.length} 条 JSONPath 映射</Typography.Text>
        </div>
      </div>

      {/* Mapping List */}
      {config.fieldMappings.length > 0 ? (
        <Space orientation="vertical" size={6} style={{width: '100%'}}>
          {config.fieldMappings.map((mapping) => (
            <div
              key={mapping.id}
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                gap: 8,
                padding: '6px 10px',
                borderRadius: token.borderRadiusSM,
                background: token.colorFillAlter,
              }}
            >
              <Typography.Text code style={{fontSize: 12}}>
                {mapping.jsonPath || '$.data'}
              </Typography.Text>
              <RightOutlined style={{color: token.colorTextTertiary, fontSize: 11}} />
              <Tag color="purple" style={{marginInlineEnd: 0}}>
                {mapping.targetField || 'target'}
              </Tag>
            </div>
          ))}
        </Space>
      ) : (
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          暂未配置响应字段 JSONPath 映射
        </Typography.Text>
      )}
    </Space>
  );
}

function SortableExtensionRow({
  item,
  index,
  total,
  selected,
  disabled,
  onSelect,
  onMove,
  onDuplicate,
  onRemove,
}: {
  item: DesignerExtensionItem;
  index: number;
  total: number;
  selected: boolean;
  disabled?: boolean;
  onSelect: (id: string) => void;
  onMove: (fromIndex: number, toIndex: number) => void;
  onDuplicate: (id: string) => void;
  onRemove: (id: string) => void;
}) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const kindMeta = EXTENSION_KIND_META[item.extensionType];
  const {attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging} = useSortable({
    id: item.id,
    disabled,
  });

  const handleKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (disabled) return;
    if (event.key === 'ArrowUp' && index > 0) {
      event.preventDefault();
      onMove(index, index - 1);
    } else if (event.key === 'ArrowDown' && index < total - 1) {
      event.preventDefault();
      onMove(index, index + 1);
    } else if (event.key === 'Enter' || event.key === ' ') {
      if (event.target === event.currentTarget) {
        event.preventDefault();
        onSelect(item.id);
      }
    }
  };

  return (
    <div
      ref={setNodeRef}
      data-testid={`extension-item-${item.id}`}
      data-extension-key={item.extensionKey}
      role="option"
      aria-selected={selected}
      tabIndex={0}
      onClick={() => onSelect(item.id)}
      onKeyDown={handleKeyDown}
      style={{
        transform: CSS.Transform.toString(transform),
        transition,
        position: 'relative',
        zIndex: isDragging ? 2 : undefined,
        padding: '10px 12px',
        borderRadius: token.borderRadiusLG,
        border: `1px solid ${selected ? token.colorPrimary : token.colorBorderSecondary}`,
        background: selected ? token.colorPrimaryBg : token.colorBgContainer,
        boxShadow: isDragging ? token.boxShadowSecondary : undefined,
        cursor: 'pointer',
        outline: 'none',
      }}
    >
      <div style={{display: 'flex', alignItems: 'center', gap: 10, justifyContent: 'space-between'}}>
        <div
          ref={setActivatorNodeRef}
          {...attributes}
          {...listeners}
          aria-label={`${t('plugins.designer.dragExtension', '拖拽调整扩展顺序')} ${item.title}`}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 10,
            minWidth: 0,
            flex: 1,
            cursor: disabled ? 'not-allowed' : 'grab',
            touchAction: 'none',
            userSelect: 'none',
          }}
        >
          <span
            aria-hidden="true"
            style={{
              color: token.colorTextTertiary,
              display: 'inline-flex',
              alignItems: 'center',
              padding: 4,
              flexShrink: 0,
            }}
          >
            <HolderOutlined />
          </span>

          <Tag style={{marginInlineEnd: 0, flexShrink: 0}}>#{index + 1}</Tag>

          <div style={{minWidth: 0, flex: 1}}>
            <Space size={6} wrap>
              <Tag color={kindMeta.color} icon={createIcon(kindMeta.icon)} style={{marginInlineEnd: 0}}>
                {kindMeta.shortLabel}
              </Tag>
              <Typography.Text strong ellipsis style={{maxWidth: 200}}>
                {item.title || '未命名扩展'}
              </Typography.Text>
            </Space>
            <div style={{marginTop: 2}}>
              <Space size={8} wrap>
                <Typography.Text code style={{fontSize: 11}}>
                  {item.extensionKey || 'missing.key'}
                </Typography.Text>
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {summarizeExtension(item)}
                </Typography.Text>
              </Space>
            </div>
          </div>
        </div>

        <div
          style={{flexShrink: 0}}
          onClick={(event) => event.stopPropagation()}
          onPointerDown={(event) => event.stopPropagation()}
        >
          <TableActions
            appearance="row"
            selectedKeys={[item.id]}
            selectedRows={[item]}
            buttons={[
              {
                key: 'moveUp',
                sort: 1,
                icon: 'ArrowUpOutlined',
                text: t('plugins.designer.moveUp', '上移'),
                disabled: disabled || index === 0,
                onClick: () => onMove(index, index - 1),
              },
              {
                key: 'moveDown',
                sort: 2,
                icon: 'ArrowDownOutlined',
                text: t('plugins.designer.moveDown', '下移'),
                disabled: disabled || index === total - 1,
                onClick: () => onMove(index, index + 1),
              },
              {
                key: 'duplicate',
                sort: 3,
                icon: 'CopyOutlined',
                text: t('plugins.designer.duplicate', '复制'),
                disabled,
                onClick: () => onDuplicate(item.id),
              },
              {
                key: 'remove',
                sort: 4,
                danger: true,
                icon: 'DeleteOutlined',
                text: t('plugins.designer.remove', '删除'),
                disabled,
                onClick: () => onRemove(item.id),
              },
            ]}
          />
        </div>
      </div>
    </div>
  );
}

/** Center workspace combining the reorderable extension list and live interactive preview card. */
export default function ExtensionCanvas({
  extensions,
  selectedId,
  disabled,
  onSelect,
  onMove,
  onDuplicate,
  onRemove,
}: ExtensionCanvasProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const {setNodeRef: setDropRef, isOver} = useDroppable({
    id: 'extension-canvas-dropzone',
    disabled,
  });

  const selectedExtension = extensions.find((ext) => ext.id === selectedId) ?? extensions[0] ?? null;

  return (
    <div
      ref={setDropRef}
      data-testid="extension-canvas"
      style={{
        height: '100%',
        minHeight: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 12,
        padding: 14,
        overflow: 'auto',
        background: isOver ? token.colorPrimaryBg : token.colorBgLayout,
        transition: 'background 150ms ease',
      }}
    >
      {/* Ordered Extension List Card */}
      <Card
        size="small"
        title={
          <Space size={8}>
            <Typography.Text strong>{t('plugins.designer.canvasListTitle', '扩展包画布清单')}</Typography.Text>
            <Tag color="blue" style={{marginInlineEnd: 0}}>
              {extensions.length} 项
            </Tag>
          </Space>
        }
        extra={
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {t('plugins.designer.reorderHint', '支持拖拽手柄、方向键 ↑/↓ 或行操作排序')}
          </Typography.Text>
        }
        styles={{body: {padding: 12}}}
      >
        {extensions.length === 0 ? (
          <Empty description={t('plugins.designer.emptyCanvas', '画布为空，请从左侧模板库点击或拖拽扩展模板至此处')} />
        ) : (
          <SortableContext
            items={extensions.map((item) => item.id)}
            strategy={verticalListSortingStrategy}
            disabled={disabled}
          >
            <div
              role="listbox"
              aria-label={t('plugins.designer.canvasListTitle', '扩展包画布清单')}
              style={{display: 'flex', flexDirection: 'column', gap: 8}}
            >
              {extensions.map((item, idx) => (
                <SortableExtensionRow
                  key={item.id}
                  item={item}
                  index={idx}
                  total={extensions.length}
                  selected={selectedExtension?.id === item.id}
                  disabled={disabled}
                  onSelect={onSelect}
                  onMove={onMove}
                  onDuplicate={onDuplicate}
                  onRemove={onRemove}
                />
              ))}
            </div>
          </SortableContext>
        )}
      </Card>

      {/* Live Interactive Preview Card */}
      <Card
        size="small"
        data-testid="extension-live-preview"
        title={
          <Space size={8}>
            <Typography.Text strong>{t('plugins.designer.livePreviewTitle', '实时交互预览')}</Typography.Text>
            {selectedExtension ? (
              <Tag color={EXTENSION_KIND_META[selectedExtension.extensionType].color}>
                {EXTENSION_KIND_META[selectedExtension.extensionType].label}
              </Tag>
            ) : null}
          </Space>
        }
        extra={
          selectedExtension ? (
            <Typography.Text code style={{fontSize: 12}}>
              {selectedExtension.extensionKey}
            </Typography.Text>
          ) : null
        }
        styles={{body: {padding: 14}}}
      >
        {!selectedExtension ? (
          <Empty
            image={Empty.PRESENTED_IMAGE_SIMPLE}
            description={t('plugins.designer.selectToPreview', '选中任意扩展项即可实时预览效果')}
          />
        ) : selectedExtension.extensionType === 'FORM_COMPONENT' ? (
          <FormComponentLivePreview title={selectedExtension.title} config={selectedExtension.config} />
        ) : selectedExtension.extensionType === 'PORTAL_WIDGET' ? (
          <PortalWidgetLivePreview title={selectedExtension.title} config={selectedExtension.config} />
        ) : selectedExtension.extensionType === 'ANALYTICS_DATASOURCE' ? (
          <AnalyticsDataSourceLivePreview title={selectedExtension.title} config={selectedExtension.config} />
        ) : (
          <ProviderChannelLivePreview title={selectedExtension.title} config={selectedExtension.config} />
        )}
      </Card>
    </div>
  );
}
