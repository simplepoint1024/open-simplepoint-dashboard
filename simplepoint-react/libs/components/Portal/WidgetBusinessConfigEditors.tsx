import {Input, InputNumber, Select, Switch} from 'antd';
import {useMemo} from 'react';
import type {AnalyticsTargetPage, DashboardView} from '../DashboardDesigner/types';
import TableActions from '../Table/Actions';
import {resolvePortalText} from './model';
import type {
  PortalPresetFilterItem,
  PortalQuickCreateItem,
  PortalTabItem,
  PortalWidgetDefinition,
  PortalWidgetInstance,
} from './types';
import {
  FILTER_OPERATORS,
  TONE_OPTIONS,
  formatTargetKey,
  parseTargetKey,
} from './widgetConfigUtils.ts';

export interface TargetOption {
  value: string;
  label: string;
}

export function PresetFiltersEditor({
  filters,
  fields,
  disabled,
  onChange,
}: {
  filters: PortalPresetFilterItem[];
  fields: Array<{fieldId: string; label: string}>;
  disabled?: boolean;
  onChange: (next: PortalPresetFilterItem[]) => void;
}) {
  return (
    <div className="sp-portal-prop-section">
      <span className="sp-portal-prop-label">预设筛选条件（最多 5 条）</span>
      {filters.map((item, idx) => (
        <div
          key={idx}
          style={{
            padding: 8,
            borderRadius: 6,
            border: '1px solid var(--ant-color-border-secondary)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <Select
            size="small"
            showSearch
            disabled={disabled}
            placeholder="选择筛选字段"
            value={item.field || undefined}
            options={fields.map(f => ({value: f.fieldId, label: f.label}))}
            onChange={field => {
              const next = [...filters];
              next[idx] = {...item, field};
              onChange(next);
            }}
          />
          <div className="sp-portal-prop-row">
            <Select
              size="small"
              disabled={disabled}
              style={{flex: 1}}
              value={item.operator || 'EQ'}
              options={[...FILTER_OPERATORS]}
              onChange={operator => {
                const next = [...filters];
                next[idx] = {...item, operator};
                onChange(next);
              }}
            />
            <TableActions
              appearance="row"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'rmFilter',
                  sort: 0,
                  icon: 'DeleteOutlined',
                  iconOnly: true,
                  danger: true,
                  disabled,
                  onClick: () => onChange(filters.filter((_, i) => i !== idx)),
                },
              ]}
            />
          </div>
          {!['IS_NULL', 'IS_NOT_NULL'].includes(String(item.operator || 'EQ')) && (
            <Input
              size="small"
              disabled={disabled}
              placeholder="筛选值（IN 运算符用逗号分隔）"
              value={item.value ?? ''}
              onChange={e => {
                const next = [...filters];
                next[idx] = {...item, value: e.target.value};
                onChange(next);
              }}
            />
          )}
        </div>
      ))}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {
            key: 'addFilter',
            sort: 0,
            icon: 'PlusOutlined',
            text: '添加筛选条件',
            disabled: disabled || filters.length >= 5,
            onClick: () => onChange([...filters, {field: fields[0]?.fieldId ?? '', operator: 'EQ', value: ''}]),
          },
        ]}
      />
    </div>
  );
}

export function ApprovalCenterConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">默认展示页签</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.defaultTab ?? 'pending')}
          options={[
            {value: 'pending', label: '待我审批'},
            {value: 'started', label: '我发起的'},
            {value: 'copied', label: '抄送我的'},
            {value: 'completed', label: '已办'},
          ]}
          onChange={defaultTab => updateConfig({defaultTab})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">每页展示条数（1 - 20）</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={20}
          value={Number(widget.config?.limit ?? 6)}
          onChange={v => updateConfig({limit: typeof v === 'number' ? v : 6})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">支持首页直接同意/驳回</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.allowQuickActions !== false}
          onChange={allowQuickActions => updateConfig({allowQuickActions})}
        />
      </div>
    </div>
  );
}

