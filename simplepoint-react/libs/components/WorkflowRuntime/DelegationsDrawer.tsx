import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {DEFAULT_TABLE_PAGE_SIZE, TABLE_PAGE_SIZES} from '@simplepoint/shared/types/pagination';
import {workflowApi, type SaveDelegationCommand, type WorkflowDelegation} from '@simplepoint/shared/workflow/api';
import {Alert, App, Modal, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {type ComponentProps, useEffect, useMemo, useRef, useState} from 'react';
import DataTable from '../DataTable';
import ReferenceLabel from '../ReferenceLabel';
import ResourceDrawer from '../ResourceDrawer';
import type {SFormHandle} from '../SForm';
import SForm from '../SForm/Lazy';
import StatusTag from '../StatusTag';
import TableActions from '../Table/Actions';

type FormSchema = ComponentProps<typeof SForm>['schema'];
type DelegationDraft = Partial<SaveDelegationCommand>;

export default function DelegationsDrawer({open, onClose}: {open: boolean; onClose: () => void}) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const selected = usePageSelected();
  const operation = useOperationScope();
  const busy = operation.busy;
  const formRef = useRef<SFormHandle>(null);
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [editing, setEditing] = useState<WorkflowDelegation | null>(null);
  const [formOpen, setFormOpen] = useState(false);
  const [draft, setDraft] = useState<DelegationDraft>({enabled: true});
  const [error, setError] = useState('');
  const [deleteTarget, setDeleteTarget] = useState<WorkflowDelegation | null>(null);
  const [deleteError, setDeleteError] = useState('');

  const locked = busy || formOpen || Boolean(deleteTarget);
  usePageRetention(!open && !locked, open || locked);

  useEffect(() => {
    if (!open) {
      setPage(0);
      setFormOpen(false);
      setEditing(null);
      setError('');
      setDeleteTarget(null);
      setDeleteError('');
    }
  }, [open]);

  const listQuery = useOwnedData(
    ['workflow', 'delegations', open, page, pageSize],
    ({signal}) => workflowApi.delegations(false, page, pageSize, signal),
    {enabled: open && selected, retry: false},
  );

  const total = listQuery.data?.totalElements ?? 0;
  useEffect(() => {
    if (!listQuery.isFetching && listQuery.data && page > 0 && page * pageSize >= total) {
      setPage(Math.max(0, Math.ceil(total / pageSize) - 1));
    }
  }, [listQuery.isFetching, listQuery.data, page, pageSize, total]);

  const schema = useMemo<FormSchema>(() => ({
    type: 'object',
    required: ['delegateId', 'startAt', 'endAt'],
    properties: {
      delegateId: {type: 'string', title: t('workflow.delegation.delegate', '代理人')},
      definitionKey: {
        type: 'string',
        title: t('workflow.delegation.definitionKey', '限定流程标识（留空表示全部流程）'),
        maxLength: 80,
      },
      startAt: {type: 'string', format: 'date-time', title: t('workflow.delegation.startAt', '生效开始时间')},
      endAt: {type: 'string', format: 'date-time', title: t('workflow.delegation.endAt', '生效结束时间')},
      enabled: {type: 'boolean', title: t('workflow.delegation.enabled', '启用规则'), default: true},
      reason: {type: 'string', title: t('workflow.delegation.reason', '代理说明'), maxLength: 500},
    },
  }), [t]);

  const openCreate = () => {
    if (locked || !selected) return;
    const now = new Date();
    const end = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000);
    setEditing(null);
    setDraft({startAt: now.toISOString(), endAt: end.toISOString(), enabled: true});
    setError('');
    setFormOpen(true);
  };

  const openEdit = (row: WorkflowDelegation) => {
    if (locked || !selected) return;
    setEditing(row);
    setDraft({
      delegateId: row.delegateId,
      definitionKey: row.definitionKey || undefined,
      startAt: row.startAt,
      endAt: row.endAt,
      enabled: row.enabled,
      reason: row.reason || undefined,
    });
    setError('');
    setFormOpen(true);
  };

  const closeForm = () => {
    if (operation.isBusy()) return;
    setFormOpen(false);
    setEditing(null);
    setError('');
  };

  const openDelete = (row: WorkflowDelegation) => {
    if (locked || !selected) return;
    setDeleteError('');
    setDeleteTarget(row);
  };

  const closeDelete = () => {
    if (operation.isBusy()) return;
    setDeleteTarget(null);
    setDeleteError('');
  };

  const handleSave = async (values: DelegationDraft) => {
    if (!values.delegateId || !values.startAt || !values.endAt) return;
    const controller = operation.begin();
    if (!controller) return;
    setError('');
    try {
      const payload: SaveDelegationCommand = {
        delegateId: values.delegateId,
        definitionKey: values.definitionKey?.trim() || undefined,
        startAt: values.startAt,
        endAt: values.endAt,
        enabled: values.enabled !== false,
        reason: values.reason?.trim() || undefined,
      };
      if (editing) {
        await workflowApi.updateDelegation(editing.id, payload, controller.signal);
      } else {
        await workflowApi.createDelegation(payload, controller.signal);
      }
      if (!operation.current(controller.signal)) return;
      setFormOpen(false);
      setEditing(null);
      message.success(t('workflow.delegation.saved', '审批代理规则已保存'));
      void listQuery.refetch();
    } catch (reason) {
      if (operation.current(controller.signal)) {
        setError(resolveApiErrorMessage(reason, t('workflow.delegation.saveFailed', '审批代理规则保存失败')));
      }
    } finally {
      operation.finish(controller);
    }
  };

  const confirmDelete = async () => {
    if (!deleteTarget) return;
    const target = deleteTarget;
    const controller = operation.begin();
    if (!controller) return;
    setDeleteError('');
    try {
      await workflowApi.deleteDelegation(target.id, controller.signal);
      if (!operation.current(controller.signal)) return;
      setDeleteTarget(null);
      message.success(t('workflow.delegation.deleted', '审批代理规则已删除'));
      void listQuery.refetch();
    } catch (reason) {
      if (operation.current(controller.signal)) {
        setDeleteError(resolveApiErrorMessage(reason, t('workflow.delegation.deleteFailed', '审批代理规则删除失败')));
      }
    } finally {
      operation.finish(controller);
    }
  };

  const columns: ColumnsType<WorkflowDelegation> = [
    {
      title: t('workflow.delegation.delegator', '委托人'),
      dataIndex: 'delegatorName',
      width: 130,
      render: (v, r) => <ReferenceLabel value={r.delegatorId} projection={{id: r.delegatorId, label: v || null}} />,
    },
    {
      title: t('workflow.delegation.delegate', '代理人'),
      dataIndex: 'delegateName',
      width: 130,
      render: (v, r) => <ReferenceLabel value={r.delegateId} projection={{id: r.delegateId, label: v || null}} />,
    },
    {title: t('workflow.delegation.scope', '适用流程'), dataIndex: 'definitionKey', width: 140, render: (v?: string) => v || t('workflow.delegation.allProcesses', '全部流程')},
    {title: t('workflow.delegation.startAt', '生效开始时间'), dataIndex: 'startAt', width: 170, render: (v?: string) => v ? formatDateTime(v, locale) : '—'},
    {title: t('workflow.delegation.endAt', '生效结束时间'), dataIndex: 'endAt', width: 170, render: (v?: string) => v ? formatDateTime(v, locale) : '—'},
    {
      title: t('workflow.delegation.status', '状态'),
      key: 'status',
      width: 110,
      render: (_, row) => (
        <StatusTag
          label={row.activeNow ? t('workflow.delegation.active', '生效中') : row.enabled ? t('workflow.delegation.scheduled', '未在时段') : t('workflow.delegation.disabled', '已停用')}
          tone={row.activeNow ? 'success' : row.enabled ? 'processing' : 'neutral'}
        />
      ),
    },
    {title: t('workflow.delegation.reason', '代理说明'), dataIndex: 'reason', width: 180, ellipsis: true, render: (v?: string) => v || '—'},
    {
      title: t('workflow.actions', '操作'),
      key: 'actions',
      width: 150,
      fixed: 'right',
      render: (_, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          isButtonDisabled={() => locked || !selected}
          buttons={[
            {key: 'edit', sort: 1, text: t('table.button.edit', '编辑'), type: 'link'},
            {key: 'delete', sort: 2, text: t('table.button.delete', '删除'), type: 'link', danger: true},
          ]}
          onButtonEvents={{
            edit: () => openEdit(row),
            delete: () => openDelete(row),
          }}
        />
      ),
    },
  ];

  return (
    <ResourceDrawer
      rootClassName="workflow-delegations-drawer"
      placement="right"
      defaultWidth={980}
      minWidth={600}
      title={t('workflow.delegation.title', '审批代理规则')}
      open={open}
      locked={locked}
      onClose={() => { if (!locked) onClose(); }}
    >
      {listQuery.error && (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 12, flexShrink: 0}}
          title={resolveApiErrorMessage(listQuery.error, t('workflow.loadFailed', '数据加载失败'))}
        />
      )}
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <DataTable<WorkflowDelegation>
          rowKey="id"
          storageKey="workflow.delegations"
          columns={columns}
          dataSource={listQuery.data?.content ?? []}
          loading={listQuery.isFetching}
          fitContainer
          defaultOrder="provided"
          selectable={false}
          refresh={() => { if (!locked) void listQuery.refetch(); }}
          toolbarExtra={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              isButtonDisabled={() => locked || !selected}
              buttons={[
                {key: 'create', sort: 1, icon: 'PlusOutlined', type: 'primary', text: t('workflow.delegation.create', '新增代理')},
              ]}
              onButtonEvents={{create: openCreate}}
            />
          }
          pagination={{
            current: page + 1,
            pageSize,
            total,
            pageSizeOptions: [...TABLE_PAGE_SIZES],
            showSizeChanger: true,
            disabled: locked,
            onChange: (nextPage, nextSize) => {
              if (locked) return;
              if (nextSize !== pageSize) {
                setPage(0);
                setPageSize(nextSize);
              } else {
                setPage(nextPage - 1);
              }
            },
          }}
          scroll={{x: 920}}
        />
      </div>

      <ResourceDrawer
        rootClassName="workflow-delegation-editor"
        placement="right"
        defaultWidth={560}
        minWidth={400}
        open={formOpen}
        locked={busy}
        title={editing ? t('workflow.delegation.edit', '编辑审批代理') : t('workflow.delegation.create', '新增代理')}
        onClose={closeForm}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('workflow.dialog.cancel', '取消'), disabled: busy},
              {key: 'save', sort: 2, type: 'primary', text: t('workflow.delegation.save', '保存规则'), loading: busy, disabled: busy},
            ]}
            onButtonEvents={{
              cancel: closeForm,
              save: () => formRef.current?.submit(),
            }}
          />
        }
      >
        <div style={{flex: 1, minHeight: 0, overflow: 'auto'}}>
          <Alert
            type="info"
            showIcon
            style={{marginBottom: 12}}
            title={t('workflow.delegation.hint', '配置请假或出差期间的审批代理规则后，指派给委托人的新审批任务将在生效时段内自动路由给代理人办理并留痕审计。')}
          />
          {error && <Alert type="error" showIcon title={error} style={{marginBottom: 12}} />}
          <SForm
            ref={formRef}
            hideSubmit
            schema={schema}
            uiSchema={{
              delegateId: {'ui:widget': 'UserSelect'},
              reason: {'ui:widget': 'textarea'},
            }}
            formData={draft}
            disabled={busy}
            submitLoading={busy}
            onChange={(e: {formData?: DelegationDraft}) => setDraft(e.formData ?? {})}
            onSubmit={(e: {formData?: DelegationDraft}) => void handleSave(e.formData ?? {})}
          />
        </div>
      </ResourceDrawer>

      <Modal
        wrapClassName="workflow-delegation-delete"
        open={Boolean(deleteTarget) && selected}
        destroyOnHidden={!deleteTarget}
        title={t('table.confirmDeleteTitle', '确认删除')}
        closable={!busy}
        mask={{closable: !busy}}
        keyboard={!busy}
        onCancel={closeDelete}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 1, text: t('workflow.dialog.cancel', '取消'), disabled: busy},
              {key: 'delete', sort: 2, type: 'primary', danger: true, text: t('table.button.delete', '删除'), loading: busy, disabled: busy},
            ]}
            onButtonEvents={{
              cancel: closeDelete,
              delete: () => void confirmDelete(),
            }}
          />
        }
      >
        {deleteTarget && (
          <Typography.Paragraph>
            {t('table.confirmPermanentDeleteContent', '永久删除选中的 {count} 条记录？', {count: 1})}
            {' '}
            {`${deleteTarget.delegateName || t('common.referenceUnavailable', '名称不可用')} · ${deleteTarget.definitionKey || t('workflow.delegation.allProcesses', '全部流程')}`}
          </Typography.Paragraph>
        )}
        {deleteError && <Alert type="error" showIcon title={deleteError} />}
      </Modal>
    </ResourceDrawer>
  );
}
