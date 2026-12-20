import type {RJSFSchema} from '@rjsf/utils';
import type {AnalyticsTargetPage, DashboardView} from '../DashboardDesigner/types';
import LocalizedText, {type LanguageOption} from '../LocalizedText';
import MarkdownEditor from '../MarkdownEditor';
import SForm from '../SForm';
import TableActions from '../Table/Actions';
import {
  Alert,
  Divider,
  Empty,
  Input,
  InputNumber,
  Select,
  Space,
  Switch,
  Tabs,
  Tag,
  Typography,
} from 'antd';
import {useMemo} from 'react';
import {createLocalizedValue, type PortalDiagnostic} from './model';
import type {
  MobileDisplayMode,
  PortalAudienceOrgOptionView,
  PortalPresetFilterItem,
  PortalQuickLinkItem,
  PortalWidgetDefinition,
  PortalWidgetInstance,
} from './types';
import {
  PresetFiltersEditor,
  V2_CONFIGURABLE_WIDGET_TYPES,
  WidgetGovernanceEditor,
  WidgetV2ConfigEditors,
} from './WidgetV2ConfigEditors';

const SPAN_OPTIONS = [
  {value: 6, label: '1/4 宽 (6 栅格)'},
  {value: 8, label: '1/3 宽 (8 栅格)'},
  {value: 12, label: '1/2 宽 (12 栅格)'},
  {value: 16, label: '2/3 宽 (16 栅格)'},
  {value: 18, label: '3/4 宽 (18 栅格)'},
  {value: 24, label: '整行全宽 (24 栅格)'},
];

const TONE_OPTIONS = [
  {value: 'PRIMARY', label: '主色 (Primary)'},
  {value: 'INFO', label: '信息蓝 (Info)'},
  {value: 'SUCCESS', label: '成功绿 (Success)'},
  {value: 'WARNING', label: '警示橙 (Warning)'},
  {value: 'DANGER', label: '告警红 (Danger)'},
  {value: 'DEFAULT', label: '中性灰 (Default)'},
];

const DATE_RANGE_OPTIONS = [
  {value: 'ALL', label: '全部数据'},
  {value: 'TODAY', label: '今日'},
  {value: 'LAST_7_DAYS', label: '近 7 天'},
  {value: 'LAST_30_DAYS', label: '近 30 天'},
  {value: 'THIS_MONTH', label: '本月'},
  {value: 'THIS_QUARTER', label: '本季度'},
  {value: 'THIS_YEAR', label: '本年'},
];

const DEFAULT_LANGUAGES: LanguageOption[] = [
  {code: 'zh-CN', name: '简体中文'},
  {code: 'en-US', name: 'English'},
];

export interface WidgetPropertyPanelProps {
  widget?: PortalWidgetInstance;
  definition?: PortalWidgetDefinition;
  catalog?: readonly PortalWidgetDefinition[];
  organizations?: readonly PortalAudienceOrgOptionView[];
  dashboards: readonly DashboardView[];
  targets: readonly AnalyticsTargetPage[];
  diagnostics: readonly PortalDiagnostic[];
  locale: string;
  languages?: LanguageOption[];
  disabled?: boolean;
  t: (key: string, fallback?: string) => string;
  onUpdate: (instanceId: string, patch: Partial<PortalWidgetInstance>) => void;
  onSelectWidget: (instanceId: string) => void;
}