export function FormQuickCreateConfigEditor({
  widget,
  targets,
  targetOptions,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  targets: readonly AnalyticsTargetPage[];
  targetOptions: readonly TargetOption[];
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const items = Array.isArray(widget.config?.items) ? (widget.config.items as PortalQuickCreateItem[]) : [];
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">每行列数（2 - 6）</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={2}
          max={6}
          value={Number(widget.config?.columns ?? 4)}
          onChange={v => updateConfig({columns: typeof v === 'number' ? v : 4})}
        />
      </div>
      {items.map((item, idx) => (
        <div
          key={item.id ?? idx}
          style={{
            padding: 8,
            borderRadius: 6,
            border: '1px solid var(--ant-color-border-secondary)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <Select
            size="small"
            showSearch
            disabled={disabled}
            placeholder="选择已发布业务表单"
            value={formatTargetKey(item.applicationId, item.pageId)}
            options={[...targetOptions]}
            onChange={val => {
              const parsed = parseTargetKey(val);
              if (!parsed) return;
              const found = targets.find(
                target => target.applicationId === parsed.applicationId && target.pageId === parsed.pageId,
              );
              const next = [...items];
              next[idx] = {
                ...item,
                applicationId: parsed.applicationId,
                pageId: parsed.pageId,
                label: item.label || found?.pageName || '',
              };
              updateConfig({items: next});
            }}
          />
          <div className="sp-portal-prop-row">
            <Input
              size="small"
              disabled={disabled}
              placeholder="入口显示名称"
              value={item.label ?? ''}
              onChange={e => {
                const next = [...items];
                next[idx] = {...item, label: e.target.value};
                updateConfig({items: next});
              }}
            />
            <Select
              size="small"
              disabled={disabled}
              style={{width: 96}}
              value={item.tone || 'PRIMARY'}
              options={[...TONE_OPTIONS]}
              onChange={tone => {
                const next = [...items];
                next[idx] = {...item, tone};
                updateConfig({items: next});
              }}
            />
            <TableActions
              appearance="row"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'rmQuickForm',
                  sort: 0,
                  icon: 'DeleteOutlined',
                  iconOnly: true,
                  danger: true,
                  disabled,
                  onClick: () => updateConfig({items: items.filter((_, i) => i !== idx)}),
                },
              ]}
            />
          </div>
        </div>
      ))}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {
            key: 'addQuickForm',
            sort: 0,
            icon: 'PlusOutlined',
            text: '添加快捷表单',
            disabled: disabled || items.length >= 16,
            onClick: () => {
              const first = targets[0];
              updateConfig({
                items: [
                  ...items,
                  {
                    id: `qf_${Date.now()}`,
                    applicationId: first?.applicationId ?? '',
                    pageId: first?.pageId ?? '',
                    label: first?.pageName ?? '新增单据',
                    icon: 'FormOutlined',
                    tone: 'PRIMARY',
                  },
                ],
              });
            },
          },
        ]}
      />
    </div>
  );
}

