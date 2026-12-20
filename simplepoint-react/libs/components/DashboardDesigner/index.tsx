import {
  DndContext,
  DragOverlay,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useDroppable,
  useSensor,
  useSensors,
  type DragEndEvent,
  type DragStartEvent,
} from '@dnd-kit/core';
import {SortableContext, rectSortingStrategy, sortableKeyboardCoordinates} from '@dnd-kit/sortable';
import type {RJSFSchema} from '@rjsf/utils';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Collapse, Empty, Input, Segmented, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState, type PointerEvent as ReactPointerEvent} from 'react';
import ResizableSidebar from '../ResizableSidebar';
import ResourceDrawer from '../ResourceDrawer';
import SForm from '../SForm/Lazy';
import type {SFormHandle} from '../SForm';
import TableActions from '../Table/Actions';
import {
  MAX_WIDGETS,
  createHistory,
  diagnoseDashboard,
  duplicateWidget,
  insertWidget,
  isWidgetReadyForPreview,
  moveWidget,
  recordHistory,
  redoHistory,
  removeWidget,
  resizeWidget,
  undoHistory,
  updateWidget,
  widgetPreviewKey,
  type DashboardHistory,
} from './model';
import {
  PALETTE_GROUPS,
  WIDGET_PRESETS,
  createWidgetFromField,
  createWidgetFromPage,
  createWidgetFromPreset,
} from './registry';
import {
  type AnalyticsTargetPage,
  type DashboardMeta,
  type SaveDashboardCommand,
  type WidgetResult,
  type WidgetSpec,
} from './types';
import {
  DraggableFieldItem,
  DraggablePageHeader,
  DraggablePresetItem,
  SortableWidgetTile,
  type DragPayload,
} from './DesignerDndItems';
import WidgetProperties from './WidgetProperties';
import PluginAnalyticsPanel from './PluginAnalyticsPanel';
import {fetchActiveAnalyticsPluginSources, type AnalyticsPluginExtension} from './pluginSources';
import './style.css';

export interface DashboardDesignerProps {
  meta: DashboardMeta;
  widgets: readonly WidgetSpec[];
  targets: readonly AnalyticsTargetPage[];
  saving?: boolean;
  initialPreviews?: Record<string, WidgetResult>;
  onPreviewWidget: (spec: WidgetSpec, signal?: AbortSignal) => Promise<WidgetResult>;
  onSave: (command: SaveDashboardCommand) => Promise<void>;
  onCancel: () => void;
}

const META_SCHEMA: RJSFSchema = {
  type: 'object',
  required: ['code', 'name'],
  properties: {
    code: {
      type: 'string',
      title: '驾驶舱编码',
      description: '租户内唯一，仅允许字母、数字、下划线或连字符',
      maxLength: 64,
    },
    name: {type: 'string', title: '驾驶舱名称', maxLength: 120},
    description: {type: 'string', title: '说明', maxLength: 500},
    sortOrder: {type: 'integer', title: '排序号', default: 0},
  },
};

function mergeVisualOverlay(spec: WidgetSpec, cached?: WidgetResult): WidgetResult | undefined {
  if (spec.kind === 'SECTION') {
    return {
      widgetId: spec.widgetId,
      title: spec.title,
      kind: 'SECTION',
      tone: spec.tone ?? 'PRIMARY',
      span: spec.span ?? 24,
      accessible: true,
      recordCount: 0,
      truncated: false,
      buckets: [],
      columns: [],
      rows: [],
      subtitle: spec.subtitle ?? null,
    };
  }
  if (!cached) return undefined;
  return {
    ...cached,
    widgetId: spec.widgetId,
    title: spec.title,
    tone: spec.tone ?? cached.tone,
    span: spec.span ?? cached.span,
    unit: spec.unit ?? null,
    chartType: spec.chartType ?? cached.chartType,
    targetValue: spec.targetValue ?? cached.targetValue,
    subtitle: spec.subtitle ?? null,
  };
}

