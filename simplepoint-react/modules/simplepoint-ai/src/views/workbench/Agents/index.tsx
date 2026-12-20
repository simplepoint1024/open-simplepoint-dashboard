import {openGlobalAiCopilot} from '@simplepoint/components/AiCopilot/pageContext';
import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {App as AntdApp, Space, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  AI_WORKBENCH_URLS,
  createAgent,
  deleteAgent,
  fetchAgentCapabilities,
  fetchAgentModels,
  fetchAuthorizedTools,
  fetchAvailableSkills,
  fetchKnowledgeBaseOptions,
  updateAgent,
  type AgentModelOption,
  type AgentView,
  type AiWorkbenchCapabilitiesView,
  type SkillView,
  type ToolView,
} from '@/api/agent';
import {
  AgentEditorDrawer,
  defaultAgentForm,
  toAgentForm,
  toAgentSaveCommand,
  type AgentFormValues,
} from './AgentEditorDrawer';
import {agentStatusLabel, skillCategoryLabel, thinkingEffortLabel} from '../agentLabels';

const STATUS_TONES: Record<string, StatusTone> = {
  PUBLISHED: 'success',
  DRAFT: 'warning',
  ARCHIVED: 'neutral',
};

function AgentsSession() {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {
    void ensure(['ai-agent', 'ai-common', 'common']);
  }, [ensure, locale]);
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();

  const [caps, setCaps] = useState<AiWorkbenchCapabilitiesView | null>(null);
  const [models, setModels] = useState<AgentModelOption[]>([]);
  const [skills, setSkills] = useState<SkillView[]>([]);
  const [tools, setTools] = useState<ToolView[]>([]);
  const [knowledgeBases, setKnowledgeBases] = useState<Array<{id: string; name: string}>>([]);

  const [editorOpen, setEditorOpen] = useState(false);
  const [editing, setEditing] = useState<AgentView | null>(null);
  const [formData, setFormData] = useState<AgentFormValues>(() => defaultAgentForm([]));
  const [saving, setSaving] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<AgentView | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const list = useRemoteList<AgentView>(AI_WORKBENCH_URLS.agents, pageSelected);

  useEffect(() => {
    void fetchAgentCapabilities().then(setCaps).catch(() => undefined);
    void fetchAgentModels().then(res => setModels(Array.isArray(res) ? res : [])).catch(() => undefined);
    void fetchAvailableSkills().then(res => setSkills(Array.isArray(res) ? res : [])).catch(() => undefined);
    void fetchAuthorizedTools().then(res => setTools(Array.isArray(res) ? res : [])).catch(() => undefined);
    void fetchKnowledgeBaseOptions()
      .then(res => setKnowledgeBases(Array.isArray(res?.content) ? res.content : []))
      .catch(() => undefined);
  }, []);

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultAgentForm(models));
    setEditorOpen(true);
  }, [models]);

  const openEdit = useCallback((row: AgentView) => {
    setEditing(row);
    setFormData(toAgentForm(row));
    setEditorOpen(true);
  }, []);

  const handleSave = useCallback(
    async (values: AgentFormValues) => {
      setSaving(true);
      try {
        const cmd = toAgentSaveCommand(values);
        if (editing) {
          await updateAgent(editing.id, cmd);
        } else {
          await createAgent(cmd);
        }
        message.success(t('ai.agents.message.saved', '智能体已保存'));
        setEditorOpen(false);
        await list.refresh();
      } finally {
        setSaving(false);
      }
    },
    [editing, list, message, t],
  );

  const handleCopyApi = useCallback(
    async (row: AgentView) => {
      const origin = typeof window !== 'undefined' ? window.location.origin : '';
      const snippet = `curl -X POST "${origin}/ai/v1/agents/${row.code}/chat/completions" \\\n  -H "Authorization: Bearer <YOUR_API_KEY>" \\\n  -H "Content-Type: application/json" \\\n  -d '{"model":"${row.availableModels?.[0]?.modelId ?? 'mimo-v2.6-flash'}","reasoning_effort":"${row.defaultThinkingEffort}","messages":[{"role":"user","content":"你好"}]}'`;
      try {
        await navigator.clipboard.writeText(snippet);
        message.success(t('ai.agents.message.apiCopied', '已复制 OpenAI 兼容 API 调用示例'));
      } catch {
        message.info(snippet);
      }
    },
    [message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await deleteAgent(deleteTarget.id);
      message.success(t('ai.agents.message.deleted', '智能体已删除'));
      setDeleteTarget(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : t('error.operationFailed', '删除失败'));
    } finally {
      setDeleting(false);
    }
  }, [deleteTarget, list, message, t]);

  const columns = useMemo<ColumnsType<AgentView>>(
    () => [
      {title: t('ai.agents.field.code', '智能体编码'), dataIndex: 'code', key: 'code', width: 170, ellipsis: true},
      {title: t('ai.agents.field.name', '智能体名称'), dataIndex: 'name', key: 'name', width: 160, ellipsis: true},
      {
        title: t('ai.agents.field.category', '业务分类'),
        dataIndex: 'category',
        key: 'category',
        width: 110,
        render: (val: string) => <Tag color="geekblue">{skillCategoryLabel(t, val)}</Tag>,
      },
      {
        title: t('ai.agents.field.defaultModelName', '默认模型'),
        dataIndex: 'defaultModelName',
        key: 'defaultModelName',
        width: 170,
        ellipsis: true,
        render: (val: string | null | undefined, row: AgentView) => (
          <Space size={4} wrap>
            <span>{val || '-'}</span>
            {row.allowUserModelSwitch && <Tag color="cyan">{row.availableModels?.length ?? 0} 可切换</Tag>}
          </Space>
        ),
      },
      {
        title: t('ai.agents.field.defaultThinkingEffort', '默认思考强度'),
        dataIndex: 'defaultThinkingEffort',
        key: 'defaultThinkingEffort',
        width: 120,
        render: (val: string) => <Tag color="purple">{thinkingEffortLabel(t, val)}</Tag>,
      },
      {
        title: t('ai.agents.field.status', '发布状态'),
        dataIndex: 'status',
        key: 'status',
        width: 100,
        render: (val: string) => <StatusTag tone={STATUS_TONES[val] ?? 'neutral'} label={agentStatusLabel(t, val)} />,
      },
      {
        title: t('ai.agents.field.enabled', '启用状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 90,
        render: (val: boolean) => (
          <StatusTag tone={val ? 'success' : 'neutral'} label={val ? t('ai.common.enabled', '启用') : t('ai.common.disabled', '停用')} />
        ),
      },
      {
        title: t('ai.agents.field.createdAt', '创建时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (val: string) => formatDateTime(val),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 280,
        fixed: 'right',
        render: (_: unknown, row: AgentView) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'chat',
                sort: 0,
                icon: 'MessageOutlined',
                text: t('ai.agents.button.chat', '立即对话'),
                onClick: () => openGlobalAiCopilot({agentCode: row.code}),
              },
              ...(row.publishToApi
                ? [
                    {
                      key: 'copyApi',
                      sort: 1,
                      icon: 'ApiOutlined',
                      text: t('ai.agents.button.copyApi', 'API'),
                      onClick: () => void handleCopyApi(row),
                    },
                  ]
                : []),
              ...(caps?.canEdit
                ? [
                    {
                      key: 'edit',
                      sort: 2,
                      icon: 'EditOutlined',
                      text: t('table.button.edit', '编辑'),
                      onClick: () => openEdit(row),
                    },
                  ]
                : []),
              ...(caps?.canDelete && !row.builtin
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
            ]}
          />
        ),
      },
    ],
    [caps, handleCopyApi, openEdit, t],
  );

  return (
    <>
      <DataTable<AgentView>
        {...list.tableProps}
        storageKey="ai-workbench-agents"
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
                  text: t('ai.agents.button.create', '新建智能体'),
                  onClick: openCreate,
                },
              ]}
            />
          ) : null
        }
      />

      <AgentEditorDrawer
        open={pageSelected && editorOpen}
        editing={editing}
        formData={formData}
        models={models}
        skills={skills}
        tools={tools}
        knowledgeBases={knowledgeBases}
        saving={saving}
        onChange={setFormData}
        onSubmit={values => void handleSave(values)}
        onClose={() => setEditorOpen(false)}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleteTarget)}
        pending={deleting}
        error={deleteError}
        title={t('table.button.delete', '删除智能体')}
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

export default function AiAgentsPage() {
  const scope = useQueryScope();
  return <AgentsSession key={JSON.stringify(scope)} />;
}
