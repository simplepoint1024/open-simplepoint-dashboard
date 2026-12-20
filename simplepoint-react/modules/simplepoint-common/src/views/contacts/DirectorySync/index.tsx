import DataTable from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  DIRECTORY_SYNC_CONNECTORS_PAGE_URL,
  type DirectoryConnectorCapabilitiesView,
  type DirectoryConnectorView,
  type DirectorySyncExecutionView,
  directorySyncApi,
} from '@/api/directorySync';
import ConnectorEditorDrawer from './ConnectorEditorDrawer';
import {buildConnectorColumns} from './columns';
import {
  ALL_CONNECTOR_TYPES,
  type DirectoryConnectorFormValues,
  SYNC_MODES,
  connectorTypeLabel,
  defaultConnectorForm,
  enrichQueryEnums,
  syncModeLabel,
  syncStatusMeta,
  toConnectorForm,
  toConnectorInput,
} from './model';
import {SyncLogsDrawer, SyncPreviewDrawer} from './SyncInspectionDrawers';

const I18N_NAMESPACES = ['contacts', 'table', 'common'];

function DirectorySyncSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(DIRECTORY_SYNC_CONNECTORS_PAGE_URL);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const [caps, setCaps] = useState<DirectoryConnectorCapabilitiesView | null>(null);
  const [capsError, setCapsError] = useState<unknown>(null);

  useEffect(() => {
    if (!pageSelected) return;
    const controller = new AbortController();
    setCapsError(null);
    void directorySyncApi
      .capabilities(controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setCaps(res);
        }
      })
      .catch((cause: unknown) => {
        if (!controller.signal.aborted) {
          setCapsError(cause);
        }
      });
    return () => controller.abort();
  }, [pageSelected]);

  const list = useRemoteList<DirectoryConnectorView>(DIRECTORY_SYNC_CONNECTORS_PAGE_URL, pageSelected && !capsError);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<DirectoryConnectorView | null>(null);
  const [formData, setFormData] = useState<DirectoryConnectorFormValues>(() => defaultConnectorForm());
  const [saving, setSaving] = useState(false);

  const [testingId, setTestingId] = useState<string | null>(null);
  const [previewingId, setPreviewingId] = useState<string | null>(null);
  const [syncingId, setSyncingId] = useState<string | null>(null);

  const [previewConnector, setPreviewConnector] = useState<DirectoryConnectorView | null>(null);
  const [previewExecution, setPreviewExecution] = useState<DirectorySyncExecutionView | null>(null);

  const [logsOpen, setLogsOpen] = useState(false);
  const [logsConnector, setLogsConnector] = useState<DirectoryConnectorView | null>(null);

  const [deleting, setDeleting] = useState<DirectoryConnectorView | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const canView = Boolean(caps?.canView);
  const canManage = Boolean(caps?.canManage);
  const supportedTypes = caps?.supportedTypes?.length ? caps.supportedTypes : ALL_CONNECTOR_TYPES;

  const hasOverlay = editorOpen || Boolean(previewExecution) || logsOpen || Boolean(deleting);
  const busy =
    saving || deleteBusy || Boolean(testingId) || Boolean(previewingId) || Boolean(syncingId) || operation.busy;
  usePageRetention(!hasOverlay && !busy, hasOverlay || busy);

  const enrichedQuery = useMemo(() => {
    const baseQuery = list.tableProps.query;
    if (!baseQuery || baseQuery.mode !== 'remote') return baseQuery;
    const schema = enrichQueryEnums(baseQuery.schema, {
      connectorType: ALL_CONNECTOR_TYPES.map((type) => ({const: type, title: connectorTypeLabel(type, t)})),
      syncMode: SYNC_MODES.map((mode) => ({const: mode, title: syncModeLabel(mode, t)})),
      lastSyncStatus: [
        {const: 'SUCCEEDED', title: syncStatusMeta('SUCCEEDED', t).label},
        {const: 'FAILED', title: syncStatusMeta('FAILED', t).label},
      ],
    });
    return schema ? {...baseQuery, schema} : baseQuery;
  }, [list.tableProps.query, t]);

  const openCreate = useCallback(() => {
    if (!canManage || busy || !operation.isSelected()) return;
    setEditing(null);
    setFormData(defaultConnectorForm(supportedTypes[0] ?? 'WECOM'));
    setEditorOpen(true);
  }, [busy, canManage, operation, supportedTypes]);

  const openEdit = useCallback(
    async (row: DirectoryConnectorView) => {
      if (!canManage || busy || !operation.isSelected()) return;
      const req = operation.begin();
      if (!req) return;
      try {
        const fresh = await directorySyncApi.getConnector(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        setEditing(fresh);
        setFormData(toConnectorForm(fresh));
        setEditorOpen(true);
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('contacts.connectors.loadFailed', '加载连接器详情失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [busy, canManage, message, operation, t],
  );

  const handleSave = useCallback(
    async (values: DirectoryConnectorFormValues) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = toConnectorInput(values);
        if (editing) {
          await directorySyncApi.updateConnector(editing.id, payload, req.signal);
        } else {
          await directorySyncApi.createConnector(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            editing
              ? t('contacts.connectors.updated', '企业目录连接器已更新')
              : t('contacts.connectors.created', '企业目录连接器已创建'),
          );
        }
        setEditorOpen(false);
        setEditing(null);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('common.saveFailed', '保存失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSaving(false);
      }
    },
    [canManage, editing, list, message, operation, t],
  );

  const handleTestConnection = useCallback(
    async (row: DirectoryConnectorView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setTestingId(row.id);
      try {
        const result = await directorySyncApi.testConnection(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          if (result.reachable) {
            message.success(
              t('contacts.connectors.testSuccess', '连通正常（{latency}ms，采样 {depts} 个部门 / {users} 位成员）', {
                latency: result.latencyMillis,
                depts: result.departmentsSampled,
                users: result.usersSampled,
              }),
            );
          } else {
            message.error(result.message || t('contacts.connectors.testFailed', '目录连通性测试失败'));
          }
        }
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('contacts.connectors.testFailed', '连通性测试失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setTestingId(null);
      }
    },
    [canManage, message, operation, t],
  );

  const handlePreviewSync = useCallback(
    async (row: DirectoryConnectorView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setPreviewingId(row.id);
      try {
        const execution = await directorySyncApi.previewSync(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        setPreviewConnector(row);
        setPreviewExecution(execution);
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('contacts.connectors.previewFailed', 'Dry-Run 预览失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setPreviewingId(null);
      }
    },
    [canManage, list, message, operation, t],
  );

  const handleExecuteSync = useCallback(
    async (row: DirectoryConnectorView) => {
      if (!canManage) return;
      const req = operation.begin();
      if (!req) return;
      setSyncingId(row.id);
      try {
        const execution = await directorySyncApi.executeSync(row.id, req.signal);
        if (!operation.current(req.signal)) return;
        setPreviewConnector(row);
        setPreviewExecution(execution);
        if (operation.isSelected()) {
          if (execution.status === 'SUCCEEDED') {
            message.success(
              t('contacts.connectors.syncSuccess', '目录同步完成：新增 {created}，更新 {updated}，跳过 {skipped}', {
                created: execution.createdCount,
                updated: execution.updatedCount,
                skipped: execution.skippedCount,
              }),
            );
          } else {
            message.error(execution.errorMessage || t('contacts.connectors.syncFailed', '目录同步失败'));
          }
        }
        await list.refresh();
      } catch (cause) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(cause, t('contacts.connectors.syncFailed', '执行同步失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setSyncingId(null);
      }
    },
    [canManage, list, message, operation, t],
  );

  const handleConfirmDelete = useCallback(async () => {
    if (!deleting || !canManage) return;
    const req = operation.begin();
    if (!req) return;
    setDeleteBusy(true);
    setDeleteError('');
    try {
      await directorySyncApi.deleteConnector(deleting.id, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(t('contacts.connectors.deleted', '企业目录连接器已删除'));
      }
      setDeleting(null);
      await list.refresh();
    } catch (cause) {
      if (operation.current(req.signal) && operation.isSelected()) {
        setDeleteError(resolveApiErrorMessage(cause, t('common.deleteFailed', '删除失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDeleteBusy(false);
    }
  }, [canManage, deleting, list, message, operation, t]);

  const columns = useMemo(
    () =>
      buildConnectorColumns({
        t,
        locale,
        canView,
        canManage,
        busy,
        testingId,
        previewingId,
        syncingId,
        onTest: (row) => void handleTestConnection(row),
        onPreview: (row) => void handlePreviewSync(row),
        onSync: (row) => void handleExecuteSync(row),
        onViewLogs: (row) => {
          setLogsConnector(row);
          setLogsOpen(true);
        },
        onEdit: (row) => void openEdit(row),
        onDelete: (row) => {
          setDeleteError('');
          setDeleting(row);
        },
      }),
    [
      busy,
      canManage,
      canView,
      handleExecuteSync,
      handlePreviewSync,
      handleTestConnection,
      locale,
      openEdit,
      previewingId,
      syncingId,
      t,
      testingId,
    ],
  );

  if (capsError) {
    return (
      <Alert
        type="error"
        showIcon
        title={resolveApiErrorMessage(
          capsError,
          t('contacts.error.scopeUnsupported', '当前工作空间不支持外部企业通讯录同步管理'),
        )}
      />
    );
  }

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 8}}>
      {list.error ? (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(list.error, t('contacts.connectors.loadFailed', '加载目录连接器失败'))}
        />
      ) : null}

      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<DirectoryConnectorView>
          {...list.tableProps}
          rowKey="id"
          fitContainer
          defaultOrder="provided"
          selectable={false}
          storageKey="contacts.connectors"
          query={enrichedQuery}
          columns={list.columns(columns)}
          scroll={{x: 1920}}
          refresh={() => {
            if (!busy) void list.refresh();
          }}
          toolbarExtra={
            canManage || canView ? (
              <TableActions
                appearance="toolbar"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  ...(canManage
                    ? [
                        {
                          key: 'add',
                          sort: 0,
                          type: 'primary' as const,
                          icon: 'PlusOutlined',
                          text: t('contacts.connectors.action.create', '新建连接器'),
                          disabled: busy,
                          onClick: openCreate,
                        },
                      ]
                    : []),
                  ...(canView
                    ? [
                        {
                          key: 'allLogs',
                          sort: 1,
                          icon: 'HistoryOutlined',
                          text: t('contacts.connectors.action.allLogs', '同步历史'),
                          disabled: busy,
                          onClick: () => {
                            setLogsConnector(null);
                            setLogsOpen(true);
                          },
                        },
                      ]
                    : []),
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <ConnectorEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        supportedTypes={supportedTypes}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={(values) => void handleSave(values)}
        onClose={() => {
          if (!saving) {
            setEditorOpen(false);
            setEditing(null);
          }
        }}
      />

      <SyncPreviewDrawer
        open={pageSelected && Boolean(previewExecution)}
        connector={previewConnector}
        execution={previewExecution}
        canExecuteSync={canManage}
        syncing={Boolean(syncingId)}
        onExecuteSync={(connector) => void handleExecuteSync(connector)}
        onClose={() => {
          if (!syncingId) {
            setPreviewExecution(null);
            setPreviewConnector(null);
          }
        }}
      />

      <SyncLogsDrawer
        open={pageSelected && logsOpen}
        connector={logsConnector}
        onInspectLog={(execution) => {
          setPreviewConnector(logsConnector);
          setPreviewExecution(execution);
        }}
        onClose={() => {
          setLogsOpen(false);
          setLogsConnector(null);
        }}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleting)}
        pending={deleteBusy}
        error={deleteError || undefined}
        title={t('contacts.connectors.deleteConfirmTitle', '确认删除企业目录连接器？')}
        onConfirm={() => void handleConfirmDelete()}
        onCancel={() => {
          if (!deleteBusy) {
            setDeleting(null);
            setDeleteError('');
          }
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {deleting ? `${deleting.name} (${deleting.code})` : ''}
        </Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function DirectorySyncPage() {
  const scope = useQueryScope();
  return <DirectorySyncSession key={JSON.stringify(scope)} />;
}