export default function WidgetPropertyPanel({
  widget,
  definition,
  catalog = [],
  organizations = [],
  dashboards,
  targets,
  diagnostics,
  locale,
  languages = DEFAULT_LANGUAGES,
  disabled = false,
  t,
  onUpdate,
  onSelectWidget,
}: WidgetPropertyPanelProps) {
  const widgetDiagnostics = useMemo(
    () => (widget ? diagnostics.filter(d => d.widgetId === widget.instanceId) : []),
    [diagnostics, widget],
  );

  if (!widget) {
    return (
      <div className="sp-portal-prop-section">
        <Typography.Title level={5} style={{margin: 0}}>
          {t('portal.designer.inspector', '区块属性配置')}
        </Typography.Title>
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={t('portal.designer.selectWidgetHint', '点击画布中的区块以配置属性、锁定状态与移动端展示规则')}
        />
        {diagnostics.length > 0 && (
          <Space direction="vertical" size={8} style={{width: '100%'}}>
            {diagnostics.map((d, idx) => (
              <Alert
                key={`${d.widgetId}_${idx}`}
                type={d.severity}
                showIcon
                title={d.widgetTitle}
                description={d.message}
                action={
                  <TableActions
                    appearance="row"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'focus',
                        sort: 0,
                        text: '定位',
                        onClick: () => onSelectWidget(d.widgetId),
                      },
                    ]}
                  />
                }
              />
            ))}
          </Space>
        )}
      </div>
    );
  }

  const updateConfig = (patch: Record<string, unknown>) => {
    onUpdate(widget.instanceId, {config: {...(widget.config ?? {}), ...patch}});
  };

  const titleLoc = widget.titleLocalization ?? createLocalizedValue(widget.title, locale);
  const subtitleLoc = widget.subtitleLocalization ?? createLocalizedValue(widget.subtitle ?? '', locale);

  const selectedDashboard = dashboards.find(d => d.id === widget.config?.dashboardId);
  const selectedTarget = targets.find(
    target => target.applicationId === widget.config?.applicationId && target.pageId === widget.config?.pageId,
  );
  const quickLinks = Array.isArray(widget.config?.items)
    ? (widget.config.items as PortalQuickLinkItem[])
    : [];

  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-row">
        <Typography.Text strong ellipsis>
          {widget.title}
        </Typography.Text>
        <Tag color={widget.locked ? 'gold' : 'blue'}>
          {widget.locked
            ? t('portal.designer.locked', '已锁定')
            : t('portal.designer.unlocked', '员工可微调')}
        </Tag>
      </div>
      <Typography.Text type="secondary" style={{fontSize: 12}}>
        {widget.widgetType}
        {definition?.remoteComponent ? ` · MF: ${definition.remoteComponent}` : ''}
      </Typography.Text>

      {widgetDiagnostics.map((d, idx) => (
        <Alert key={idx} type={d.severity} showIcon title={d.message} />
      ))}

      <Tabs
        size="small"
        items={[
          {
            key: 'basic',
            label: '基础与布局',
            children: (
              <div className="sp-portal-prop-section">
                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.widgetTitle', '区块标题')}
                  </span>
                  <LocalizedText
                    value={titleLoc}
                    locale={locale}
                    languages={languages}
                    disabled={disabled}
                    maxLength={120}
                    onChange={next =>
                      onUpdate(widget.instanceId, {
                        title: next.defaultValue,
                        titleLocalization: next,
                      })
                    }
                  />
                </div>

                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.widgetSubtitle', '副标题说明')}
                  </span>
                  <LocalizedText
                    value={subtitleLoc}
                    locale={locale}
                    languages={languages}
                    disabled={disabled}
                    maxLength={240}
                    onChange={next =>
                      onUpdate(widget.instanceId, {
                        subtitle: next.defaultValue || null,
                        subtitleLocalization: next.defaultValue ? next : null,
                      })
                    }
                  />
                </div>

                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.span', '桌面宽度（24 栅格）')}
                  </span>
                  <Select
                    size="small"
                    disabled={disabled}
                    value={widget.layout.span}
                    options={SPAN_OPTIONS}
                    onChange={span =>
                      onUpdate(widget.instanceId, {
                        layout: {...widget.layout, span},
                      })
                    }
                  />
                </div>

                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.minHeight', '最小高度（px）')}
                  </span>
                  <InputNumber
                    size="small"
                    style={{width: '100%'}}
                    disabled={disabled}
                    min={56}
                    max={1200}
                    step={20}
                    value={widget.layout.minHeight ?? undefined}
                    onChange={val =>
                      onUpdate(widget.instanceId, {
                        layout: {...widget.layout, minHeight: typeof val === 'number' ? val : null},
                      })
                    }
                  />
                </div>

                <Divider style={{margin: '4px 0'}} />

                <div className="sp-portal-prop-row">
                  <div>
                    <div className="sp-portal-prop-label">
                      {t('portal.designer.locked', '锁定此区块')}
                    </div>
                    <Typography.Text type="secondary" style={{fontSize: 11}}>
                      {t('portal.designer.lockedHint', '锁定后员工不可隐藏、缩放或覆盖此区块')}
                    </Typography.Text>
                  </div>
                  <Switch
                    disabled={disabled}
                    checked={widget.locked}
                    onChange={locked => onUpdate(widget.instanceId, {locked})}
                  />
                </div>
              </div>
            ),
          },
          {
            key: 'config',
            label: '组件配置',
            children: (
              <div className="sp-portal-prop-section">
                {(widget.widgetType === 'analytics.dashboard' ||
                  widget.widgetType === 'analytics.widget-slice') && (
                  <>
                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">目标经营分析驾驶舱</span>
                      <Select
                        size="small"
                        showSearch
                        optionFilterProp="label"
                        disabled={disabled}
                        placeholder="请选择已配置的经营分析驾驶舱"
                        value={(widget.config?.dashboardId as string) || undefined}
                        options={dashboards.map(d => ({
                          value: d.id,
                          label: `${d.name} (${d.code})`,
                        }))}
                        onChange={dashboardId =>
                          updateConfig({
                            dashboardId,
                            ...(widget.widgetType === 'analytics.widget-slice' ? {widgetIds: []} : {}),
                          })
                        }
                      />
                    </div>

                    {widget.widgetType === 'analytics.widget-slice' && selectedDashboard && (
                      <div className="sp-portal-prop-field">
                        <span className="sp-portal-prop-label">精选指标卡片（留空默认展示前 4 个）</span>
                        <Select
                          mode="multiple"
                          size="small"
                          disabled={disabled}
                          maxCount={12}
                          placeholder="选择要嵌入的 KPI 或图表卡片"
                          value={Array.isArray(widget.config?.widgetIds) ? (widget.config.widgetIds as string[]) : []}
                          options={(selectedDashboard.definition?.widgets ?? [])
                            .filter(w => w.kind !== 'SECTION')
                            .map(w => ({value: w.widgetId, label: `${w.title} (${w.kind})`}))}
                          onChange={widgetIds => updateConfig({widgetIds})}
                        />
                      </div>
                    )}

                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">默认统计时间范围</span>
                      <Select
                        size="small"
                        disabled={disabled}
                        value={(widget.config?.defaultDateRange as string) || 'ALL'}
                        options={DATE_RANGE_OPTIONS}
                        onChange={defaultDateRange => updateConfig({defaultDateRange})}
                      />
                    </div>

                    {widget.widgetType === 'analytics.dashboard' && (
                      <>
                        <div className="sp-portal-prop-row">
                          <span className="sp-portal-prop-label">显示驾驶舱标题栏</span>
                          <Switch
                            size="small"
                            disabled={disabled}
                            checked={widget.config?.showHeader !== false}
                            onChange={showHeader => updateConfig({showHeader})}
                          />
                        </div>
                        <div className="sp-portal-prop-row">
                          <span className="sp-portal-prop-label">允许切换时间范围</span>
                          <Switch
                            size="small"
                            disabled={disabled}
                            checked={widget.config?.allowDateRangeSwitch !== false}
                            onChange={allowDateRangeSwitch => updateConfig({allowDateRangeSwitch})}
                          />
                        </div>
                        <div className="sp-portal-prop-field">
                          <span className="sp-portal-prop-label">最大内容高度（px，留空自适应）</span>
                          <InputNumber
                            size="small"
                            style={{width: '100%'}}
                            disabled={disabled}
                            min={240}
                            max={1600}
                            step={40}
                            value={typeof widget.config?.maxHeight === 'number' ? widget.config.maxHeight : undefined}
                            onChange={val => updateConfig({maxHeight: typeof val === 'number' ? val : null})}
                          />
                        </div>
                      </>
                    )}
                  </>
                )}

                {widget.widgetType === 'app.form-list' && (
                  <>
                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">目标已发布表单页面</span>
                      <Select
                        size="small"
                        showSearch
                        optionFilterProp="label"
                        disabled={disabled}
                        placeholder="选择已发布应用与表单页面"
                        value={
                          widget.config?.applicationId && widget.config?.pageId
                            ? `${widget.config.applicationId}::${widget.config.pageId}`
                            : undefined
                        }
                        options={targets.map(item => ({
                          value: `${item.applicationId}::${item.pageId}`,
                          label: `${item.applicationName} · ${item.pageName}`,
                        }))}
                        onChange={val => {
                          const [applicationId, pageId] = String(val).split('::');
                          updateConfig({applicationId, pageId, displayFieldIds: []});
                        }}
                      />
                    </div>
                    {selectedTarget && (
                      <div className="sp-portal-prop-field">
                        <span className="sp-portal-prop-label">展示列字段（留空自动取前 4 列）</span>
                        <Select
                          mode="multiple"
                          size="small"
                          disabled={disabled}
                          maxCount={8}
                          value={
                            Array.isArray(widget.config?.displayFieldIds)
                              ? (widget.config.displayFieldIds as string[])
                              : []
                          }
                          options={selectedTarget.fields.map(f => ({
                            value: f.fieldId,
                            label: f.label,
                          }))}
                          onChange={displayFieldIds => updateConfig({displayFieldIds})}
                        />
                      </div>
                    )}
                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">展示条数 (1 - 20)</span>
                      <InputNumber
                        size="small"
                        style={{width: '100%'}}
                        disabled={disabled}
                        min={1}
                        max={20}
                        value={Number(widget.config?.limit) || 5}
                        onChange={val => updateConfig({limit: typeof val === 'number' ? val : 5})}
                      />
                    </div>
                    {selectedTarget && (
                      <>
                        <div className="sp-portal-prop-row">
                          <Select
                            size="small"
                            allowClear
                            disabled={disabled}
                            style={{flex: 1}}
                            placeholder="排序字段（默认创建时间）"
                            value={String(widget.config?.sortField ?? '') || undefined}
                            options={selectedTarget.fields.map(f => ({value: f.fieldId, label: f.label}))}
                            onChange={sortField => updateConfig({sortField: sortField ?? ''})}
                          />
                          <Select
                            size="small"
                            disabled={disabled}
                            style={{width: 84}}
                            value={String(widget.config?.sortDirection ?? 'DESC')}
                            options={[
                              {value: 'DESC', label: '降序'},
                              {value: 'ASC', label: '升序'},
                            ]}
                            onChange={sortDirection => updateConfig({sortDirection})}
                          />
                        </div>
                        <div className="sp-portal-prop-row">
                          <span className="sp-portal-prop-label">点击行打开标准详情抽屉</span>
                          <Switch
                            size="small"
                            disabled={disabled}
                            checked={widget.config?.enableDetailDrawer !== false}
                            onChange={enableDetailDrawer => updateConfig({enableDetailDrawer})}
                          />
                        </div>
                        <PresetFiltersEditor
                          filters={
                            Array.isArray(widget.config?.presetFilters)
                              ? (widget.config.presetFilters as PortalPresetFilterItem[])
                              : []
                          }
                          fields={selectedTarget.fields}
                          disabled={disabled}
                          onChange={presetFilters => updateConfig({presetFilters})}
                        />
                      </>
                    )}
                  </>
                )}

                {widget.widgetType === 'content.markdown' && (
                  <>
                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">语义色板</span>
                      <Select
                        size="small"
                        disabled={disabled}
                        value={(widget.config?.tone as string) || 'PRIMARY'}
                        options={TONE_OPTIONS}
                        onChange={tone => updateConfig({tone})}
                      />
                    </div>
                    <div className="sp-portal-prop-field">
                      <span className="sp-portal-prop-label">Markdown 正文（支持原文 / 即时预览 / 预览切换）</span>
                      <MarkdownEditor
                        defaultMode="source"
                        minHeight={220}
                        maxHeight={340}
                        compactPreview
                        disabled={disabled}
                        value={typeof widget.config?.content === 'string' ? widget.config.content : ''}
                        placeholder="支持 # 标题、表格、代码块、**加粗**、> 引用、[链接](/path)"
                        onChange={content => updateConfig({content})}
                      />
                    </div>
                  </>
                )}

                {widget.widgetType === 'platform.section' && (
                  <div className="sp-portal-prop-field">
                    <span className="sp-portal-prop-label">强调色板</span>
                    <Select
                      size="small"
                      disabled={disabled}
                      value={(widget.config?.tone as string) || 'PRIMARY'}
                      options={TONE_OPTIONS}
                      onChange={tone => updateConfig({tone})}
                    />
                  </div>
                )}

                {widget.widgetType === 'platform.welcome' && (
                  <div className="sp-portal-prop-row">
                    <span className="sp-portal-prop-label">显示全局搜索入口</span>
                    <Switch
                      size="small"
                      disabled={disabled}
                      checked={widget.config?.showSearch !== false}
                      onChange={showSearch => updateConfig({showSearch})}
                    />
                  </div>
                )}

                {widget.widgetType === 'platform.quick-links' && (
                  <div className="sp-portal-prop-section">
                    {quickLinks.map((item, idx) => (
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
                        <Input
                          size="small"
                          disabled={disabled}
                          placeholder="链接标题"
                          value={item.title}
                          onChange={e => {
                            const next = [...quickLinks];
                            next[idx] = {...item, title: e.target.value};
                            updateConfig({items: next});
                          }}
                        />
                        <Input
                          size="small"
                          disabled={disabled}
                          placeholder="路由（如 /app/analytics）或 https://..."
                          value={item.url}
                          onChange={e => {
                            const next = [...quickLinks];
                            next[idx] = {...item, url: e.target.value};
                            updateConfig({items: next});
                          }}
                        />
                        <div className="sp-portal-prop-row">
                          <Input
                            size="small"
                            disabled={disabled}
                            placeholder="图标名（如 LinkOutlined）"
                            value={item.icon ?? ''}
                            onChange={e => {
                              const next = [...quickLinks];
                              next[idx] = {...item, icon: e.target.value};
                              updateConfig({items: next});
                            }}
                          />
                          <TableActions
                            appearance="row"
                            selectedKeys={[]}
                            selectedRows={[]}
                            buttons={[
                              {
                                key: 'removeLink',
                                sort: 0,
                                icon: 'DeleteOutlined',
                                iconOnly: true,
                                danger: true,
                                disabled,
                                onClick: () => updateConfig({items: quickLinks.filter((_, i) => i !== idx)}),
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
                          key: 'addLink',
                          sort: 0,
                          icon: 'PlusOutlined',
                          text: '添加快捷链接',
                          disabled: disabled || quickLinks.length >= 16,
                          onClick: () =>
                            updateConfig({
                              items: [
                                ...quickLinks,
                                {
                                  id: `link_${Date.now()}`,
                                  title: '新建入口',
                                  url: '/app/analytics',
                                  icon: 'LinkOutlined',
                                },
                              ],
                            }),
                        },
                      ]}
                    />
                  </div>
                )}

                <WidgetV2ConfigEditors
                  widget={widget}
                  catalog={catalog}
                  dashboards={dashboards}
                  targets={targets}
                  locale={locale}
                  disabled={disabled}
                  t={t}
                  updateConfig={updateConfig}
                />

                {![
                  'analytics.dashboard',
                  'analytics.widget-slice',
                  'app.form-list',
                  'content.markdown',
                  'platform.section',
                  'platform.welcome',
                  'platform.quick-links',
                ].includes(widget.widgetType) &&
                  !V2_CONFIGURABLE_WIDGET_TYPES.has(widget.widgetType) &&
                  (() => {
                    const schema = definition?.configSchema as RJSFSchema | undefined;
                    const propsObj =
                      schema &&
                      typeof schema === 'object' &&
                      schema.properties &&
                      typeof schema.properties === 'object'
                        ? (schema.properties as Record<string, unknown>)
                        : null;
                    if (propsObj && Object.keys(propsObj).length > 0) {
                      return (
                        <SForm
                          schema={schema!}
                          formData={widget.config ?? {}}
                          disabled={disabled}
                          hideSubmit
                          onChange={evt => {
                            if (evt.formData && typeof evt.formData === 'object') {
                              onUpdate(widget.instanceId, {
                                config: evt.formData as Record<string, unknown>,
                              });
                            }
                          }}
                        />
                      );
                    }
                    return (
                      <Typography.Text type="secondary" style={{fontSize: 12}}>
                        {t('portal.designer.autoSchemaEmpty', '此组件采用平台标准自适应数据源，无需额外手动绑定参数。')}
                      </Typography.Text>
                    );
                  })()}
              </div>
            ),
          },
          {
            key: 'governance',
            label: '可见与刷新',
            children: (
              <WidgetGovernanceEditor
                widget={widget}
                organizations={organizations}
                disabled={disabled}
                onUpdate={onUpdate}
              />
            ),
          },
          {
            key: 'mobile',
            label: '移动端适配',
            children: (
              <div className="sp-portal-prop-section">
                <div className="sp-portal-prop-row">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.mobileVisible', '在移动端首页展示')}
                  </span>
                  <Switch
                    disabled={disabled}
                    checked={widget.mobile.visible}
                    onChange={visible =>
                      onUpdate(widget.instanceId, {
                        mobile: {...widget.mobile, visible},
                      })
                    }
                  />
                </div>
                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.mobileOrder', '移动端排序序号')}
                  </span>
                  <InputNumber
                    size="small"
                    style={{width: '100%'}}
                    disabled={disabled}
                    min={0}
                    max={999}
                    value={widget.mobile.order}
                    onChange={val =>
                      onUpdate(widget.instanceId, {
                        mobile: {...widget.mobile, order: typeof val === 'number' ? val : 0},
                      })
                    }
                  />
                </div>
                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">
                    {t('portal.designer.mobileMode', '移动端展示密度')}
                  </span>
                  <Select
                    size="small"
                    disabled={disabled}
                    value={widget.mobile.mode}
                    options={[
                      {value: 'FULL', label: t('portal.designer.mobileMode.FULL', '标准视图')},
                      {value: 'COMPACT', label: t('portal.designer.mobileMode.COMPACT', '紧凑卡片')},
                    ]}
                    onChange={mode =>
                      onUpdate(widget.instanceId, {
                        mobile: {...widget.mobile, mode: mode as MobileDisplayMode},
                      })
                    }
                  />
                </div>
              </div>
            ),
          },
        ]}
      />
    </div>
  );
}
