import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {App as AntdApp, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  AI_WORKBENCH_URLS,
  createTool,
  deleteTool,
  fetchToolCapabilities,
  patchToolPolicy,
  updateTool,
  type AiWorkbenchCapabilitiesView,
  type ToolView,
} from '@/api/agent';
import {
  ToolEditorDrawer,
  ToolTestDrawer,
  defaultToolForm,
  toToolForm,
  toToolSaveCommand,
  type ToolFormValues,
} from './ToolDrawers';
import {toolPolicyLabel, toolRiskLabel, toolSourceLabel} from '../agentLabels';

const POLICY_TONES: Record<string, StatusTone> = {
  AUTO: 'success',
  HITL_CONFIRM: 'warning',
  DENY: 'error',
};

const RISK_TONES: Record<string, StatusTone> = {
  READ: 'success',
  WRITE: 'warning',
  DESTRUCTIVE: 'error',
};

const SOURCE_TAG_COLORS: Record<string, string> = {
  PLATFORM_BUILTIN: 'blue',
  HTTP: 'purple',
  MCP: 'cyan',
  WORKFLOW: 'geekblue',
  APP_ACTION: 'gold',
  SANDBOX: 'volcano',
};

function ToolCenterSession() {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {
    void ensure(['ai-agent', 'ai-common', 'common']);
  }, [ensure, locale]);
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();
  const [caps, setCaps] = useState<AiWorkbenchCapabilitiesView | null>(null);
  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<ToolView | null>(null);
  const [formData, setFormData] = useState<ToolFormValues>(defaultToolForm);
  const [saving, setSaving] = useState(false);
  const [testingTool, setTestingTool] = useState<ToolView | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<ToolView | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const list = useRemoteList<ToolView>(AI_WORKBENCH_URLS.tools, pageSelected);

  useEffect(() => {
    void fetchToolCapabilities()
      .then(setCaps)
      .catch(() => undefined);
  }, []);

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultToolForm());
    setEditorOpen(true);
  }, []);

  const openEdit = useCallback((row: ToolView) => {
    setEditing(row);
    setFormData(toToolForm(row));
    setEditorOpen(true);
  }, []);

  const handleSave = useCallback(
    async (values: ToolFormValues) => {
      setSaving(true);
      try {
        const cmd = toToolSaveCommand(values);
        if (editing) {
          await updateTool(editing.id, cmd);
        } else {
          await createTool(cmd);
        }
        message.success(t('ai.tools.message.saved', '工具配置已保存'));
        setEditorOpen(false);
        await list.refresh();
      } finally {
        setSaving(false);
      }
    },
    [editing, list, message, t],
  );

  const handleTogglePolicy = useCallback(
    async (row: ToolView, confirmationPolicy: 'AUTO' | 'HITL_CONFIRM' | 'DENY') => {
      await patchToolPolicy(row.code, {confirmationPolicy});
      message.success(t('ai.tools.message.policyUpdated', '工具执行确认策略已更新'));
      await list.refresh();
    },
    [list, message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await deleteTool(deleteTarget.id);
      message.success(t('ai.tools.message.deleted', '工具已删除'));
      setDeleteTarget(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : t('error.operationFailed', '删除失败'));
    } finally {
      setDeleting(false);
    }
  }, [deleteTarget, list, message, t]);

  const columns = useMemo<ColumnsType<ToolView>>(
    () => [
      {title: t('ai.tools.field.code', '工具编码'), dataIndex: 'code', key: 'code', width: 220, ellipsis: true},
      {title: t('ai.tools.field.name', '工具名称'), dataIndex: 'name', key: 'name', width: 180, ellipsis: true},
      {
        title: t('ai.tools.field.sourceType', '来源类型'),
        dataIndex: 'sourceType',
        key: 'sourceType',
        width: 132,
        render: (val: string) => <Tag color={SOURCE_TAG_COLORS[val] ?? 'default'}>{toolSourceLabel(t, val)}</Tag>,
      },
      {title: t('ai.tools.field.category', '所属分类'), dataIndex: 'category', key: 'category', width: 110},
      {
        title: t('ai.tools.field.riskLevel', '风险等级'),
        dataIndex: 'riskLevel',
        key: 'riskLevel',
        width: 100,
        render: (val: string) => <StatusTag tone={RISK_TONES[val] ?? 'neutral'} label={toolRiskLabel(t, val)} />,
      },
      {
        title: t('ai.tools.field.confirmationPolicy', '执行确认策略'),
        dataIndex: 'confirmationPolicy',
        key: 'confirmationPolicy',
        width: 150,
        render: (val: string) => (
          <StatusTag tone={POLICY_TONES[val] ?? 'neutral'} label={toolPolicyLabel(t, val)} />
        ),
      },
      {
        title: t('ai.tools.field.enabled', '启用状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 90,
        render: (val: boolean) => (
          <StatusTag tone={val ? 'success' : 'neutral'} label={val ? t('ai.common.enabled', '启用') : t('ai.common.disabled', '停用')} />
        ),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 280,
        fixed: 'right',
        render: (_: unknown, row: ToolView) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              ...(caps?.canManage
                ? [
                    row.confirmationPolicy !== 'AUTO'
                      ? {
                          key: 'auto',
                          sort: 0,
                          icon: 'ThunderboltOutlined',
                          text: t('ai.tools.button.policyAuto', '设为免确认'),
                          onClick: () => void handleTogglePolicy(row, 'AUTO'),
                        }
                      : {
                          key: 'hitl',
                          sort: 0,
                          icon: 'SafetyCertificateOutlined',
                          text: t('ai.tools.button.policyHitl', '设为人工确认'),
                          onClick: () => void handleTogglePolicy(row, 'HITL_CONFIRM'),
                        },
                    {
                      key: 'test',
                      sort: 1,
                      icon: 'PlayCircleOutlined',
                      text: t('ai.tools.button.test', '调试'),
                      onClick: () => setTestingTool(row),
                    },
                    {
                      key: 'edit',
                      sort: 2,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      onClick: () => openEdit(row),
                    },
                    ...(!row.builtin
                      ? [
                          {
                            key: 'delete',
                            sort: 3,
                            icon: 'DeleteOutlined',
                            danger: true,
                            text: t('table.button.delete', '删除'),
                            onClick: () => setDeleteTarget(row),
                          },
                        ]
                      : []),
                  ]
                : []),
            ]}
          />
        ),
      },
    ],
    [caps, handleTogglePolicy, openEdit, t],
  );

  return (
    <>
      <DataTable<ToolView>
        {...list.tableProps}
        storageKey="ai-workbench-tool-center"
        rowKey="id"
        selectable={false}
        defaultOrder="provided"
        fitContainer
        columns={list.columns(columns)}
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
                  key: 'create',
                  sort: 0,
                  type: 'primary',
                  icon: 'PlusOutlined',
                  text: t('ai.tools.button.create', '新建自定义工具'),
                  onClick: openCreate,
                },
              ]}
            />
          ) : null
        }
      />

      <ToolEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        formData={formData}
        saving={saving}
        onChange={setFormData}
        onSubmit={values => void handleSave(values)}
        onClose={() => setEditorOpen(false)}
      />

      <ToolTestDrawer
        open={pageSelected && Boolean(testingTool)}
        tool={testingTool}
        onClose={() => setTestingTool(null)}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleteTarget)}
        pending={deleting}
        error={deleteError}
        title={t('table.button.delete', '删除工具')}
        onConfirm={() => void handleDelete()}
        onCancel={() => {
          setDeleteTarget(null);
          setDeleteError('');
        }}
      >
        {deleteTarget ? `${deleteTarget.name} (${deleteTarget.code})` : ''}
      </DeleteConfirmation>
    </>
  );
}

export default function AiToolCenterPage() {
  const scope = useQueryScope();
  return <ToolCenterSession key={JSON.stringify(scope)} />;
}
