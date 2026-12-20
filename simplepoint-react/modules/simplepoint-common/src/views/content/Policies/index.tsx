import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  type ContentCapabilitiesView,
  type PolicyRevisionView,
  type PolicyView,
  contentApi,
  contentUrls,
} from '@/api/content';
import {knowledgeSyncMeta, policyCategoryLabel, policyStatusMeta} from '../contentLabels';
import {
  PolicyDetailDrawer,
  PolicyEditorDrawer,
  type PolicyFormValues,
  PolicyRevisionsDrawer,
  defaultPolicyForm,
  toPolicyForm,
} from './PolicyDrawers';

const I18N_NAMESPACES = ['content', 'table', 'common'];

function PoliciesSession() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const pageSelected = usePageSelected();
  const operation = useOperationScope(contentUrls.policies);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const list = useRemoteList<PolicyView>(contentUrls.policies, pageSelected);
  const [caps, setCaps] = useState<ContentCapabilitiesView | null>(null);

  useEffect(() => {
    if (!pageSelected) return;
    const ctrl = new AbortController();
    contentApi
      .policyCapabilities(ctrl.signal)
      .then(res => {
        if (!ctrl.signal.aborted) setCaps(res);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [pageSelected]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<PolicyView | null>(null);
  const [formData, setFormData] = useState<PolicyFormValues>(() => defaultPolicyForm());
  const [saving, setSaving] = useState(false);

  const [detailRecord, setDetailRecord] = useState<PolicyView | null>(null);
  const [acking, setAcking] = useState(false);

  const [revisionsRecord, setRevisionsRecord] = useState<PolicyView | null>(null);
  const [revisionsList, setRevisionsList] = useState<PolicyRevisionView[]>([]);
  const [revisionsLoading, setRevisionsLoading] = useState(false);

  const [deleting, setDeleting] = useState<PolicyView | null>(null);
  const [deleteBusy, setDeleteBusy] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const hasOverlay = editorOpen || Boolean(detailRecord) || Boolean(revisionsRecord) || Boolean(deleting);
  const busy = saving || acking || deleteBusy || operation.busy;
  usePageRetention(!hasOverlay && !busy, hasOverlay || busy);

  useEffect(() => {
    if (!pageSelected) return;
    const params = new URLSearchParams(window.location.search);
    const deepId = params.get('id');
    if (!deepId) return;
    const ctrl = new AbortController();
    contentApi
      .getPolicy(deepId, ctrl.signal)
      .then(res => {
        if (!ctrl.signal.aborted) setDetailRecord(res);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [pageSelected]);

  const openRead = useCallback(
    async (row: PolicyView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const fresh = await contentApi.getPolicy(row.id, req.signal);
        if (operation.current(req.signal)) setDetailRecord(fresh);
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.notFound', '加载制度失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [message, operation, t],
  );

  const openRevisions = useCallback(
    async (row: PolicyView) => {
      setRevisionsRecord(row);
      setRevisionsLoading(true);
      try {
        const items = await contentApi.policyRevisions(row.id);
        setRevisionsList(items);
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.internal', '加载版本历史失败')));
      } finally {
        setRevisionsLoading(false);
      }
    },
    [message, t],
  );

  const handleSave = useCallback(
    async (values: PolicyFormValues) => {
      const req = operation.begin();
      if (!req) return;
      setSaving(true);
      try {
        const payload = {
          documentNumber: values.documentNumber?.trim() || null,
          title: values.title.trim(),
          category: values.category,
          issuingDepartmentName: values.issuingDepartmentName?.trim() || null,
          versionLabel: values.versionLabel?.trim() || 'v1.0',
          effectiveDate: values.effectiveDate || null,
          reviewDate: values.reviewDate || null,
          audienceType: values.audienceType || 'ALL',
          requireAck: Boolean(values.requireAck),
          aiKnowledgeSyncEnabled: values.aiKnowledgeSyncEnabled !== false,
          summary: values.summary?.trim() || null,
          changeNotes: values.changeNotes?.trim() || null,
          contentMarkdown: values.contentMarkdown,
          workflowDefinitionKey: values.workflowDefinitionKey?.trim() || null,
        };
        if (editing) {
          await contentApi.updatePolicy(editing.id, payload, req.signal);
        } else {
          await contentApi.createPolicy(payload, req.signal);
        }
        if (!operation.current(req.signal)) return;
        message.success(editing ? t('common.updated', '已更新') : t('common.created', '已创建'));
        setEditorOpen(false);
        setEditing(null);
        await list.refresh();
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('common.saveFailed', '保存失败')));
        }
      } finally {
        operation.finish(req);
        setSaving(false);
      }
    },
    [editing, list, message, operation, t],
  );

  const handlePublish = useCallback(
    async (row: PolicyView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const res = await contentApi.publishPolicy(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(
            res.aiKnowledgeSyncStatus === 'SYNCED'
              ? t('content.policies.publishedAndSynced', '规章制度已生效并自动同步至 AI 知识库')
              : t('content.policies.published', '规章制度已发布生效'),
          );
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '发布失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleRevise = useCallback(
    async (row: PolicyView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        const nextDraft = await contentApi.revisePolicy(row.id, {}, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.policies.revised', `已创建修订草稿 ${nextDraft.versionLabel}`));
          setEditing(nextDraft);
          setFormData(toPolicyForm(nextDraft));
          setEditorOpen(true);
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '发起修订失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleSyncKnowledge = useCallback(
    async (row: PolicyView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.syncPolicyKnowledge(row.id, req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.policies.synced', '已同步至 AI 规章制度知识库'));
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.knowledgeSyncFailed', '同步知识库失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleRepeal = useCallback(
    async (row: PolicyView) => {
      const req = operation.begin();
      if (!req) return;
      try {
        await contentApi.repealPolicy(row.id, '', req.signal);
        if (operation.current(req.signal)) {
          message.success(t('content.policies.repealed', '制度已废止并从 AI 知识库下架'));
          await list.refresh();
        }
      } catch (err) {
        if (operation.current(req.signal)) {
          message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '废止失败')));
        }
      } finally {
        operation.finish(req);
      }
    },
    [list, message, operation, t],
  );

  const handleAck = useCallback(
    async (id: string, remark: string) => {
      setAcking(true);
      try {
        const updated = await contentApi.ackPolicy(id, remark);
        setDetailRecord(updated);
        message.success(t('content.policies.acked', '合规签收完成'));
        await list.refresh();
      } catch (err) {
        message.error(resolveApiErrorMessage(err, t('content.error.invalidState', '签收失败')));
      } finally {
        setAcking(false);
      }
    },
    [list, message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleting) return;
    setDeleteBusy(true);
    setDeleteError('');
    try {
      await contentApi.deletePolicy(deleting.id);
      message.success(t('common.deleted', '已删除'));
      setDeleting(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(resolveApiErrorMessage(err, t('common.deleteFailed', '删除失败')));
    } finally {
      setDeleteBusy(false);
    }
  }, [deleting, list, message, t]);

  const columns = useMemo<ColumnsType<PolicyView>>(
    () => [
      {title: t('content.field.documentNumber', '制度编号'), dataIndex: 'documentNumber', key: 'documentNumber', width: 150},
      {
        title: t('content.field.title', '制度名称'),
        dataIndex: 'title',
        key: 'title',
        width: 260,
        render: (val: string, row) => <Typography.Link onClick={() => void openRead(row)}>{val}</Typography.Link>,
      },
      {
        title: t('content.field.category', '分类'),
        dataIndex: 'category',
        key: 'category',
        width: 110,
        render: (v: string) => <Tag color="blue">{policyCategoryLabel(v, t)}</Tag>,
      },
      {
        title: t('content.field.versionLabel', '版本'),
        dataIndex: 'versionLabel',
        key: 'versionLabel',
        width: 90,
        render: (v: string) => <Tag color="purple">{v}</Tag>,
      },
      {
        title: t('content.field.status', '状态'),
        dataIndex: 'status',
        key: 'status',
        width: 110,
        render: (v: string) => {
          const meta = policyStatusMeta(v, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('content.field.issuingDepartmentName', '发布部门'),
        dataIndex: 'issuingDepartmentName',
        key: 'issuingDepartmentName',
        width: 130,
        render: (v: string | null | undefined) => v || '—',
      },
      {
        title: t('content.field.effectiveDate', '生效日期'),
        dataIndex: 'effectiveDate',
        key: 'effectiveDate',
        width: 120,
        render: (v: string | null | undefined) => v || '—',
      },
      {
        title: t('content.field.aiKnowledgeSyncStatus', 'AI 知识库'),
        dataIndex: 'aiKnowledgeSyncStatus',
        key: 'aiKnowledgeSyncStatus',
        width: 110,
        render: (v: string) => {
          const meta = knowledgeSyncMeta(v, t);
          return <StatusTag label={meta.label} tone={meta.tone} />;
        },
      },
      {
        title: t('content.field.createdAt', '创建时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (v: string) => formatDateTime(v, locale),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        fixed: 'right',
        width: 280,
        render: (_: unknown, row) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {key: 'read', sort: 0, icon: 'EyeOutlined', text: t('content.button.read', '阅读'), onClick: () => void openRead(row)},
              ...(caps?.canEdit && row.status !== 'SUPERSEDED' && row.status !== 'REPEALED'
                ? [
                    {
                      key: 'edit',
                      sort: 1,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      onClick: () => {
                        setEditing(row);
                        setFormData(toPolicyForm(row));
                        setEditorOpen(true);
                      },
                    },
                  ]
                : []),
              ...(caps?.canPublish && row.status === 'DRAFT'
                ? [
                    {
                      key: 'publish',
                      sort: 2,
                      icon: 'CheckCircleOutlined',
                      text: t('content.button.publish', '生效'),
                      onClick: () => void handlePublish(row),
                    },
                  ]
                : []),
              ...(caps?.canEdit && row.status === 'EFFECTIVE'
                ? [
                    {
                      key: 'revise',
                      sort: 3,
                      icon: 'BranchesOutlined',
                      text: t('content.button.revise', '修订'),
                      onClick: () => void handleRevise(row),
                    },
                  ]
                : []),
              {
                key: 'revisions',
                sort: 4,
                icon: 'HistoryOutlined',
                text: t('content.button.revisions', '版本'),
                onClick: () => void openRevisions(row),
              },
              ...(caps?.canManage && row.status === 'EFFECTIVE'
                ? [
                    {
                      key: 'syncKnowledge',
                      sort: 5,
                      icon: 'RobotOutlined',
                      text: t('content.button.syncKnowledge', '入库'),
                      onClick: () => void handleSyncKnowledge(row),
                    },
                    {
                      key: 'repeal',
                      sort: 6,
                      icon: 'StopOutlined',
                      text: t('content.button.repeal', '废止'),
                      onClick: () => void handleRepeal(row),
                    },
                  ]
                : []),
              ...(caps?.canDelete
                ? [
                    {
                      key: 'delete',
                      sort: 7,
                      icon: 'DeleteOutlined',
                      text: t('table.button.delete', '删除'),
                      danger: true,
                      onClick: () => {
                        setDeleteError('');
                        setDeleting(row);
                      },
                    },
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [caps, handlePublish, handleRepeal, handleRevise, handleSyncKnowledge, locale, openRead, openRevisions, t],
  );

  return (
    <div style={{height: '100%', display: 'flex', flexDirection: 'column', gap: 8}}>
      {list.error ? (
        <Alert type="error" showIcon title={resolveApiErrorMessage(list.error, t('content.error.internal', '加载失败'))} />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <DataTable<PolicyView>
          {...list.tableProps}
          rowKey="id"
          defaultOrder="provided"
          selectable={false}
          storageKey="content.policies"
          columns={list.columns(columns)}
          fitContainer
          refresh={() => {
            void list.refresh();
          }}
          toolbarExtra={
            caps?.canCreate ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'add',
                    sort: 0,
                    type: 'primary',
                    icon: 'PlusOutlined',
                    text: t('table.button.create', '新建'),
                    disabled: busy,
                    onClick: () => {
                      setEditing(null);
                      setFormData(defaultPolicyForm());
                      setEditorOpen(true);
                    },
                  },
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <PolicyEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={values => void handleSave(values)}
        onClose={() => {
          if (!saving) {
            setEditorOpen(false);
            setEditing(null);
          }
        }}
      />

      <PolicyDetailDrawer
        open={pageSelected && Boolean(detailRecord)}
        record={detailRecord}
        acking={acking}
        onAck={(id, remark) => void handleAck(id, remark)}
        onClose={() => setDetailRecord(null)}
      />

      <PolicyRevisionsDrawer
        open={pageSelected && Boolean(revisionsRecord)}
        record={revisionsRecord}
        revisions={revisionsList}
        loading={revisionsLoading}
        onClose={() => {
          setRevisionsRecord(null);
          setRevisionsList([]);
        }}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleting)}
        pending={deleteBusy}
        error={deleteError || undefined}
        title={t('content.policies.deleteConfirm', '确认删除该规章制度？')}
        onConfirm={() => void handleDelete()}
        onCancel={() => {
          if (!deleteBusy) setDeleting(null);
        }}
      >
        <Typography.Paragraph style={{marginBottom: 0}}>
          {deleting ? `${deleting.documentNumber} · ${deleting.title}` : ''}
        </Typography.Paragraph>
      </DeleteConfirmation>
    </div>
  );
}

export default function PoliciesPage() {
  const scope = useQueryScope();
  return <PoliciesSession key={JSON.stringify(scope)} />;
}
