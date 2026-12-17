import {
  DndContext,
  DragOverlay,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useSensor,
  useSensors,
  type DragEndEvent,
  type DragStartEvent,
} from '@dnd-kit/core';
import {sortableKeyboardCoordinates} from '@dnd-kit/sortable';
import {Alert, App} from 'antd';
import {useCallback, useMemo, useState} from 'react';
import type {AnalyticsTargetPage, DashboardView} from '../DashboardDesigner/types';
import ResizableSidebar from '../ResizableSidebar';
import {previewPortalDefinition} from './api';
import {
  createInstanceFromDefinition,
  diagnosePortalDocument,
  duplicatePortalWidget,
  filterPreviewWidgets,
  insertPortalWidget,
  movePortalWidget,
  removePortalWidget,
  resizePortalWidget,
  resolvePortalText,
  updatePortalWidget,
} from './model';
import {PortalDesignerCanvas} from './PortalDesignerCanvas';
import {
  PortalDesignerDragGhost,
  PortalDesignerPalette,
  type PortalDesignerDragPayload,
} from './PortalDesignerPalette';
import {PortalDesignerPreview} from './PortalDesignerPreview';
import {PortalDesignerToolbar} from './PortalDesignerToolbar';
import PortalRevisionDrawer from './PortalRevisionDrawer';
import {PortalSettingsModal, toPortalDesignerMeta} from './PortalSettingsModal';
import {
  MAX_PORTAL_WIDGETS,
  PORTAL_CONTRACT_VERSION,
  type ClientType,
  type PortalAudience,
  type PortalAudienceOrgOptionView,
  type PortalCapabilitiesView,
  type PortalDefinitionView,
  type PortalDocument,
  type PortalPreviewResultView,
  type PortalScopeType,
  type PortalWidgetContext,
  type PortalWidgetDefinition,
  type PortalWidgetInstance,
} from './types';
import {usePortalDesignerHistory} from './usePortalDesignerHistory';
import {buildOrgTree} from './widgetConfigUtils.ts';
import WidgetPropertyPanel from './WidgetPropertyPanel';
import {ensureBuiltinPortalWidgetsRegistered} from './widgets';
import './style.css';

export interface PortalDesignerMeta {
  id?: string;
  scopeType?: PortalScopeType;
  code: string;
  name: string;
  nameLocalization?: PortalWidgetInstance['titleLocalization'];
  description?: string | null;
  descriptionLocalization?: PortalWidgetInstance['subtitleLocalization'];
  icon?: string | null;
  priority: number;
  allowUserCustomization: boolean;
  showInHomeSwitcher?: boolean;
  resourceCode?: string | null;
  navDirectoryId?: string | null;
  effectiveFrom?: string | null;
  effectiveTo?: string | null;
  audience: PortalAudience;
  version?: number | null;
}

export interface PortalDesignerProps {
  meta: PortalDesignerMeta;
  document: PortalDocument;
  catalog: readonly PortalWidgetDefinition[];
  dashboards: readonly DashboardView[];
  targets: readonly AnalyticsTargetPage[];
  organizations: readonly PortalAudienceOrgOptionView[];
  capabilities?: PortalCapabilitiesView | null;
  locale: string;
  saving?: boolean;
  t: (key: string, fallback?: string) => string;
  onSaveDraft: (meta: PortalDesignerMeta, document: PortalDocument) => Promise<void>;
  onSaveAndPublish: (meta: PortalDesignerMeta, document: PortalDocument) => Promise<void>;
  onRolledBack?: (updated: PortalDefinitionView) => void;
  onCancel: () => void;
}

