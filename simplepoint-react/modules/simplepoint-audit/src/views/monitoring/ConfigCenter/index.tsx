import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Space, Spin, Tag, Typography} from 'antd';
import {useCallback, useMemo, useRef, useState} from 'react';
import {
  deleteConfigItem,
  fetchConfigDiff,
  fetchConfigItemDetail,
  fetchConfigRevisions,
  INFRA_BASE,
  rollbackConfigItem,
  saveConfigItem,
  triggerConfigRefresh,
  type ConfigDiffView,
  type ConfigFormat,
  type ConfigItemSummaryRow,
  type ConfigRevisionItem,
} from '@/api/infra';
import {useInfraPageContext} from '../infraShared';
import '../infra.css';

export default function ConfigCenterPage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedConfigCenterPage key={scopeKey} />;
}

function ScopedConfigCenterPage() {
  const {t, capabilities, formatTime} = useInfraPageContext();
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<ConfigItemSummaryRow>(`${INFRA_BASE}/config/items`, active);

  const editorFormRef = useRef<SFormHandle>(null);
  const deleteFormRef = useRef<SFormHandle>(null);
  const refreshFormRef = useRef<SFormHandle>(null);
  const rollbackFormRef = useRef<SFormHandle>(null);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editorMode, setEditorMode] = useState<'create' | 'edit'>('create');
  const [editorData, setEditorData] = useState<Record<string, unknown>>({});
  const [editorLoading, setEditorLoading] = useState(false);
  const [revealSecrets, setRevealSecrets] = useState(false);
  const [editingTarget, setEditingTarget] = useState<ConfigItemSummaryRow | null>(null);

  const [historyTarget, setHistoryTarget] = useState<ConfigItemSummaryRow | null>(null);
  const [revisions, setRevisions] = useState<ConfigRevisionItem[]>([]);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [diffView, setDiffView] = useState<ConfigDiffView | null>(null);
  const [diffLoading, setDiffLoading] = useState(false);
  const [rollbackVersion, setRollbackVersion] = useState<number | null>(null);
  const [rollbackData, setRollbackData] = useState<Record<string, unknown>>({});

  const [deleteTarget, setDeleteTarget] = useState<ConfigItemSummaryRow | null>(null);
  const [deleteData, setDeleteData] = useState<Record<string, unknown>>({});

  const [refreshOpen, setRefreshOpen] = useState(false);
  const [refreshData, setRefreshData] = useState<Record<string, unknown>>({});

  const [busy, setBusy] = useState(false);
  const [actionError, setActionError] = useState('');

  const loadDetailIntoEditor = useCallback(
    (row: ConfigItemSummaryRow, reveal: boolean) => {
      setEditorLoading(true);
      setActionError('');
      fetchConfigItemDetail({
        providerCode: row.providerCode,
        namespace: row.namespace,
        groupName: row.groupName,
        dataId: row.dataId,
        revealSecrets: reveal,
      })
        .then((detail) => {
          setRevealSecrets(!detail.masked && reveal);
          setEditorData({
            providerCode: detail.providerCode,
            namespace: detail.namespace,
            groupName: detail.groupName,
            dataId: detail.dataId,
            format: detail.format,
            content: detail.content,
            changeSummary: '',
          });
        })
        .catch((err) => {
          setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '加载配置失败')));
        })
        .finally(() => setEditorLoading(false));
    },
    [t],
  );

  const openCreate = useCallback(() => {
    setActionError('');
    setEditingTarget(null);
    setRevealSecrets(false);
    setEditorMode('create');
    setEditorData({
      namespace: 'default',
      groupName: 'DEFAULT_GROUP',
      dataId: '',
      format: 'PROPERTIES',
      content: '',
      changeSummary: '',
    });
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback(
    (row: ConfigItemSummaryRow) => {
      setEditingTarget(row);
      setEditorMode('edit');
      setRevealSecrets(false);
      setEditorOpen(true);
      loadDetailIntoEditor(row, false);
    },
    [loadDetailIntoEditor],
  );

  const openHistory = useCallback((row: ConfigItemSummaryRow) => {
    setHistoryTarget(row);
    setDiffView(null);
    setRollbackVersion(null);
    setHistoryLoading(true);
    fetchConfigRevisions({
      providerCode: row.providerCode,
      namespace: row.namespace,
      groupName: row.groupName,
      dataId: row.dataId,
    })
      .then((rows) => {
        setRevisions(rows);
        if (rows.length >= 2) {
          setDiffLoading(true);
          fetchConfigDiff({
            providerCode: row.providerCode,
            namespace: row.namespace,
            groupName: row.groupName,
            dataId: row.dataId,
            fromVersion: rows[1].versionNo,
            toVersion: rows[0].versionNo,
          })
            .then(setDiffView)
            .catch(() => setDiffView(null))
            .finally(() => setDiffLoading(false));
        }
      })
      .catch(() => setRevisions([]))
      .finally(() => setHistoryLoading(false));
  }, []);

  const compareAgainstLatest = useCallback(
    (versionNo: number) => {
      if (!historyTarget || revisions.length === 0) return;
      const latest = revisions[0].versionNo;
      setDiffLoading(true);
      fetchConfigDiff({
        providerCode: historyTarget.providerCode,
        namespace: historyTarget.namespace,
        groupName: historyTarget.groupName,
        dataId: historyTarget.dataId,
        fromVersion: versionNo,
        toVersion: latest,
      })
        .then(setDiffView)
        .catch(() => setDiffView(null))
        .finally(() => setDiffLoading(false));
    },
    [historyTarget, revisions],
  );

  const handleSave = async (values: Record<string, unknown>) => {
    setBusy(true);
    setActionError('');
    try {
      await saveConfigItem({
        providerCode: values.providerCode ? String(values.providerCode) : undefined,
        namespace: String(values.namespace ?? 'default'),
        groupName: String(values.groupName ?? 'DEFAULT_GROUP'),
        dataId: String(values.dataId ?? ''),
        format: (String(values.format ?? 'PROPERTIES') as ConfigFormat),
        content: String(values.content ?? ''),
        changeSummary: String(values.changeSummary ?? ''),
      });
      message.success(t('infra.config.saved', '配置已校验语法并发布'));
      setEditorOpen(false);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '保存失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleDelete = async (values: Record<string, unknown>) => {
    if (!deleteTarget) return;
    setBusy(true);
    setActionError('');
    try {
      await deleteConfigItem({
        providerCode: deleteTarget.providerCode,
        namespace: deleteTarget.namespace,
        groupName: deleteTarget.groupName,
        dataId: deleteTarget.dataId,
        reason: String(values.reason ?? ''),
      });
      message.success(t('infra.config.deleted', '配置已删除并记录审计版本'));
      setDeleteTarget(null);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '删除失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleRollback = async (values: Record<string, unknown>) => {
    if (!historyTarget || rollbackVersion == null) return;
    setBusy(true);
    setActionError('');
    try {
      await rollbackConfigItem({
        providerCode: historyTarget.providerCode,
        namespace: historyTarget.namespace,
        groupName: historyTarget.groupName,
        dataId: historyTarget.dataId,
        targetVersion: rollbackVersion,
        reason: String(values.reason ?? ''),
      });
      message.success(t('infra.config.rolledBack', '配置已回滚至目标版本'));
      setRollbackVersion(null);
      openHistory(historyTarget);
      await list.refresh();
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '回滚失败')));
    } finally {
      setBusy(false);
    }
  };

  const handleTriggerRefresh = async (values: Record<string, unknown>) => {
    setBusy(true);
    setActionError('');
    try {
      await triggerConfigRefresh({
        targetService: values.targetService ? String(values.targetService) : undefined,
        reason: String(values.reason ?? ''),
      });
      message.success(t('infra.config.refreshed', '配置刷新通知已发出'));
      setRefreshOpen(false);
    } catch (err) {
      setActionError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '刷新失败')));
    } finally {
      setBusy(false);
    }
  };

  const columns = useMemo<ColumnsType<ConfigItemSummaryRow>>(
    () =>
      list.columns([
        {title: t('infra.config.providerCode', '配置中心'), dataIndex: 'providerCode', key: 'providerCode', width: 130},
        {title: t('infra.config.namespace', '命名空间'), dataIndex: 'namespace', key: 'namespace', width: 120},
        {title: t('infra.config.groupName', '配置分组'), dataIndex: 'groupName', key: 'groupName', width: 140},
        {title: t('infra.config.dataId', '配置键 (Data ID)'), dataIndex: 'dataId', key: 'dataId', width: 220},
        {
          title: t('infra.config.format', '格式'),
          dataIndex: 'format',
          key: 'format',
          width: 110,
          render: (val: string) => <Tag color="blue">{val}</Tag>,
        },
        {
          title: t('infra.config.latestVersion', '最新版本'),
          dataIndex: 'latestVersion',
          key: 'latestVersion',
          width: 95,
          render: (val: number) => <Tag>{`v${val}`}</Tag>,
        },
        {
          title: t('infra.config.masked', '含敏感字段'),
          dataIndex: 'containsSensitiveKeys',
          key: 'containsSensitiveKeys',
          width: 110,
          render: (val: boolean) => (
            <StatusTag tone={val ? 'warning' : 'neutral'} label={val ? t('infra.common.yes', '是') : t('infra.common.no', '否')} />
          ),
        },
        {
          title: t('infra.common.updatedAt', '更新时间'),
          dataIndex: 'updatedAt',
          key: 'updatedAt',
          width: 170,
          render: (val: string) => formatTime(val),
        },
        {title: t('infra.config.updatedBy', '更新人'), dataIndex: 'updatedBy', key: 'updatedBy', width: 130},
        {
          title: t('infra.common.actions', '操作'),
          key: 'actions',
          width: 260,
          render: (_, row) => {
            const btns: TableButtonProps[] = [];
            if (capabilities.canEditConfig) {
              btns.push({
                key: 'edit',
                sort: 1,
                icon: 'EditOutlined',
                text: t('table.button.edit', '编辑'),
                disabled: !selected || busy,
                onClick: () => openEdit(row),
              });
            }
            btns.push({
              key: 'history',
              sort: 2,
              icon: 'HistoryOutlined',
              text: t('infra.config.action.history', '版本与比对'),
              disabled: !selected,
              onClick: () => openHistory(row),
            });
            if (capabilities.canDeleteConfig) {
              btns.push({
                key: 'delete',
                sort: 3,
                icon: 'DeleteOutlined',
                danger: true,
                text: t('table.button.delete', '删除'),
                disabled: !selected || busy,
                onClick: () => {
                  setActionError('');
                  setDeleteData({});
                  setDeleteTarget(row);
                },
              });
            }
            return (
              <TableActions<ConfigItemSummaryRow>
                appearance="row"
                selectedKeys={[`${row.providerCode}|${row.namespace}|${row.groupName}|${row.dataId}`]}
                selectedRows={[row]}
                buttons={btns}
              />
            );
          },
        },
      ]),
    [busy, capabilities, formatTime, list, openEdit, openHistory, selected, t],
  );

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    const btns: TableButtonProps[] = [];
    if (capabilities.canEditConfig) {
      btns.push({
        key: 'add',
        sort: 1,
        type: 'primary',
        icon: 'PlusOutlined',
        text: t('infra.config.action.create', '新增配置'),
        disabled: !selected || busy,
        onClick: openCreate,
      });
    }
    if (capabilities.canRefreshConfig) {
      btns.push({
        key: 'refresh',
        sort: 2,
        icon: 'SyncOutlined',
        text: t('infra.config.action.refresh', '触发刷新'),
        disabled: !selected || busy,
        onClick: () => {
          setActionError('');
          setRefreshData({});
          setRefreshOpen(true);
        },
      });
    }
    return btns;
  }, [busy, capabilities, openCreate, selected, t]);

  return (
    <div className="infra-bounded-page">
      {list.error && (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(list.error, t('infra.common.loadFailed', '加载失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试'), onClick: list.retry}]}
            />
          }
        />
      )}
      <div className="infra-table-fill">
        <DataTable<ConfigItemSummaryRow>
          {...list.tableProps}
          fitContainer
          rowKey={(row) => `${row.providerCode}|${row.namespace}|${row.groupName}|${row.dataId}`}
          defaultOrder="provided"
          selectable={false}
          columns={columns}
          scroll={{x: 'max-content'}}
          toolbarExtra={
            toolbarButtons.length > 0 ? (
              <TableActions selectedKeys={[]} selectedRows={[]} buttons={toolbarButtons} />
            ) : undefined
          }
        />
      </div>

      <ResourceDrawer
        open={editorOpen}
        placement="right"
        defaultWidth={760}
        locked={busy}
        title={
          editorMode === 'create'
            ? t('infra.config.drawer.create', '新增配置条目')
            : `${t('infra.config.drawer.edit', '编辑配置条目')} · ${editingTarget?.dataId ?? ''}`
        }
        onClose={() => setEditorOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              ...(editorMode === 'edit' && editingTarget && capabilities.canEditConfig
                ? [
                    {
                      key: 'toggleSecret',
                      sort: 0,
                      icon: revealSecrets ? 'EyeInvisibleOutlined' : 'EyeOutlined',
                      text: revealSecrets
                        ? t('infra.config.hideSecrets', '恢复敏感脱敏')
                        : t('infra.config.revealSecrets', '显示敏感明文'),
                      disabled: busy || editorLoading,
                      onClick: () => loadDetailIntoEditor(editingTarget, !revealSecrets),
                    },
                  ]
                : []),
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setEditorOpen(false)},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.common.submit', '确认提交'), loading: busy, disabled: editorLoading, onClick: () => editorFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <Spin spinning={editorLoading}>
          <SForm
            ref={editorFormRef}
            hideSubmit
            disabled={busy || editorLoading}
            formData={editorData}
            onChange={({formData}) => setEditorData(formData as Record<string, unknown>)}
            onSubmit={({formData}) => {
              void handleSave(formData as Record<string, unknown>);
            }}
            schema={{
              type: 'object',
              required: ['namespace', 'groupName', 'dataId', 'format', 'content'],
              properties: {
                namespace: {type: 'string', minLength: 1, title: t('infra.config.namespace', '命名空间'), readOnly: editorMode === 'edit'},
                groupName: {type: 'string', minLength: 1, title: t('infra.config.groupName', '配置分组'), readOnly: editorMode === 'edit'},
                dataId: {type: 'string', minLength: 1, title: t('infra.config.dataId', '配置键 (Data ID)'), readOnly: editorMode === 'edit'},
                format: {
                  type: 'string',
                  title: t('infra.config.format', '配置格式'),
                  enum: ['PROPERTIES', 'YAML', 'JSON', 'TEXT'],
                },
                content: {type: 'string', title: t('infra.config.content', '配置内容')},
                changeSummary: {type: 'string', title: t('infra.config.changeSummary', '变更说明')},
              },
            }}
            uiSchema={{content: {'ui:widget': 'textarea', 'ui:options': {rows: 12}}}}
          />
        </Spin>
      </ResourceDrawer>

      <ResourceDrawer
        open={Boolean(historyTarget)}
        placement="right"
        defaultWidth={900}
        title={`${t('infra.config.drawer.history', '配置版本历史与差异比对')} · ${historyTarget?.dataId ?? ''}`}
        onClose={() => {
          setHistoryTarget(null);
          setDiffView(null);
          setRollbackVersion(null);
        }}
      >
        <Space orientation="vertical" size={16} style={{width: '100%'}}>
          <DataTable<ConfigRevisionItem>
            rowKey="id"
            size="small"
            settings={false}
            selectable={false}
            pagination={false}
            defaultOrder="provided"
            loading={historyLoading}
            dataSource={revisions}
            scroll={{x: 'max-content', y: 240}}
            columns={[
              {
                title: t('infra.config.versionNo', '版本号'),
                dataIndex: 'versionNo',
                key: 'versionNo',
                width: 90,
                render: (val: number) => <Tag>{`v${val}`}</Tag>,
              },
              {title: t('infra.config.revisionAction', '变更类型'), dataIndex: 'action', key: 'action', width: 100},
              {title: t('infra.config.changeSummary', '变更说明'), dataIndex: 'changeSummary', key: 'changeSummary', ellipsis: true},
              {title: t('infra.config.updatedBy', '操作人'), dataIndex: 'operatorName', key: 'operatorName', width: 120},
              {
                title: t('infra.common.createdAt', '时间'),
                dataIndex: 'createdAt',
                key: 'createdAt',
                width: 170,
                render: (val: string) => formatTime(val),
              },
              {
                title: t('infra.common.actions', '操作'),
                key: 'actions',
                width: 200,
                render: (_, rev) => (
                  <TableActions<ConfigRevisionItem>
                    appearance="row"
                    selectedKeys={[rev.id]}
                    selectedRows={[rev]}
                    buttons={[
                      {
                        key: 'diff',
                        sort: 1,
                        icon: 'DiffOutlined',
                        text: t('infra.config.diffCompare', '比对差异'),
                        onClick: () => compareAgainstLatest(rev.versionNo),
                      },
                      ...(capabilities.canRollbackConfig && rev.action !== 'DELETE'
                        ? [
                            {
                              key: 'rollback',
                              sort: 2,
                              icon: 'RollbackOutlined',
                              text: t('infra.config.action.rollback', '回滚此版本'),
                              onClick: () => {
                                setActionError('');
                                setRollbackData({});
                                setRollbackVersion(rev.versionNo);
                              },
                            },
                          ]
                        : []),
                    ]}
                  />
                ),
              },
            ]}
          />

          <Spin spinning={diffLoading}>
            {diffView && (
              <Space orientation="vertical" size={8} style={{width: '100%'}}>
                <Typography.Text strong>
                  {`${t('infra.config.diffCompare', '行级差异比对')}: v${diffView.fromVersion} -> v${diffView.toVersion}`}
                </Typography.Text>
                <div className="infra-diff-box">
                  {diffView.lines.map((line, idx) => (
                    <div key={`${line.lineNumber}-${line.type}-${idx}`} className={`infra-diff-line infra-diff-line--${line.type}`}>
                      <span style={{width: 36, opacity: 0.6}}>{line.lineNumber}</span>
                      <span style={{width: 14}}>{line.type === 'ADDED' ? '+' : line.type === 'REMOVED' ? '-' : ' '}</span>
                      <span>{line.text}</span>
                    </div>
                  ))}
                </div>
              </Space>
            )}
          </Spin>
        </Space>
      </ResourceDrawer>

      <ResourceDrawer
        open={rollbackVersion != null}
        placement="right"
        defaultWidth={520}
        locked={busy}
        title={`${t('infra.config.drawer.rollback', '确认回滚配置版本')} · v${rollbackVersion ?? ''}`}
        onClose={() => setRollbackVersion(null)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setRollbackVersion(null)},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.config.action.rollback', '回滚此版本'), loading: busy, onClick: () => rollbackFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={rollbackFormRef}
          hideSubmit
          disabled={busy}
          formData={rollbackData}
          onChange={({formData}) => setRollbackData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handleRollback(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
        />
      </ResourceDrawer>

      <ResourceDrawer
        open={Boolean(deleteTarget)}
        placement="right"
        defaultWidth={520}
        locked={busy}
        title={`${t('infra.config.deleteConfirm', '确认受审计删除此配置条目？')} · ${deleteTarget?.dataId ?? ''}`}
        onClose={() => setDeleteTarget(null)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setDeleteTarget(null)},
              {key: 'submit', sort: 2, type: 'primary', danger: true, text: t('table.button.delete', '删除'), loading: busy, onClick: () => deleteFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={deleteFormRef}
          hideSubmit
          disabled={busy}
          formData={deleteData}
          onChange={({formData}) => setDeleteData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handleDelete(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
        />
      </ResourceDrawer>

      <ResourceDrawer
        open={refreshOpen}
        placement="right"
        defaultWidth={520}
        locked={busy}
        title={t('infra.config.drawer.refresh', '受控触发配置变更刷新')}
        onClose={() => setRefreshOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('infra.common.cancel', '取消'), disabled: busy, onClick: () => setRefreshOpen(false)},
              {key: 'submit', sort: 2, type: 'primary', text: t('infra.common.submit', '确认提交'), loading: busy, onClick: () => refreshFormRef.current?.submit()},
            ]}
          />
        }
      >
        {actionError && <Alert type="error" showIcon title={actionError} style={{marginBottom: 12}} />}
        <SForm
          ref={refreshFormRef}
          hideSubmit
          disabled={busy}
          formData={refreshData}
          onChange={({formData}) => setRefreshData(formData as Record<string, unknown>)}
          onSubmit={({formData}) => {
            void handleTriggerRefresh(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              targetService: {type: 'string', title: t('infra.config.targetService', '目标服务（可选，留空刷新全部）')},
              reason: {type: 'string', minLength: 2, title: t('infra.common.reason', '操作原因')},
            },
          }}
        />
      </ResourceDrawer>
    </div>
  );
}
