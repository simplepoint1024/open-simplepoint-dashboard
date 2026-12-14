import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {workflowApi, type SaveDelegationCommand, type WorkflowDelegation} from '@simplepoint/shared/workflow/api';
import {Alert, App, Drawer, Modal, Space} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {type ComponentProps, useMemo, useRef, useState} from 'react';
import DataTable from '../DataTable';
import SForm from '../SForm/Lazy';
import StatusTag from '../StatusTag';
import TableActions from '../Table/Actions';

type FormSchema = ComponentProps<typeof SForm>['schema'];
type DelegationDraft = Partial<SaveDelegationCommand>;

export default function DelegationsDrawer({open, onClose}: {open: boolean; onClose: () => void}) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const [editing, setEditing] = useState<WorkflowDelegation | null>(null);
  const [formOpen, setFormOpen] = useState(false);
  const [draft, setDraft] = useState<DelegationDraft>({enabled: true});
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const busyRef = useRef(false);

  const listQuery = useOwnedData(
    ['workflow', 'delegations', open],
    ({signal}) => workflowApi.delegations(false, 0, 50, signal),
    {enabled: open, retry: false},
  );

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
    const now = new Date();
    const end = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000);
    setEditing(null);
    setDraft({startAt: now.toISOString(), endAt: end.toISOString(), enabled: true});
    setError('');
    setFormOpen(true);
  };

  const openEdit = (row: WorkflowDelegation) => {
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

  const handleSave = async (values: DelegationDraft) => {
    if (busyRef.current || !values.delegateId || !values.startAt || !values.endAt) return;
    busyRef.current = true;
    setBusy(true);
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
        await workflowApi.updateDelegation(editing.id, payload);
      } else {
        await workflowApi.createDelegation(payload);
      }
      setFormOpen(false);
      setEditing(null);
      message.success(t('workflow.delegation.saved', '审批代理规则已保存'));
      void listQuery.refetch();
    } catch (reason) {
      setError(resolveApiErrorMessage(reason, t('workflow.delegation.saveFailed', '审批代理规则保存失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const handleDelete = async (row: WorkflowDelegation) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    try {
      await workflowApi.deleteDelegation(row.id);
      message.success(t('workflow.delegation.deleted', '审批代理规则已删除'));
      void listQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('workflow.delegation.deleteFailed', '审批代理规则删除失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const columns: ColumnsType<WorkflowDelegation> = [
    {title: t('workflow.delegation.delegator', '委托人'), dataIndex: 'delegatorName', width: 130, render: (v, r) => v || r.delegatorId},
    {title: t('workflow.delegation.delegate', '代理人'), dataIndex: 'delegateName', width: 130, render: (v, r) => v || r.delegateId},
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
      width: 130,
      fixed: 'right',
      render: (_, row) => (
        <TableActions
          appearance="row"
          selectedKeys={[row.id]}
          selectedRows={[row]}
          isButtonDisabled={() => busy}
          buttons={[
            {key: 'edit', sort: 1, text: t('table.button.edit', '编辑'), type: 'link'},
            {key: 'delete', sort: 2, text: t('table.button.delete', '删除'), type: 'link', danger: true},
          ]}
          onButtonEvents={{
            edit: () => openEdit(row),
            delete: () => void handleDelete(row),
          }}
        />
      ),
    },
  ];

  return (
    <Drawer
      title={t('workflow.delegation.title', '审批代理规则')}
      open={open}
      width="min(980px, 94vw)"
      destroyOnHidden
      onClose={onClose}
      extra={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'refresh', sort: 1, icon: 'ReloadOutlined', text: t('workflow.action.refresh', '刷新'), loading: listQuery.isFetching},
            {key: 'create', sort: 2, icon: 'PlusOutlined', type: 'primary', text: t('workflow.delegation.create', '新增代理')},
          ]}
          onButtonEvents={{
            refresh: () => void listQuery.refetch(),
            create: openCreate,
          }}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <Alert
          type="info"
          showIcon
          title={t('workflow.delegation.hint', '配置请假或出差期间的审批代理规则后，指派给委托人的新审批任务将在生效时段内自动路由给代理人办理并留痕审计。')}
        />
        {listQuery.error && (
          <Alert type="error" showIcon title={resolveApiErrorMessage(listQuery.error, t('workflow.loadFailed', '数据加载失败'))} />
        )}
        <DataTable<WorkflowDelegation>
          rowKey="id"
          storageKey="workflow.delegations"
          columns={columns}
          dataSource={listQuery.data?.content ?? []}
          loading={listQuery.isFetching}
          pagination={false}
          scroll={{x: 920}}
        />
      </Space>

      <Modal
        open={formOpen}
        title={editing ? t('workflow.delegation.edit', '编辑审批代理') : t('workflow.delegation.create', '新增代理')}
        footer={null}
        destroyOnHidden
        maskClosable={false}
        onCancel={() => { if (!busyRef.current) setFormOpen(false); }}
      >
        {error && <Alert type="error" showIcon title={error} style={{marginBottom: 12}} />}
        <SForm
          schema={schema}
          uiSchema={{
            delegateId: {'ui:widget': 'UserSelect'},
            reason: {'ui:widget': 'textarea'},
            'ui:submitButtonOptions': {submitText: t('workflow.delegation.save', '保存规则')},
          }}
          formData={draft}
          disabled={busy}
          submitLoading={busy}
          onChange={(e: {formData?: DelegationDraft}) => setDraft(e.formData ?? {})}
          onSubmit={(e: {formData?: DelegationDraft}) => void handleSave(e.formData ?? {})}
        />
      </Modal>
    </Drawer>
  );
}