export default function PortalDesigner({
  meta: initialMeta,
  document: initialDocument,
  catalog,
  dashboards,
  targets,
  organizations,
  capabilities,
  locale,
  saving = false,
  t,
  onSaveDraft,
  onSaveAndPublish,
  onRolledBack,
  onCancel,
}: PortalDesignerProps) {
  ensureBuiltinPortalWidgetsRegistered();
  const {message, modal} = App.useApp();

  const [meta, setMeta] = useState<PortalDesignerMeta>(initialMeta);
  const [settingsOpen, setSettingsOpen] = useState(!initialMeta.code?.trim() || !initialMeta.name?.trim());
  const [selectedId, setSelectedId] = useState<string>(() => initialDocument.widgets?.[0]?.instanceId ?? '');
  const [previewMode, setPreviewMode] = useState(false);
  const [previewClient, setPreviewClient] = useState<ClientType>('WEB');
  const [previewLiveData, setPreviewLiveData] = useState(true);
  const [previewRoles, setPreviewRoles] = useState<string[]>([]);
  const [previewDeptId, setPreviewDeptId] = useState<string | undefined>(undefined);
  const [serverPreview, setServerPreview] = useState<PortalPreviewResultView | null>(null);
  const [previewLoading, setPreviewLoading] = useState(false);
  const [revisionsOpen, setRevisionsOpen] = useState(false);
  const [activeDrag, setActiveDrag] = useState<PortalDesignerDragPayload | null>(null);
  const [saveError, setSaveError] = useState('');

  const clearSaveError = useCallback(() => setSaveError(''), []);
  const {widgets, canUndo, canRedo, commitWidgets, undo, redo, resetHistory} = usePortalDesignerHistory({
    initialWidgets: initialDocument.widgets ?? [],
    shortcutsDisabled: settingsOpen || saving,
    onMutate: clearSaveError,
  });

  const scopeType: PortalScopeType = meta.scopeType ?? capabilities?.scopeType ?? 'TENANT';
  const isTenantScope = scopeType === 'TENANT';
  const canSave = meta.id ? Boolean(capabilities?.manageEdit) : Boolean(capabilities?.manageCreate);
  const canPublish = Boolean(capabilities?.managePublish);
  const canPreview = Boolean(capabilities?.managePreview);
  const canRevisions = Boolean(capabilities?.manageRevisions);

  const catalogMap = useMemo(() => new Map(catalog.map(def => [def.widgetType, def])), [catalog]);
  const selectedWidget = useMemo(
    () => widgets.find(w => w.instanceId === selectedId),
    [widgets, selectedId],
  );
  const diagnostics = useMemo(() => diagnosePortalDocument(widgets), [widgets]);
  const blockingErrors = useMemo(() => diagnostics.filter(d => d.severity === 'error'), [diagnostics]);
  const orgTreeData = useMemo(() => buildOrgTree(organizations), [organizations]);
  const dirty = useMemo(
    () =>
      JSON.stringify(widgets) !== JSON.stringify(initialDocument.widgets ?? []) ||
      JSON.stringify(meta) !== JSON.stringify(initialMeta),
    [widgets, initialDocument.widgets, meta, initialMeta],
  );

  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 6}}),
    useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
  );

  const designContext = useMemo<PortalWidgetContext>(
    () => ({
      locale,
      t,
      workspaceName: resolvePortalText(meta.nameLocalization, meta.name, locale),
      designMode: true,
      customizeMode: false,
      navigate: () => {},
      routes: [],
    }),
    [locale, t, meta.nameLocalization, meta.name],
  );

  const previewContext = useMemo<PortalWidgetContext>(
    () => ({
      locale,
      t,
      workspaceName: resolvePortalText(meta.nameLocalization, meta.name, locale),
      designMode: !previewLiveData,
      customizeMode: false,
      navigate: () => {},
      routes: [],
    }),
    [locale, t, meta.nameLocalization, meta.name, previewLiveData],
  );

  const runServerPreview = useCallback(async () => {
    if (!meta.id) return;
    setPreviewLoading(true);
    try {
      const res = await previewPortalDefinition(meta.id, {
        roleAuthorities: previewRoles,
        departmentId: previewDeptId ?? null,
        clientType: previewClient,
        useDraft: true,
      });
      setServerPreview(res);
    } catch {
      message.warning(t('portal.preview.serverFallback', '服务端视角模拟失败，已回退为本地画布预览'));
      setServerPreview(null);
    } finally {
      setPreviewLoading(false);
    }
  }, [meta.id, previewRoles, previewDeptId, previewClient, message, t]);

  const previewWidgets = useMemo(
    () =>
      serverPreview?.resolvedDocument?.widgets ??
      filterPreviewWidgets(widgets, catalogMap, previewClient, previewRoles, previewDeptId),
    [serverPreview, widgets, catalogMap, previewClient, previewRoles, previewDeptId],
  );

  const addFromDefinition = useCallback(
    (def: PortalWidgetDefinition, index?: number) => {
      if (!def.allowMultiple && widgets.some(w => w.widgetType === def.widgetType)) {
        message.info(t('portal.error.singletonWidgetDuplicate', '该组件在单个门户中仅允许添加一次'));
        return;
      }
      try {
        const instance = createInstanceFromDefinition(def, widgets);
        commitWidgets(insertPortalWidget(widgets, instance, index));
        setSelectedId(instance.instanceId);
      } catch (err) {
        message.warning(err instanceof Error ? err.message : `最多配置 ${MAX_PORTAL_WIDGETS} 个组件`);
      }
    },
    [widgets, commitWidgets, message, t],
  );

  const handleUpdateWidget = useCallback(
    (instanceId: string, patch: Partial<PortalWidgetInstance>) => {
      commitWidgets(updatePortalWidget(widgets, instanceId, patch));
    },
    [widgets, commitWidgets],
  );

  const handleDuplicate = useCallback(
    (instanceId: string) => {
      const target = widgets.find(w => w.instanceId === instanceId);
      if (!target) return;
      try {
        const {widgets: next, duplicatedId} = duplicatePortalWidget(
          widgets,
          instanceId,
          catalogMap.get(target.widgetType),
        );
        commitWidgets(next);
        setSelectedId(duplicatedId);
      } catch (err) {
        message.warning(err instanceof Error ? err.message : '无法复制该组件');
      }
    },
    [widgets, catalogMap, commitWidgets, message],
  );

  const handleRemove = useCallback(
    (instanceId: string) => {
      const next = removePortalWidget(widgets, instanceId);
      commitWidgets(next);
      if (selectedId === instanceId) {
        setSelectedId(next[0]?.instanceId ?? '');
      }
    },
    [widgets, commitWidgets, selectedId],
  );

  const handleResizeCommit = useCallback(
    (instanceId: string, span: number) => {
      commitWidgets(resizePortalWidget(widgets, instanceId, span));
    },
    [widgets, commitWidgets],
  );

  const handleDragStart = (event: DragStartEvent) => {
    setActiveDrag((event.active.data.current as PortalDesignerDragPayload | undefined) ?? null);
  };

  const handleDragEnd = (event: DragEndEvent) => {
    setActiveDrag(null);
    const {active, over} = event;
    if (!over) return;
    const payload = active.data.current as PortalDesignerDragPayload | undefined;
    if (!payload) return;

    const overId = String(over.id);
    const dropIndex =
      overId === 'portal-canvas-dropzone'
        ? widgets.length
        : widgets.findIndex(w => w.instanceId === overId);

    if (payload.source === 'widget') {
      if (overId !== 'portal-canvas-dropzone' && payload.instanceId !== overId) {
        commitWidgets(movePortalWidget(widgets, payload.instanceId, overId));
      }
      return;
    }

    if (payload.source === 'catalog') {
      addFromDefinition(payload.definition, dropIndex >= 0 ? dropIndex : widgets.length);
    }
  };

  const validateBeforeSave = (publishing: boolean): boolean => {
    if (!meta.code?.trim() || !meta.name?.trim()) {
      setSettingsOpen(true);
      message.warning(t('portal.error.invalidName', '请先填写门户编码与名称'));
      return false;
    }
    if (publishing && widgets.length === 0) {
      setSaveError(t('portal.error.publishEmpty', '发布前请至少配置一个门户区块组件'));
      return false;
    }
    if (publishing && blockingErrors.length > 0) {
      setSelectedId(blockingErrors[0].widgetId);
      setSaveError(`${blockingErrors[0].widgetTitle}: ${blockingErrors[0].message}`);
      return false;
    }
    return true;
  };

  const handleSave = async (publish: boolean) => {
    if (!validateBeforeSave(publish)) return;
    setSaveError('');
    try {
      const doc: PortalDocument = {
        contractVersion: PORTAL_CONTRACT_VERSION,
        layout: initialDocument.layout ?? {columns: 24, rowHeight: 72, gap: 16},
        widgets,
      };
      if (publish) {
        await onSaveAndPublish(meta, doc);
      } else {
        await onSaveDraft(meta, doc);
      }
    } catch (err) {
      setSaveError(err instanceof Error ? err.message : '保存失败');
    }
  };

  const handleBack = () => {
    if (!dirty) {
      onCancel();
      return;
    }
    modal.confirm({
      title: t('portal.designer.confirmLeave', '离开门户编排？'),
      content: t('portal.designer.confirmLeaveDesc', '当前门户存在未保存的更改，确定放弃并离开吗？'),
      okButtonProps: {danger: true},
      onOk: onCancel,
    });
  };

  return (
    <div className="sp-portal-designer">
      <PortalDesignerToolbar
        meta={meta}
        locale={locale}
        widgetCount={widgets.length}
        blockingErrorCount={blockingErrors.length}
        saving={saving}
        previewMode={previewMode}
        canUndo={canUndo}
        canRedo={canRedo}
        canPreview={canPreview}
        canRevisions={canRevisions}
        canSave={canSave}
        canPublish={canPublish}
        t={t}
        onBack={handleBack}
        onOpenSettings={() => setSettingsOpen(true)}
        onUndo={undo}
        onRedo={redo}
        onTogglePreview={() => {
          setPreviewMode(prev => !prev);
          setServerPreview(null);
        }}
        onOpenRevisions={() => setRevisionsOpen(true)}
        onSaveDraft={() => void handleSave(false)}
        onSaveAndPublish={() => void handleSave(true)}
      />

      {saveError && (
        <Alert
          type="error"
          showIcon
          closable
          onClose={clearSaveError}
          title={saveError}
          style={{margin: '8px 14px 0'}}
        />
      )}

      <DndContext
        sensors={sensors}
        collisionDetection={closestCenter}
        onDragStart={handleDragStart}
        onDragEnd={handleDragEnd}
      >
        <div className="sp-portal-designer-body">
          {!previewMode && (
            <PortalDesignerPalette
              catalog={catalog}
              widgets={widgets}
              locale={locale}
              saving={saving}
              t={t}
              onAddWidget={def => addFromDefinition(def)}
            />
          )}

          {previewMode ? (
            <PortalDesignerPreview
              portalId={meta.id}
              isTenantScope={isTenantScope}
              previewClient={previewClient}
              previewRoles={previewRoles}
              previewDeptId={previewDeptId}
              previewLiveData={previewLiveData}
              previewLoading={previewLoading}
              orgTreeData={orgTreeData}
              serverPreview={serverPreview}
              ineligibleDescription={
                serverPreview && !serverPreview.portalEligible
                  ? t(
                      serverPreview.ineligibleReason || 'portal.preview.portalAudienceMismatch',
                      '当前门户受众范围或生效时间窗口不匹配所选模拟视角。',
                    )
                  : undefined
              }
              previewWidgets={previewWidgets}
              catalogMap={catalogMap}
              previewContext={previewContext}
              t={t}
              onChangeClient={client => {
                setPreviewClient(client);
                setServerPreview(null);
              }}
              onChangeRoles={roles => {
                setPreviewRoles(roles);
                setServerPreview(null);
              }}
              onChangeDeptId={deptId => {
                setPreviewDeptId(deptId);
                setServerPreview(null);
              }}
              onChangeLiveData={setPreviewLiveData}
              onRunServerPreview={() => void runServerPreview()}
            />
          ) : (
            <div className="sp-portal-designer-split">
              <ResizableSidebar
                defaultWidth={350}
                sidebar={
                  <aside className="sp-portal-designer-right">
                    <WidgetPropertyPanel
                      widget={selectedWidget}
                      definition={selectedWidget ? catalogMap.get(selectedWidget.widgetType) : undefined}
                      catalog={catalog}
                      organizations={organizations}
                      dashboards={dashboards}
                      targets={targets}
                      diagnostics={diagnostics}
                      locale={locale}
                      disabled={saving}
                      t={t}
                      onUpdate={handleUpdateWidget}
                      onSelectWidget={setSelectedId}
                    />
                  </aside>
                }
              >
                <PortalDesignerCanvas
                  widgets={widgets}
                  catalogMap={catalogMap}
                  blockingErrors={blockingErrors}
                  selectedId={selectedId}
                  designContext={designContext}
                  disabled={saving}
                  t={t}
                  onSelectWidget={setSelectedId}
                  onToggleLock={widget => handleUpdateWidget(widget.instanceId, {locked: !widget.locked})}
                  onDuplicateWidget={handleDuplicate}
                  onRemoveWidget={handleRemove}
                  onResizeCommit={handleResizeCommit}
                />
              </ResizableSidebar>
            </div>
          )}
        </div>

        <DragOverlay dropAnimation={null}>
          {activeDrag && (
            <PortalDesignerDragGhost activeDrag={activeDrag} widgets={widgets} locale={locale} />
          )}
        </DragOverlay>
      </DndContext>

      <PortalSettingsModal
        open={settingsOpen}
        meta={meta}
        locale={locale}
        isTenantScope={isTenantScope}
        orgTreeData={orgTreeData}
        t={t}
        onChangeMeta={setMeta}
        onClose={() => setSettingsOpen(false)}
      />

      <PortalRevisionDrawer
        open={revisionsOpen}
        portalId={meta.id}
        portalName={meta.name}
        t={t}
        onClose={() => setRevisionsOpen(false)}
        onRolledBack={updated => {
          setMeta(toPortalDesignerMeta(updated));
          resetHistory(updated.draftDocument.widgets ?? []);
          setSelectedId(updated.draftDocument.widgets?.[0]?.instanceId ?? '');
          onRolledBack?.(updated);
        }}
      />
    </div>
  );
}