export function MetricCardConfigEditor({
  widget,
  targets,
  targetOptions,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  targets: readonly AnalyticsTargetPage[];
  targetOptions: readonly TargetOption[];
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const selectedMetricTarget = useMemo(
    () =>
      targets.find(
        target =>
          target.applicationId === String(widget.config?.applicationId ?? '') &&
          target.pageId === String(widget.config?.pageId ?? ''),
      ),
    [targets, widget.config?.applicationId, widget.config?.pageId],
  );

  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">绑定业务表单</span>
        <Select
          size="small"
          showSearch
          allowClear
          disabled={disabled}
          placeholder="选择已发布应用 / 页面"
          value={formatTargetKey(widget.config?.applicationId, widget.config?.pageId)}
          options={[...targetOptions]}
          onChange={val => {
            const parsed = parseTargetKey(val);
            if (!parsed) {
              updateConfig({applicationId: '', pageId: '', valueFieldId: ''});
              return;
            }
            updateConfig({applicationId: parsed.applicationId, pageId: parsed.pageId, valueFieldId: ''});
          }}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">聚合统计方式</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.aggregation ?? 'COUNT')}
          options={[
            {value: 'COUNT', label: '记录计数 (COUNT)'},
            {value: 'SUM', label: '字段求和 (SUM)'},
            {value: 'AVG', label: '字段均值 (AVG)'},
          ]}
          onChange={aggregation => updateConfig({aggregation})}
        />
      </div>
      {String(widget.config?.aggregation ?? 'COUNT') !== 'COUNT' && (
        <div className="sp-portal-prop-field">
          <span className="sp-portal-prop-label">统计数值字段</span>
          <Select
            size="small"
            showSearch
            allowClear
            disabled={disabled}
            placeholder="选择数值字段"
            value={String(widget.config?.valueFieldId ?? '') || undefined}
            options={(selectedMetricTarget?.fields ?? []).map(f => ({value: f.fieldId, label: f.label}))}
            onChange={valueFieldId => updateConfig({valueFieldId: valueFieldId ?? ''})}
          />
        </div>
      )}
      <div className="sp-portal-prop-row">
        <Input
          size="small"
          disabled={disabled}
          placeholder="前缀（如 ¥）"
          value={String(widget.config?.prefix ?? '')}
          onChange={e => updateConfig({prefix: e.target.value})}
        />
        <Input
          size="small"
          disabled={disabled}
          placeholder="单位（如 单/元）"
          value={String(widget.config?.unit ?? '')}
          onChange={e => updateConfig({unit: e.target.value})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <InputNumber
          size="small"
          style={{flex: 1}}
          disabled={disabled}
          placeholder="目标值（展示进度条）"
          value={typeof widget.config?.targetValue === 'number' ? widget.config.targetValue : undefined}
          onChange={v => updateConfig({targetValue: typeof v === 'number' ? v : null})}
        />
        <Select
          size="small"
          disabled={disabled}
          style={{width: 100}}
          value={String(widget.config?.tone ?? 'PRIMARY')}
          options={[...TONE_OPTIONS]}
          onChange={tone => updateConfig({tone})}
        />
      </div>
      <PresetFiltersEditor
        filters={Array.isArray(widget.config?.presetFilters) ? (widget.config.presetFilters as PortalPresetFilterItem[]) : []}
        fields={selectedMetricTarget?.fields ?? []}
        disabled={disabled}
        onChange={presetFilters => updateConfig({presetFilters})}
      />
    </div>
  );
}

export function TabsLayoutConfigEditor({
  widget,
  catalog,
  dashboards,
  targetOptions,
  locale,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  catalog: readonly PortalWidgetDefinition[];
  dashboards: readonly DashboardView[];
  targetOptions: readonly TargetOption[];
  locale: string;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const nonContainerCatalog = useMemo(
    () => catalog.filter(d => d.widgetType !== 'layout.tabs'),
    [catalog],
  );
  const tabs = Array.isArray(widget.config?.tabs) ? (widget.config.tabs as PortalTabItem[]) : [];

  return (
    <div className="sp-portal-prop-section">
      {tabs.map((tab, idx) => (
        <div
          key={tab.tabId ?? idx}
          style={{
            padding: 8,
            borderRadius: 6,
            border: '1px solid var(--ant-color-border-secondary)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <div className="sp-portal-prop-row">
            <Input
              size="small"
              disabled={disabled}
              placeholder="页签标题"
              value={tab.title}
              onChange={e => {
                const next = [...tabs];
                next[idx] = {...tab, title: e.target.value};
                updateConfig({tabs: next});
              }}
            />
            <TableActions
              appearance="row"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'rmTab',
                  sort: 0,
                  icon: 'DeleteOutlined',
                  iconOnly: true,
                  danger: true,
                  disabled,
                  onClick: () => updateConfig({tabs: tabs.filter((_, i) => i !== idx)}),
                },
              ]}
            />
          </div>
          <Select
            size="small"
            showSearch
            disabled={disabled}
            placeholder="选择子组件类型"
            value={tab.widgetType}
            options={nonContainerCatalog.map(d => ({
              value: d.widgetType,
              label: resolvePortalText(d.titleLocalization, d.title, locale),
            }))}
            onChange={widgetType => {
              const def = nonContainerCatalog.find(d => d.widgetType === widgetType);
              const next = [...tabs];
              next[idx] = {
                ...tab,
                widgetType,
                icon: def?.icon ?? tab.icon,
                config: {...(def?.defaultConfig ?? {})},
              };
              updateConfig({tabs: next});
            }}
          />
          {tab.widgetType === 'app.form-list' && (
            <Select
              size="small"
              showSearch
              disabled={disabled}
              placeholder="绑定表单页面"
              value={formatTargetKey(tab.config?.applicationId, tab.config?.pageId)}
              options={[...targetOptions]}
              onChange={val => {
                const parsed = parseTargetKey(val);
                if (!parsed) return;
                const next = [...tabs];
                next[idx] = {
                  ...tab,
                  config: {...(tab.config ?? {}), applicationId: parsed.applicationId, pageId: parsed.pageId, limit: 6},
                };
                updateConfig({tabs: next});
              }}
            />
          )}
          {(tab.widgetType === 'analytics.dashboard' || tab.widgetType === 'analytics.widget-slice') && (
            <Select
              size="small"
              showSearch
              disabled={disabled}
              placeholder="绑定经营分析驾驶舱"
              value={String(tab.config?.dashboardId ?? '') || undefined}
              options={dashboards.map(d => ({value: d.id, label: d.name}))}
              onChange={dashboardId => {
                const next = [...tabs];
                next[idx] = {...tab, config: {...(tab.config ?? {}), dashboardId}};
                updateConfig({tabs: next});
              }}
            />
          )}
        </div>
      ))}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[
          {
            key: 'addTab',
            sort: 0,
            icon: 'PlusOutlined',
            text: '新增页签子组件',
            disabled: disabled || tabs.length >= 8,
            onClick: () =>
              updateConfig({
                tabs: [
                  ...tabs,
                  {
                    tabId: `tab_${Date.now()}`,
                    title: `页签 ${tabs.length + 1}`,
                    icon: 'AppstoreOutlined',
                    widgetType: 'workflow.approval-center',
                    config: {defaultTab: 'pending', limit: 6, allowQuickActions: true},
                  },
                ],
              }),
          },
        ]}
      />
    </div>
  );
}