/**
 * Controlled three-pane drag-and-drop analytics dashboard designer.
 * Mirrors FormDesigner ergonomics: palette + data tree on the left, 24-col live canvas in center,
 * tabbed inspector with visual filters and diagnostics on the right.
 */
export default function DashboardDesigner({
  meta: initialMeta,
  widgets: initialWidgets,
  targets,
  saving = false,
  initialPreviews,
  onPreviewWidget,
  onSave,
  onCancel,
}: DashboardDesignerProps) {
  const {message, modal} = App.useApp();
  const metaFormRef = useRef<SFormHandle>(null);
  const canvasGridRef = useRef<HTMLDivElement>(null);

  const [meta, setMeta] = useState<DashboardMeta>(initialMeta);
  const [metaModalOpen, setMetaModalOpen] = useState(!initialMeta.name?.trim());
  const [history, setHistory] = useState<DashboardHistory>(() => createHistory(initialWidgets));
  const [selectedId, setSelectedId] = useState<string>(() => initialWidgets[0]?.widgetId ?? '');
  const [leftTab, setLeftTab] = useState<'palette' | 'data'>('palette');
  const [dataSearch, setDataSearch] = useState('');
  const [previewMode, setPreviewMode] = useState(false);
  const [activeDrag, setActiveDrag] = useState<DragPayload | null>(null);
  const [resizing, setResizing] = useState<{widgetId: string; span: number} | null>(null);
  const [saveError, setSaveError] = useState('');
  const [pluginSources, setPluginSources] = useState<AnalyticsPluginExtension[]>([]);
  const [pluginPreviewOpen, setPluginPreviewOpen] = useState(false);

  useEffect(() => {
    const controller = new AbortController();
    void fetchActiveAnalyticsPluginSources(controller.signal).then((list) => {
      if (!controller.signal.aborted) setPluginSources(list);
    });
    return () => controller.abort();
  }, []);

  // Cache evaluated preview data by widgetPreviewKey so style/span/chartType switches render instantaneously.
  const [previewCache, setPreviewCache] = useState<Record<string, WidgetResult>>(() => {
    const seed: Record<string, WidgetResult> = {};
    if (initialPreviews) {
      for (const w of initialWidgets) {
        const result = initialPreviews[w.widgetId];
        if (result) seed[widgetPreviewKey(w)] = result;
      }
    }
    return seed;
  });
  const [loadingKeys, setLoadingKeys] = useState<Record<string, boolean>>({});
  const inflightRef = useRef<Map<string, AbortController>>(new Map());
  const timersRef = useRef<Map<string, ReturnType<typeof setTimeout>>>(new Map());

  const widgets = history.present;
  const selectedWidget = useMemo(() => widgets.find((w) => w.widgetId === selectedId), [widgets, selectedId]);
  const diagnostics = useMemo(() => diagnoseDashboard(widgets, targets), [widgets, targets]);
  const blockingErrors = useMemo(() => diagnostics.filter((d) => d.severity === 'error'), [diagnostics]);
  const dirty = useMemo(
    () =>
      JSON.stringify(widgets) !== JSON.stringify(initialWidgets) ||
      JSON.stringify(meta) !== JSON.stringify(initialMeta),
    [widgets, initialWidgets, meta, initialMeta],
  );

  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 6}}),
    useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
  );

  const commitWidgets = useCallback((next: WidgetSpec[]) => {
    setHistory((prev) => recordHistory(prev, next));
    setSaveError('');
  }, []);

  // Keyboard shortcuts: Ctrl/Cmd+Z undo, Ctrl/Cmd+Shift+Z or Ctrl+Y redo.
  useEffect(() => {
    const onKeyDown = (event: KeyboardEvent) => {
      if (metaModalOpen || saving) return;
      const target = event.target as HTMLElement | null;
      if (target && ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName)) return;
      if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'z') {
        event.preventDefault();
        setHistory((prev) => (event.shiftKey ? redoHistory(prev) : undoHistory(prev)));
      } else if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === 'y') {
        event.preventDefault();
        setHistory((prev) => redoHistory(prev));
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, [metaModalOpen, saving]);

  // Debounced per-widget live preview evaluation.
  useEffect(() => {
    const neededKeys = new Set<string>();
    for (const widget of widgets) {
      if (widget.kind === 'SECTION' || !isWidgetReadyForPreview(widget)) continue;
      const key = widgetPreviewKey(widget);
      neededKeys.add(key);
      if (previewCache[key] || inflightRef.current.has(key) || timersRef.current.has(key)) continue;

      const timer = setTimeout(() => {
        timersRef.current.delete(key);
        const controller = new AbortController();
        inflightRef.current.set(key, controller);
        setLoadingKeys((prev) => ({...prev, [key]: true}));
        onPreviewWidget(widget, controller.signal)
          .then((result) => {
            if (controller.signal.aborted) return;
            setPreviewCache((prev) => ({...prev, [key]: result}));
          })
          .catch(() => {
            // Keep prior/empty preview gracefully when cancelled or unavailable.
          })
          .finally(() => {
            inflightRef.current.delete(key);
            setLoadingKeys((prev) => {
              const next = {...prev};
              delete next[key];
              return next;
            });
          });
      }, 360);
      timersRef.current.set(key, timer);
    }

    for (const [key, timer] of timersRef.current.entries()) {
      if (!neededKeys.has(key)) {
        clearTimeout(timer);
        timersRef.current.delete(key);
      }
    }
    for (const [key, controller] of inflightRef.current.entries()) {
      if (!neededKeys.has(key)) {
        controller.abort();
        inflightRef.current.delete(key);
      }
    }
  }, [widgets, previewCache, onPreviewWidget]);

  useEffect(
    () => () => {
      for (const timer of timersRef.current.values()) clearTimeout(timer);
      for (const controller of inflightRef.current.values()) controller.abort();
    },
    [],
  );

  const refreshAllPreviews = useCallback(() => {
    for (const timer of timersRef.current.values()) clearTimeout(timer);
    timersRef.current.clear();
    for (const controller of inflightRef.current.values()) controller.abort();
    inflightRef.current.clear();
    setPreviewCache({});
    setLoadingKeys({});
  }, []);

  const addWidgetAt = useCallback(
    (widget: WidgetSpec, index?: number) => {
      try {
        const next = insertWidget(widgets, widget, index);
        commitWidgets(next);
        setSelectedId(widget.widgetId);
      } catch (err) {
        message.warning(err instanceof Error ? err.message : `最多配置 ${MAX_WIDGETS} 个组件`);
      }
    },
    [widgets, commitWidgets, message],
  );

  const handleUpdateWidget = useCallback(
    (widgetId: string, patch: Partial<WidgetSpec>) => {
      commitWidgets(updateWidget(widgets, widgetId, patch));
    },
    [widgets, commitWidgets],
  );

  const handleReplaceWidget = useCallback(
    (widgetId: string, replacement: WidgetSpec) => {
      const next = widgets.map((w) => (w.widgetId === widgetId ? replacement : w));
      commitWidgets(next);
      if (selectedId === widgetId && replacement.widgetId !== widgetId) {
        setSelectedId(replacement.widgetId);
      }
    },
    [widgets, commitWidgets, selectedId],
  );

  const handleDuplicate = useCallback(
    (widgetId: string) => {
      try {
        const {widgets: next, duplicatedId} = duplicateWidget(widgets, widgetId);
        commitWidgets(next);
        setSelectedId(duplicatedId);
      } catch (err) {
        message.warning(err instanceof Error ? err.message : `最多配置 ${MAX_WIDGETS} 个组件`);
      }
    },
    [widgets, commitWidgets, message],
  );

  const handleRemove = useCallback(
    (widgetId: string) => {
      const next = removeWidget(widgets, widgetId);
      commitWidgets(next);
      if (selectedId === widgetId) {
        setSelectedId(next[0]?.widgetId ?? '');
      }
    },
    [widgets, commitWidgets, selectedId],
  );

  const handleResizeStart = useCallback(
    (widget: WidgetSpec, event: ReactPointerEvent<HTMLDivElement>) => {
      if (previewMode || saving) return;
      event.preventDefault();
      event.stopPropagation();
      const gridEl = canvasGridRef.current;
      if (!gridEl) return;
      const gridWidth = gridEl.getBoundingClientRect().width;
      if (gridWidth <= 0) return;
      const startX = event.clientX;
      const startSpan = widget.span ?? 12;
      const colWidth = gridWidth / 24;
      let latestSpan = startSpan;
      setSelectedId(widget.widgetId);
      setResizing({widgetId: widget.widgetId, span: startSpan});

      const onMove = (moveEvent: PointerEvent) => {
        const deltaCols = Math.round((moveEvent.clientX - startX) / colWidth);
        latestSpan = Math.max(4, Math.min(24, startSpan + deltaCols));
        setResizing({widgetId: widget.widgetId, span: latestSpan});
      };
      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        setResizing(null);
        if (latestSpan !== startSpan) {
          commitWidgets(resizeWidget(widgets, widget.widgetId, latestSpan));
        }
      };
      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
    },
    [previewMode, saving, widgets, commitWidgets],
  );

  const handleDragStart = (event: DragStartEvent) => {
    const payload = event.active.data.current as DragPayload | undefined;
    setActiveDrag(payload ?? null);
  };

  const handleDragEnd = (event: DragEndEvent) => {
    setActiveDrag(null);
    const {active, over} = event;
    if (!over) return;
    const payload = active.data.current as DragPayload | undefined;
    if (!payload) return;

    const overId = String(over.id);
    const dropIndex =
      overId === 'dashboard-canvas-dropzone' ? widgets.length : widgets.findIndex((w) => w.widgetId === overId);

    if (payload.source === 'widget') {
      if (overId !== 'dashboard-canvas-dropzone' && payload.widgetId !== overId) {
        commitWidgets(moveWidget(widgets, payload.widgetId, overId));
      }
      return;
    }

    const insertAt = dropIndex >= 0 ? dropIndex : widgets.length;
    if (payload.source === 'preset') {
      addWidgetAt(createWidgetFromPreset(payload.preset, widgets, targets[0]), insertAt);
    } else if (payload.source === 'page') {
      addWidgetAt(createWidgetFromPage(payload.target, widgets), insertAt);
    } else if (payload.source === 'field') {
      addWidgetAt(createWidgetFromField(payload.target, payload.field, widgets), insertAt);
    }
  };

  const handleSaveClick = async () => {
    if (!meta.name?.trim() || !meta.code?.trim()) {
      setMetaModalOpen(true);
      message.warning('请先填写驾驶舱编码和名称');
      return;
    }
    if (widgets.length === 0) {
      setSaveError('请至少拖入或添加一个组件后再保存驾驶舱');
      return;
    }
    if (blockingErrors.length > 0) {
      setSelectedId(blockingErrors[0].widgetId);
      setSaveError(
        `存在 ${blockingErrors.length} 项配置错误：${blockingErrors[0].widgetTitle} — ${blockingErrors[0].message}`,
      );
      return;
    }
    setSaveError('');
    try {
      await onSave({
        code: meta.code.trim(),
        name: meta.name.trim(),
        description: meta.description?.trim() || null,
        sortOrder: Number.isFinite(Number(meta.sortOrder)) ? Number(meta.sortOrder) : 0,
        definition: {widgets},
      });
    } catch (err) {
      setSaveError(err instanceof Error ? err.message : '保存驾驶舱失败');
    }
  };

  const handleBackClick = () => {
    if (!dirty) {
      onCancel();
      return;
    }
    modal.confirm({
      title: '离开编排模式？',
      content: '当前驾驶舱还有未保存的布局或配置修改，确定直接退出吗？',
      okText: '放弃修改并退出',
      cancelText: '继续编排',
      okButtonProps: {danger: true},
      onOk: onCancel,
    });
  };

  const filteredTargets = useMemo(() => {
    const keyword = dataSearch.trim().toLowerCase();
    if (!keyword) return targets;
    return targets
      .map((target) => {
        const pageHit =
          target.applicationName.toLowerCase().includes(keyword) || target.pageName.toLowerCase().includes(keyword);
        const matchingFields = pageHit
          ? target.fields
          : target.fields.filter(
              (f) => f.label.toLowerCase().includes(keyword) || f.fieldId.toLowerCase().includes(keyword),
            );
        if (!pageHit && matchingFields.length === 0) return null;
        return {...target, fields: matchingFields};
      })
      .filter((item): item is AnalyticsTargetPage => item != null);
  }, [targets, dataSearch]);

  const {setNodeRef: setDropzoneRef, isOver: isOverCanvas} = useDroppable({
    id: 'dashboard-canvas-dropzone',
    disabled: previewMode || saving,
  });

  return (
    <div className="sp-dashboard-designer">
      <header className="sp-dashboard-designer-header">
        <div className="sp-dashboard-designer-header-left">
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'back',
                sort: 0,
                text: '返回',
                icon: 'ArrowLeftOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving,
              },
            ]}
            onButtonEvents={{back: handleBackClick}}
          />
          <div className="sp-dashboard-designer-title">
            <Typography.Text strong ellipsis={{tooltip: meta.name}}>
              {meta.name || '未命名经营驾驶舱'}
            </Typography.Text>
            <Tag>
              {widgets.length} / {MAX_WIDGETS} 组件
            </Tag>
            {blockingErrors.length > 0 && (
              <Tag color="red" icon={createIcon('WarningOutlined')}>
                {blockingErrors.length} 项待补齐
              </Tag>
            )}
          </div>
        </div>
        <div className="sp-dashboard-designer-header-right">
          <Tag color={saving ? 'processing' : dirty ? 'warning' : 'success'} style={{marginInlineEnd: 0}}>
            {saving ? '正在保存' : dirty ? '未保存' : '已保存'}
          </Tag>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'meta',
                sort: 0,
                text: '驾驶舱信息',
                icon: 'SettingOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving,
              },
              {
                key: 'undo',
                sort: 1,
                text: '撤销',
                icon: 'UndoOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving || previewMode || history.past.length === 0,
              },
              {
                key: 'redo',
                sort: 2,
                text: '重做',
                icon: 'RedoOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving || previewMode || history.future.length === 0,
              },
              {
                key: 'refresh',
                sort: 3,
                text: '刷新试算',
                icon: 'ReloadOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving,
              },
              {
                key: 'preview',
                sort: 4,
                text: previewMode ? '退出预览' : '预览效果',
                icon: 'EyeOutlined',
                type: previewMode ? 'primary' : 'default',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving,
              },
              {
                key: 'save',
                sort: 5,
                text: '保存驾驶舱',
                icon: 'SaveOutlined',
                type: 'primary',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving,
              },
            ]}
            onButtonEvents={{
              meta: () => setMetaModalOpen(true),
              undo: () => setHistory((prev) => undoHistory(prev)),
              redo: () => setHistory((prev) => redoHistory(prev)),
              refresh: refreshAllPreviews,
              preview: () => setPreviewMode((prev) => !prev),
              save: () => void handleSaveClick(),
            }}
          />
        </div>
      </header>

      {saveError && (
        <Alert
          type="error"
          showIcon
          closable
          onClose={() => setSaveError('')}
          title={saveError}
          style={{margin: '8px 12px 0'}}
        />
      )}

      <DndContext
        sensors={sensors}
        collisionDetection={closestCenter}
        onDragStart={handleDragStart}
        onDragEnd={handleDragEnd}
      >
        <div className="sp-dashboard-designer-body">
          {!previewMode && (
            <aside className="sp-dashboard-designer-left" aria-label="组件与数据源面板">
              <div className="sp-dashboard-left-tabs">
                <Segmented
                  block
                  size="small"
                  value={leftTab}
                  options={[
                    {label: '图表物料', value: 'palette', icon: createIcon('AppstoreOutlined')},
                    {label: '业务数据', value: 'data', icon: createIcon('DatabaseOutlined')},
                  ]}
                  onChange={(val) => setLeftTab(val as 'palette' | 'data')}
                />
              </div>

              {leftTab === 'palette' ? (
                <div className="sp-dashboard-palette-scroll">
                  <Collapse
                    ghost
                    size="small"
                    defaultActiveKey={PALETTE_GROUPS.map((g) => g.key)}
                    items={PALETTE_GROUPS.map((group) => ({
                      key: group.key,
                      label: (
                        <span className="sp-palette-group-label">
                          {createIcon(group.icon)}
                          <span>{group.label}</span>
                        </span>
                      ),
                      children: (
                        <div className="sp-dashboard-palette-grid">
                          {WIDGET_PRESETS.filter((p) => p.group === group.key).map((preset) => (
                            <DraggablePresetItem
                              key={preset.key}
                              preset={preset}
                              disabled={saving || widgets.length >= MAX_WIDGETS}
                              onAdd={() => addWidgetAt(createWidgetFromPreset(preset, widgets, targets[0]))}
                            />
                          ))}
                        </div>
                      ),
                    }))}
                  />
                </div>
              ) : (
                <div className="sp-dashboard-data-tree">
                  <div className="sp-dashboard-data-search">
                    <Input
                      size="small"
                      allowClear
                      placeholder="搜索应用、页面或字段…"
                      value={dataSearch}
                      onChange={(e) => setDataSearch(e.target.value)}
                    />
                  </div>
                  <div className="sp-dashboard-palette-scroll">
                    {filteredTargets.length === 0 ? (
                      <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description="暂无可用已发布页面" />
                    ) : (
                      <Collapse
                        ghost
                        size="small"
                        defaultActiveKey={filteredTargets.slice(0, 2).map((t) => `${t.applicationId}::${t.pageId}`)}
                        items={filteredTargets.map((target) => ({
                          key: `${target.applicationId}::${target.pageId}`,
                          label: (
                            <DraggablePageHeader
                              target={target}
                              disabled={saving || widgets.length >= MAX_WIDGETS}
                              onAdd={() => addWidgetAt(createWidgetFromPage(target, widgets))}
                            />
                          ),
                          children: (
                            <div className="sp-data-field-list">
                              {target.fields.map((field) => (
                                <DraggableFieldItem
                                  key={field.fieldId}
                                  target={target}
                                  field={field}
                                  disabled={saving || widgets.length >= MAX_WIDGETS}
                                  onAdd={() => addWidgetAt(createWidgetFromField(target, field, widgets))}
                                />
                              ))}
                            </div>
                          ),
                        }))}
                      />
                    )}
                    {pluginSources.length > 0 && (
                      <div style={{marginTop: 12, paddingTop: 10, borderTop: '1px solid rgba(0,0,0,0.08)'}}>
                        <div
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            marginBottom: 6,
                          }}
                        >
                          <Typography.Text strong style={{fontSize: 12}}>
                            {createIcon('ApiOutlined')} 插件扩展指标源 ({pluginSources.length})
                          </Typography.Text>
                          <TableActions
                            appearance="row"
                            selectedKeys={[]}
                            selectedRows={[]}
                            buttons={[
                              {
                                key: 'previewPlugins',
                                sort: 0,
                                icon: 'EyeOutlined',
                                text: '预览',
                                onClick: () => setPluginPreviewOpen(true),
                              },
                            ]}
                          />
                        </div>
                        <div style={{display: 'flex', flexDirection: 'column', gap: 6}}>
                          {pluginSources.map((src) => (
                            <div
                              key={src.extensionKey}
                              role="button"
                              tabIndex={0}
                              onClick={() => setPluginPreviewOpen(true)}
                              onKeyDown={(e) => {
                                if (e.key === 'Enter' || e.key === ' ') {
                                  e.preventDefault();
                                  setPluginPreviewOpen(true);
                                }
                              }}
                              style={{
                                padding: '6px 8px',
                                borderRadius: 6,
                                border: '1px solid rgba(250, 173, 20, 0.35)',
                                background: 'rgba(250, 173, 20, 0.06)',
                                cursor: 'pointer',
                              }}
                            >
                              <div
                                style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 6}}
                              >
                                <Typography.Text strong ellipsis style={{fontSize: 12}}>
                                  {src.title}
                                </Typography.Text>
                                <Tag color="gold" style={{marginInlineEnd: 0, fontSize: 10}}>
                                  {src.pluginName}
                                </Tag>
                              </div>
                              <Typography.Text type="secondary" ellipsis style={{fontSize: 11, display: 'block'}}>
                                {src.extensionKey}
                              </Typography.Text>
                            </div>
                          ))}
                        </div>
                      </div>
                    )}
                  </div>
                </div>
              )}
            </aside>
          )}

          {previewMode ? (
            <main className="sp-dashboard-designer-center">
              <div className="sp-dashboard-canvas-scroll">
                {widgets.length === 0 ? (
                  <div className="sp-dashboard-empty-canvas">
                    <Empty description="当前尚未配置任何统计组件" />
                  </div>
                ) : (
                  <div ref={canvasGridRef} className="sp-dashboard-grid">
                    {widgets.map((widget) => {
                      const pKey = widgetPreviewKey(widget);
                      const previewResult = mergeVisualOverlay(widget, previewCache[pKey]);
                      return (
                        <SortableWidgetTile
                          key={widget.widgetId}
                          widget={widget}
                          span={widget.span ?? 12}
                          selected={false}
                          previewMode
                          hasError={false}
                          resizing={false}
                          result={previewResult}
                          loading={Boolean(loadingKeys[pKey])}
                          disabled={saving}
                          onSelect={() => setSelectedId(widget.widgetId)}
                          onQuickSpan={() => {}}
                          onDuplicate={() => {}}
                          onRemove={() => {}}
                          onResizeStart={() => {}}
                        />
                      );
                    })}
                  </div>
                )}
              </div>
            </main>
          ) : (
            <div className="sp-dashboard-designer-split">
              <ResizableSidebar
                defaultWidth={340}
                sidebar={
                  <aside className="sp-dashboard-designer-right" aria-label="组件属性检查器">
                    <WidgetProperties
                      widget={selectedWidget}
                      targets={targets}
                      diagnostics={diagnostics}
                      disabled={saving}
                      onUpdate={handleUpdateWidget}
                      onReplace={handleReplaceWidget}
                      onSelectWidget={(id) => setSelectedId(id)}
                    />
                  </aside>
                }
              >
                <main className="sp-dashboard-designer-center">
                  <div ref={setDropzoneRef} className={`sp-dashboard-canvas-scroll${isOverCanvas ? ' is-over' : ''}`}>
                    {widgets.length === 0 ? (
                      <div className="sp-dashboard-empty-canvas">
                        <Empty description="从左侧拖拽图表组件或业务字段到此处，或直接点击左侧物料快速添加" />
                      </div>
                    ) : (
                      <SortableContext items={widgets.map((w) => w.widgetId)} strategy={rectSortingStrategy}>
                        <div ref={canvasGridRef} className="sp-dashboard-grid">
                          {widgets.map((widget) => {
                            const effectiveSpan =
                              resizing && resizing.widgetId === widget.widgetId ? resizing.span : (widget.span ?? 12);
                            const pKey = widgetPreviewKey(widget);
                            const previewResult = mergeVisualOverlay(widget, previewCache[pKey]);
                            const hasError = blockingErrors.some((d) => d.widgetId === widget.widgetId);
                            return (
                              <SortableWidgetTile
                                key={widget.widgetId}
                                widget={widget}
                                span={effectiveSpan}
                                selected={selectedId === widget.widgetId}
                                previewMode={false}
                                hasError={hasError}
                                resizing={resizing?.widgetId === widget.widgetId}
                                result={previewResult}
                                loading={Boolean(loadingKeys[pKey])}
                                disabled={saving}
                                onSelect={() => setSelectedId(widget.widgetId)}
                                onQuickSpan={(span) => commitWidgets(resizeWidget(widgets, widget.widgetId, span))}
                                onDuplicate={() => handleDuplicate(widget.widgetId)}
                                onRemove={() => handleRemove(widget.widgetId)}
                                onResizeStart={(e) => handleResizeStart(widget, e)}
                              />
                            );
                          })}
                        </div>
                      </SortableContext>
                    )}
                  </div>
                </main>
              </ResizableSidebar>
            </div>
          )}
        </div>

        <DragOverlay dropAnimation={null}>
          {activeDrag && (
            <div className="sp-dashboard-drag-ghost">
              {activeDrag.source === 'preset' && (
                <>
                  {createIcon(activeDrag.preset.icon)}
                  <span>{activeDrag.preset.label}</span>
                </>
              )}
              {activeDrag.source === 'page' && (
                <>
                  {createIcon('TableOutlined')}
                  <span>{activeDrag.target.pageName}（台账）</span>
                </>
              )}
              {activeDrag.source === 'field' && (
                <>
                  {createIcon('DatabaseOutlined')}
                  <span>
                    {activeDrag.target.pageName} · {activeDrag.field.label}
                  </span>
                </>
              )}
              {activeDrag.source === 'widget' && (
                <>
                  {createIcon('AppstoreOutlined')}
                  <span>{widgets.find((w) => w.widgetId === activeDrag.widgetId)?.title ?? '移动组件'}</span>
                </>
              )}
            </div>
          )}
        </DragOverlay>
      </DndContext>

      <ResourceDrawer
        placement="right"
        defaultWidth={520}
        title="驾驶舱基本信息"
        open={metaModalOpen}
        onClose={() => setMetaModalOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 0,
                text: '取消',
                onClick: () => setMetaModalOpen(false),
              },
              {
                key: 'confirm',
                sort: 1,
                type: 'primary',
                text: '确定',
                onClick: () => metaFormRef.current?.submit(),
              },
            ]}
          />
        }
      >
        <SForm
          ref={metaFormRef}
          hideSubmit
          schema={META_SCHEMA}
          formData={meta}
          onChange={(e) => setMeta((e.formData ?? meta) as DashboardMeta)}
          onSubmit={(e) => {
            setMeta((e.formData ?? meta) as DashboardMeta);
            setMetaModalOpen(false);
          }}
        />
      </ResourceDrawer>

      <ResourceDrawer
        placement="right"
        defaultWidth={920}
        title="已启用插件驾驶舱指标源预览 (EP-04)"
        open={pluginPreviewOpen}
        onClose={() => setPluginPreviewOpen(false)}
      >
        <Typography.Text type="secondary" style={{display: 'block', marginBottom: 12}}>
          已激活的插件指标源将在驾驶舱运行时自动融合呈现；插件停用或卸载时相关卡片自动降级隐藏。
        </Typography.Text>
        <PluginAnalyticsPanel dateRange="THIS_MONTH" />
      </ResourceDrawer>
    </div>
  );
}
