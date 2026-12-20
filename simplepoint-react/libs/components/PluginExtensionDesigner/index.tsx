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
import {arrayMove, sortableKeyboardCoordinates} from '@dnd-kit/sortable';
import StatusTag from '../StatusTag';
import type {TableButtonProps} from '../Table';
import TableActions from '../Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {CodeOutlined, createIcon} from '@simplepoint/shared/types/icon';
import {App, Space, Tag, Typography, theme} from 'antd';
import {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import ComponentPalette from './ComponentPalette';
import ExtensionCanvas from './ExtensionCanvas';
import PropertyInspector, {type InspectorTabKey} from './PropertyInspector';
import {dispatchPluginsChangedEvent, downloadLowCodePackage, previewLowCodePackage, publishLowCodePackage} from './api';
import {
  PALETTE_TEMPLATES,
  buildLowCodePackageRequest,
  createDefaultPackDraft,
  createExtensionFromTemplate,
  duplicateExtensionItem,
  type DesignerExtensionItem,
  type DesignerScope,
  type LowCodeManifestPreviewResponse,
  type PackDraft,
  type PaletteTemplateId,
} from './types';

export interface PluginExtensionDesignerProps {
  scope: DesignerScope;
  initialDraft?: Partial<PackDraft>;
  onPublished?: (pluginId: string) => void;
  onCancel?: () => void;
  onBusyChange?: (busy: boolean) => void;
}

/**
 * Tier 3 Visual Low-Code Extension Designer & Online `.sppkg` Packager.
 * 3-pane studio: Left template palette, center reorderable canvas + live preview,
 * right 3-tab property & manifest validation inspector.
 */
export default function PluginExtensionDesigner({
  scope,
  initialDraft,
  onPublished,
  onCancel,
  onBusyChange,
}: PluginExtensionDesignerProps) {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();

  useEffect(() => {
    void ensure(['plugins', 'common', 'table']);
  }, [ensure, locale]);

  const [draft, setDraft] = useState<PackDraft>(() => createDefaultPackDraft(scope, initialDraft));
  const [selectedExtensionId, setSelectedExtensionId] = useState<string | null>(() => draft.extensions[0]?.id ?? null);
  const [inspectorTab, setInspectorTab] = useState<InspectorTabKey>('extension');
  const [previewResult, setPreviewResult] = useState<LowCodeManifestPreviewResponse | null>(null);
  const [previewStale, setPreviewStale] = useState(false);
  const [activeDragLabel, setActiveDragLabel] = useState<{icon: string; title: string} | null>(null);

  const [validating, setValidating] = useState(false);
  const [downloading, setDownloading] = useState(false);
  const [publishing, setPublishing] = useState(false);

  const sequenceRef = useRef(draft.extensions.length + 1);
  const abortRef = useRef<AbortController | null>(null);

  const busy = validating || downloading || publishing;

  useEffect(() => {
    onBusyChange?.(busy);
  }, [busy, onBusyChange]);

  useEffect(() => {
    return () => {
      abortRef.current?.abort();
    };
  }, []);

  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 6}}),
    useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
  );

  const selectedExtension = useMemo(
    () => draft.extensions.find((ext) => ext.id === selectedExtensionId) ?? draft.extensions[0] ?? null,
    [draft.extensions, selectedExtensionId],
  );

  const markDraftDirty = useCallback(() => {
    setPreviewStale(true);
  }, []);

  const handleDraftPatch = useCallback(
    (patch: Partial<PackDraft>) => {
      setDraft((prev) => ({...prev, ...patch}));
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleAddTemplate = useCallback(
    (templateId: PaletteTemplateId) => {
      const seq = sequenceRef.current;
      sequenceRef.current += 1;
      const created = createExtensionFromTemplate(templateId, seq);
      setDraft((prev) => ({
        ...prev,
        extensions: [...prev.extensions, created],
      }));
      setSelectedExtensionId(created.id);
      setInspectorTab('extension');
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleMoveExtension = useCallback(
    (fromIndex: number, toIndex: number) => {
      setDraft((prev) => {
        if (
          fromIndex < 0 ||
          toIndex < 0 ||
          fromIndex >= prev.extensions.length ||
          toIndex >= prev.extensions.length ||
          fromIndex === toIndex
        ) {
          return prev;
        }
        return {
          ...prev,
          extensions: arrayMove(prev.extensions, fromIndex, toIndex),
        };
      });
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleDuplicateExtension = useCallback(
    (id: string) => {
      const seq = sequenceRef.current;
      sequenceRef.current += 1;
      setDraft((prev) => {
        const idx = prev.extensions.findIndex((item) => item.id === id);
        if (idx < 0) return prev;
        const copy = duplicateExtensionItem(prev.extensions[idx], seq);
        const next = [...prev.extensions];
        next.splice(idx + 1, 0, copy);
        setSelectedExtensionId(copy.id);
        return {...prev, extensions: next};
      });
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleRemoveExtension = useCallback(
    (id: string) => {
      setDraft((prev) => {
        const next = prev.extensions.filter((item) => item.id !== id);
        setSelectedExtensionId((curr) => (curr === id ? (next[0]?.id ?? null) : curr));
        return {...prev, extensions: next};
      });
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleUpdateExtension = useCallback(
    (updated: DesignerExtensionItem) => {
      setDraft((prev) => ({
        ...prev,
        extensions: prev.extensions.map((item) => (item.id === updated.id ? updated : item)),
      }));
      markDraftDirty();
    },
    [markDraftDirty],
  );

  const handleCanvasDragStart = useCallback(
    ({active}: DragStartEvent) => {
      const activeData = active.data.current as {kind?: string; templateId?: PaletteTemplateId} | undefined;
      if (activeData?.kind === 'palette' && activeData.templateId) {
        const template = PALETTE_TEMPLATES.find((item) => item.id === activeData.templateId);
        if (template) {
          setActiveDragLabel({icon: template.icon, title: template.title});
        }
        return;
      }
      const ext = draft.extensions.find((item) => item.id === active.id);
      if (ext) {
        setActiveDragLabel({icon: 'HolderOutlined', title: ext.title || ext.extensionKey});
      }
    },
    [draft.extensions],
  );

  const handleCanvasDragEnd = useCallback(
    ({active, over}: DragEndEvent) => {
      setActiveDragLabel(null);
      if (busy || !over) return;
      const activeData = active.data.current as {kind?: string; templateId?: PaletteTemplateId} | undefined;
      if (activeData?.kind === 'palette' && activeData.templateId) {
        handleAddTemplate(activeData.templateId);
        return;
      }
      if (active.id !== over.id) {
        const from = draft.extensions.findIndex((item) => item.id === active.id);
        const to = draft.extensions.findIndex((item) => item.id === over.id);
        if (from >= 0 && to >= 0) {
          handleMoveExtension(from, to);
        }
      }
    },
    [busy, draft.extensions, handleAddTemplate, handleMoveExtension],
  );

  const runServerPreview = useCallback(
    async (signal?: AbortSignal): Promise<LowCodeManifestPreviewResponse | null> => {
      const payload = buildLowCodePackageRequest(draft);
      const result = await previewLowCodePackage(scope, payload, signal);
      setPreviewResult(result);
      setPreviewStale(false);
      return result;
    },
    [draft, scope],
  );

  const handleValidateManifest = useCallback(async () => {
    if (busy) return;
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setValidating(true);
    try {
      const result = await runServerPreview(controller.signal);
      if (controller.signal.aborted || !result) return;
      setInspectorTab('manifest');
      const errors = result.issues.filter((item) => item.severity === 'ERROR').length;
      const warnings = result.issues.filter((item) => item.severity === 'WARNING').length;
      if (!result.valid) {
        message.error(
          t('plugins.designer.validationErrors', '清单校验发现 {count} 项阻塞错误，请修正后重试', {
            count: errors,
          }),
        );
      } else if (warnings > 0) {
        message.warning(
          t('plugins.designer.validationWarnings', '清单校验通过，包含 {count} 条优化建议', {count: warnings}),
        );
      } else {
        message.success(t('plugins.designer.validationPassed', '清单与冲突校验全部通过'));
      }
    } catch (reason) {
      if (!controller.signal.aborted) {
        message.error(resolveApiErrorMessage(reason, t('plugins.designer.validationFailed', '清单校验请求失败')));
      }
    } finally {
      if (!controller.signal.aborted) {
        setValidating(false);
      }
    }
  }, [busy, message, runServerPreview, t]);

  const handleExportPackage = useCallback(async () => {
    if (busy) return;
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setDownloading(true);
    try {
      const payload = buildLowCodePackageRequest(draft);
      const downloaded = await downloadLowCodePackage(scope, payload, controller.signal);
      if (controller.signal.aborted) return;
      const shaPrefix = downloaded.sha256 ? downloaded.sha256.slice(0, 12) : 'verified';
      message.success(
        t('plugins.designer.exportSuccess', '已导出扩展包 {filename} (SHA-256: {sha}…)', {
          filename: downloaded.filename,
          sha: shaPrefix,
        }),
      );
    } catch (reason) {
      if (!controller.signal.aborted) {
        message.error(resolveApiErrorMessage(reason, t('plugins.designer.exportFailed', '导出 .sppkg 扩展包失败')));
        // Surface concrete validation errors in the manifest pane when packaging fails.
        try {
          await runServerPreview(controller.signal);
          setInspectorTab('manifest');
        } catch {
          // Primary export error was already reported to the operator.
        }
      }
    } finally {
      if (!controller.signal.aborted) {
        setDownloading(false);
      }
    }
  }, [busy, draft, message, runServerPreview, scope, t]);

  const handlePublish = useCallback(async () => {
    if (busy) return;
    abortRef.current?.abort();
    const controller = new AbortController();
    abortRef.current = controller;
    setPublishing(true);
    try {
      const preview = await runServerPreview(controller.signal);
      if (controller.signal.aborted) return;
      if (!preview || !preview.valid) {
        setInspectorTab('manifest');
        message.error(t('plugins.designer.publishBlocked', '清单存在阻塞错误，请先在「清单与校验」页签修正后再发布'));
        return;
      }

      const payload = buildLowCodePackageRequest(draft);
      const published = await publishLowCodePackage(scope, payload, controller.signal);
      if (controller.signal.aborted) return;

      const resolvedPluginId = published?.pluginId || payload.pluginId;
      dispatchPluginsChangedEvent('lowcode-publish', resolvedPluginId);
      message.success(
        t('plugins.designer.publishSuccess', '低代码扩展包「{name}」已发布并立即生效', {
          name: published?.name || payload.name,
        }),
      );
      onPublished?.(resolvedPluginId);
    } catch (reason) {
      if (!controller.signal.aborted) {
        message.error(
          resolveApiErrorMessage(reason, t('plugins.designer.publishFailed', '发布并安装低代码扩展包失败')),
        );
      }
    } finally {
      if (!controller.signal.aborted) {
        setPublishing(false);
      }
    }
  }, [busy, draft, message, onPublished, runServerPreview, scope, t]);

  const topActionButtons = useMemo<TableButtonProps[]>(() => {
    const buttons: TableButtonProps[] = [
      {
        key: 'validateManifest',
        sort: 1,
        icon: 'SafetyCertificateOutlined',
        text: t('plugins.designer.action.validate', '校验清单'),
        loading: validating,
        disabled: busy && !validating,
        onClick: () => {
          void handleValidateManifest();
        },
      },
      {
        key: 'exportSppkg',
        sort: 2,
        icon: 'DownloadOutlined',
        text: t('plugins.designer.action.export', '导出 .sppkg 扩展包'),
        loading: downloading,
        disabled: busy && !downloading,
        onClick: () => {
          void handleExportPackage();
        },
      },
      {
        key: 'publishInstall',
        sort: 3,
        type: 'primary',
        icon: 'RocketOutlined',
        text: t('plugins.designer.action.publish', '一键发布并安装'),
        loading: publishing,
        disabled: busy && !publishing,
        onClick: () => {
          void handlePublish();
        },
      },
    ];
    if (onCancel) {
      buttons.push({
        key: 'cancelDesigner',
        sort: 4,
        icon: 'CloseOutlined',
        text: t('cancel', '取消'),
        disabled: busy,
        onClick: onCancel,
      });
    }
    return buttons;
  }, [
    busy,
    downloading,
    handleExportPackage,
    handlePublish,
    handleValidateManifest,
    onCancel,
    publishing,
    t,
    validating,
  ]);

  const validationStatusTag = useMemo(() => {
    if (!previewResult) {
      return <StatusTag label="未校验" tone="neutral" />;
    }
    if (previewStale) {
      return <StatusTag label="已修改" tone="warning" />;
    }
    return previewResult.valid ? (
      <StatusTag label="校验通过" tone="success" />
    ) : (
      <StatusTag label="存在校验错误" tone="error" />
    );
  }, [previewResult, previewStale]);

  return (
    <div
      data-testid="plugin-extension-designer"
      style={{
        height: '100%',
        minHeight: 560,
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
        background: token.colorBgLayout,
      }}
    >
      {/* Top Studio Header Toolbar */}
      <div
        style={{
          padding: '10px 16px',
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
          background: token.colorBgContainer,
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 12,
          flexWrap: 'wrap',
          flexShrink: 0,
        }}
      >
        <Space size={10} wrap style={{flex: '1 1 320px', minWidth: 0}}>
          <div
            style={{
              width: 32,
              height: 32,
              borderRadius: token.borderRadius,
              background: token.colorPrimaryBg,
              color: token.colorPrimary,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              fontSize: 16,
            }}
          >
            <CodeOutlined />
          </div>
          <div style={{minWidth: 0}}>
            <Space size={8} wrap>
              <Typography.Text strong style={{fontSize: 14}}>
                {draft.name.trim() || t('plugins.designer.untitledPack', '未命名低代码扩展包')}
              </Typography.Text>
              <Tag color={scope === 'platform' ? 'blue' : 'purple'} style={{marginInlineEnd: 0}}>
                {scope === 'platform' ? '平台级 (Platform)' : '工作空间 (Tenant)'}
              </Tag>
              <Tag style={{marginInlineEnd: 0}}>v{draft.version || '1.0.0'}</Tag>
            </Space>
            <div>
              <Typography.Text code style={{fontSize: 11}}>
                {draft.pluginId || 'missing.plugin.id'}
              </Typography.Text>
              <Typography.Text type="secondary" style={{fontSize: 11, marginLeft: 8}}>
                共 {draft.extensions.length} 个扩展点
              </Typography.Text>
            </div>
          </div>
        </Space>

        <div style={{display: 'flex', alignItems: 'center', gap: 8, flexShrink: 0}}>
          {validationStatusTag}
          <TableActions selectedKeys={[]} selectedRows={[]} buttons={topActionButtons} />
        </div>
      </div>

      {/* 3-Pane Studio Workspace */}
      <DndContext
        sensors={sensors}
        collisionDetection={closestCenter}
        onDragStart={handleCanvasDragStart}
        onDragCancel={() => setActiveDragLabel(null)}
        onDragEnd={handleCanvasDragEnd}
      >
        <div
          style={{
            flex: 1,
            minHeight: 0,
            display: 'grid',
            gridTemplateColumns: '256px minmax(360px, 1fr) 400px',
            overflow: 'hidden',
          }}
        >
          <ComponentPalette disabled={busy} onAddTemplate={handleAddTemplate} />
          <ExtensionCanvas
            extensions={draft.extensions}
            selectedId={selectedExtension?.id ?? null}
            disabled={busy}
            onSelect={(id) => {
              setSelectedExtensionId(id);
            }}
            onMove={handleMoveExtension}
            onDuplicate={handleDuplicateExtension}
            onRemove={handleRemoveExtension}
          />
          <PropertyInspector
            scope={scope}
            draft={draft}
            selectedExtension={selectedExtension}
            activeTab={inspectorTab}
            previewResult={previewResult}
            previewStale={previewStale}
            disabled={busy}
            onTabChange={setInspectorTab}
            onDraftChange={handleDraftPatch}
            onUpdateExtension={handleUpdateExtension}
          />
        </div>
        <DragOverlay dropAnimation={null}>
          {activeDragLabel ? (
            <div
              style={{
                display: 'inline-flex',
                alignItems: 'center',
                gap: 8,
                padding: '8px 14px',
                borderRadius: token.borderRadiusLG,
                border: `1px solid ${token.colorPrimary}`,
                background: token.colorBgElevated,
                boxShadow: token.boxShadowSecondary,
                fontSize: 13,
                fontWeight: 500,
                pointerEvents: 'none',
              }}
            >
              <span style={{color: token.colorPrimary, display: 'inline-flex'}}>
                {createIcon(activeDragLabel.icon)}
              </span>
              <span>{activeDragLabel.title}</span>
            </div>
          ) : null}
        </DragOverlay>
      </DndContext>
    </div>
  );
}

export * from './api';
export * from './types';
