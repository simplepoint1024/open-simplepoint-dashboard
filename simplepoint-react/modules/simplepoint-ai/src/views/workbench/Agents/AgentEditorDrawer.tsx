import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useMemo, useRef} from 'react';
import type {
  AgentModelOption,
  AgentSaveCommand,
  AgentView,
  SkillView,
  ToolView,
} from '@/api/agent';

export interface AgentFormValues {
  code: string;
  name: string;
  description: string;
  category: string;
  systemPrompt: string;
  defaultModelId: string;
  allowedModelIds: string[];
  allowUserModelSwitch: boolean;
  defaultThinkingEffort: string;
  allowedThinkingEfforts: string[];
  allowUserThinkingSwitch: boolean;
  temperature: number;
  maxOutputTokens: number;
  maxToolSteps: number;
  skillCodes: string[];
  toolCodes: string[];
  autoExecuteToolCodes: string[];
  knowledgeBaseIds: string[];
  memoryEnabled: boolean;
  publishToGlobalCopilot: boolean;
  publishToPortalWidget: boolean;
  publishToApi: boolean;
  welcomeMessage: string;
  suggestedPromptsText: string;
  status: string;
  enabled: boolean;
}

export function defaultAgentForm(models: AgentModelOption[]): AgentFormValues {
  const firstModel = models[0]?.id ?? '';
  return {
    code: '',
    name: '',
    description: '',
    category: 'GENERAL',
    systemPrompt: '你是 SimplePoint 企业级智能体助手。回答必须准确、简洁并严格遵循当前用户的组织权限与制度规范。',
    defaultModelId: firstModel,
    allowedModelIds: models.map(m => m.id),
    allowUserModelSwitch: true,
    defaultThinkingEffort: 'MEDIUM',
    allowedThinkingEfforts: ['NONE', 'LOW', 'MEDIUM', 'HIGH'],
    allowUserThinkingSwitch: true,
    temperature: 0.3,
    maxOutputTokens: 2048,
    maxToolSteps: 6,
    skillCodes: [],
    toolCodes: [],
    autoExecuteToolCodes: [],
    knowledgeBaseIds: [],
    memoryEnabled: true,
    publishToGlobalCopilot: true,
    publishToPortalWidget: true,
    publishToApi: true,
    welcomeMessage: '你好，我可以帮你查询企业制度、分析低代码业务数据或生成只读 SQL。',
    suggestedPromptsText: '',
    status: 'PUBLISHED',
    enabled: true,
  };
}

export function toAgentForm(row: AgentView): AgentFormValues {
  return {
    code: row.code ?? '',
    name: row.name ?? '',
    description: row.description ?? '',
    category: row.category ?? 'GENERAL',
    systemPrompt: row.systemPrompt ?? '',
    defaultModelId: row.defaultModelId ?? '',
    allowedModelIds: row.allowedModelIds ?? [],
    allowUserModelSwitch: row.allowUserModelSwitch !== false,
    defaultThinkingEffort: row.defaultThinkingEffort ?? 'MEDIUM',
    allowedThinkingEfforts: row.allowedThinkingEfforts ?? ['NONE', 'LOW', 'MEDIUM', 'HIGH'],
    allowUserThinkingSwitch: row.allowUserThinkingSwitch !== false,
    temperature: row.temperature ?? 0.3,
    maxOutputTokens: row.maxOutputTokens ?? 2048,
    maxToolSteps: row.maxToolSteps ?? 6,
    skillCodes: row.skillCodes ?? [],
    toolCodes: row.toolCodes ?? [],
    autoExecuteToolCodes: row.autoExecuteToolCodes ?? [],
    knowledgeBaseIds: row.knowledgeBaseIds ?? [],
    memoryEnabled: row.memoryEnabled !== false,
    publishToGlobalCopilot: row.publishToGlobalCopilot !== false,
    publishToPortalWidget: row.publishToPortalWidget !== false,
    publishToApi: row.publishToApi !== false,
    welcomeMessage: row.welcomeMessage ?? '',
    suggestedPromptsText: (row.suggestedPrompts ?? []).join('\n'),
    status: row.status ?? 'PUBLISHED',
    enabled: row.enabled !== false,
  };
}

export function toAgentSaveCommand(form: AgentFormValues): AgentSaveCommand {
  const suggested = form.suggestedPromptsText
    .split('\n')
    .map(line => line.trim())
    .filter(Boolean);
  return {
    code: form.code || null,
    name: form.name,
    description: form.description || null,
    category: form.category || 'GENERAL',
    systemPrompt: form.systemPrompt,
    defaultModelId: form.defaultModelId || null,
    allowedModelIds: form.allowedModelIds ?? [],
    allowUserModelSwitch: form.allowUserModelSwitch,
    defaultThinkingEffort: form.defaultThinkingEffort || 'MEDIUM',
    allowedThinkingEfforts: form.allowedThinkingEfforts ?? ['NONE', 'LOW', 'MEDIUM', 'HIGH'],
    allowUserThinkingSwitch: form.allowUserThinkingSwitch,
    temperature: form.temperature,
    maxOutputTokens: form.maxOutputTokens,
    maxToolSteps: form.maxToolSteps,
    skillCodes: form.skillCodes ?? [],
    toolCodes: form.toolCodes ?? [],
    autoExecuteToolCodes: form.autoExecuteToolCodes ?? [],
    knowledgeBaseIds: form.knowledgeBaseIds ?? [],
    memoryEnabled: form.memoryEnabled,
    publishToGlobalCopilot: form.publishToGlobalCopilot,
    publishToPortalWidget: form.publishToPortalWidget,
    publishToApi: form.publishToApi,
    welcomeMessage: form.welcomeMessage || null,
    suggestedPrompts: suggested,
    status: form.status || 'PUBLISHED',
    enabled: form.enabled,
  };
}

const AGENT_UI_SCHEMA = {
  description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  systemPrompt: {'ui:widget': 'textarea', 'ui:options': {rows: 6}},
  welcomeMessage: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  suggestedPromptsText: {'ui:widget': 'textarea', 'ui:options': {rows: 3}},
  allowUserModelSwitch: {'ui:widget': 'Switch'},
  allowUserThinkingSwitch: {'ui:widget': 'Switch'},
  memoryEnabled: {'ui:widget': 'Switch'},
  publishToGlobalCopilot: {'ui:widget': 'Switch'},
  publishToPortalWidget: {'ui:widget': 'Switch'},
  publishToApi: {'ui:widget': 'Switch'},
  enabled: {'ui:widget': 'Switch'},
};

export function AgentEditorDrawer({
  open,
  editing,
  formData,
  models,
  skills,
  tools,
  knowledgeBases,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: AgentView | null;
  formData: AgentFormValues;
  models: AgentModelOption[];
  skills: SkillView[];
  tools: ToolView[];
  knowledgeBases: Array<{id: string; name: string}>;
  saving: boolean;
  onChange: (next: AgentFormValues) => void;
  onSubmit: (values: AgentFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(() => {
    const modelIds = models.map(m => m.id);
    const modelNames = models.map(m => `${m.displayName || m.modelId} (${m.modelId})`);
    const skillCodes = skills.map(s => s.code);
    const skillNames = skills.map(s => `${s.name} (${s.code})`);
    const toolCodes = tools.map(tl => tl.code);
    const toolNames = tools.map(tl => `${tl.name} (${tl.code})`);
    const kbIds = knowledgeBases.map(k => k.id);
    const kbNames = knowledgeBases.map(k => k.name);
    const effortValues = ['NONE', 'LOW', 'MEDIUM', 'HIGH'];
    const effortLabels = [
      t('ai.agents.thinking.NONE', '关闭思考'),
      t('ai.agents.thinking.LOW', '轻量思考'),
      t('ai.agents.thinking.MEDIUM', '标准思考'),
      t('ai.agents.thinking.HIGH', '深度思考'),
    ];

    return {
      type: 'object',
      required: ['name', 'systemPrompt'],
      properties: {
        code: {type: 'string', title: t('ai.agents.field.code', '智能体编码'), readOnly: Boolean(editing?.builtin)},
        name: {type: 'string', title: t('ai.agents.field.name', '智能体名称')},
        description: {type: 'string', title: t('ai.agents.field.description', '功能简介')},
        category: {
          type: 'string',
          title: t('ai.agents.field.category', '业务分类'),
          enum: ['GENERAL', 'APP', 'DNA', 'CONTENT', 'WORKFLOW', 'CUSTOM'],
          enumNames: [
            t('ai.skills.category.GENERAL', '通用协作'),
            t('ai.skills.category.APP', '低代码应用'),
            t('ai.skills.category.DNA', '数据与 SQL'),
            t('ai.skills.category.CONTENT', '内容与制度'),
            'WORKFLOW',
            'CUSTOM',
          ],
        },
        systemPrompt: {type: 'string', title: t('ai.agents.field.systemPrompt', '系统提示词')},
        ...(modelIds.length > 0
          ? {
              defaultModelId: {
                type: 'string',
                title: t('ai.agents.field.defaultModelId', '默认对话模型'),
                enum: modelIds,
                enumNames: modelNames,
              },
              allowedModelIds: {
                type: 'array',
                title: t('ai.agents.field.allowedModelIds', '允许用户切换的模型范围'),
                uniqueItems: true,
                items: {type: 'string', enum: modelIds, enumNames: modelNames},
              },
            }
          : {}),
        allowUserModelSwitch: {type: 'boolean', title: t('ai.agents.field.allowUserModelSwitch', '允许用户切换模型')},
        defaultThinkingEffort: {
          type: 'string',
          title: t('ai.agents.field.defaultThinkingEffort', '默认思考强度'),
          enum: effortValues,
          enumNames: effortLabels,
        },
        allowedThinkingEfforts: {
          type: 'array',
          title: t('ai.agents.field.allowedThinkingEfforts', '允许用户切换的思考强度'),
          uniqueItems: true,
          items: {type: 'string', enum: effortValues, enumNames: effortLabels},
        },
        allowUserThinkingSwitch: {
          type: 'boolean',
          title: t('ai.agents.field.allowUserThinkingSwitch', '允许用户切换思考强度'),
        },
        ...(skillCodes.length > 0
          ? {
              skillCodes: {
                type: 'array',
                title: t('ai.agents.field.skillCodes', '挂载技能'),
                uniqueItems: true,
                items: {type: 'string', enum: skillCodes, enumNames: skillNames},
              },
            }
          : {}),
        ...(toolCodes.length > 0
          ? {
              toolCodes: {
                type: 'array',
                title: t('ai.agents.field.toolCodes', '授权工具（留空表示全部已授权工具）'),
                uniqueItems: true,
                items: {type: 'string', enum: toolCodes, enumNames: toolNames},
              },
              autoExecuteToolCodes: {
                type: 'array',
                title: t('ai.agents.field.autoExecuteToolCodes', '免确认自动执行工具白名单'),
                uniqueItems: true,
                items: {type: 'string', enum: toolCodes, enumNames: toolNames},
              },
            }
          : {}),
        ...(kbIds.length > 0
          ? {
              knowledgeBaseIds: {
                type: 'array',
                title: t('ai.agents.field.knowledgeBaseIds', '绑定知识库'),
                uniqueItems: true,
                items: {type: 'string', enum: kbIds, enumNames: kbNames},
              },
            }
          : {}),
        temperature: {type: 'number', title: t('ai.agents.field.temperature', '采样温度'), minimum: 0, maximum: 2},
        maxOutputTokens: {type: 'integer', title: t('ai.agents.field.maxOutputTokens', '最大输出 Token'), minimum: 256, maximum: 32768},
        maxToolSteps: {type: 'integer', title: t('ai.agents.field.maxToolSteps', '最大工具轮次'), minimum: 1, maximum: 12},
        memoryEnabled: {type: 'boolean', title: t('ai.agents.field.memoryEnabled', '启用个人长期记忆')},
        publishToGlobalCopilot: {type: 'boolean', title: t('ai.agents.field.publishToGlobalCopilot', '发布到全局悬浮助手')},
        publishToPortalWidget: {type: 'boolean', title: t('ai.agents.field.publishToPortalWidget', '发布到门户组件')},
        publishToApi: {type: 'boolean', title: t('ai.agents.field.publishToApi', '发布为 OpenAI 兼容 API')},
        welcomeMessage: {type: 'string', title: t('ai.agents.field.welcomeMessage', '开场欢迎语')},
        suggestedPromptsText: {type: 'string', title: t('ai.agents.field.suggestedPrompts', '推荐提问列表（每行一条）')},
        status: {
          type: 'string',
          title: t('ai.agents.field.status', '发布状态'),
          enum: ['DRAFT', 'PUBLISHED', 'ARCHIVED'],
          enumNames: [
            t('ai.agents.status.DRAFT', '草稿'),
            t('ai.agents.status.PUBLISHED', '已发布'),
            t('ai.agents.status.ARCHIVED', '已归档'),
          ],
        },
        enabled: {type: 'boolean', title: t('ai.agents.field.enabled', '启用状态')},
      },
    };
  }, [editing, knowledgeBases, models, skills, t, tools]);

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={760}
      locked={saving}
      title={editing ? t('ai.agents.drawer.editTitle', '编辑智能体配置') : t('ai.agents.drawer.createTitle', '新建企业 AI 智能体')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: saving, onClick: onClose},
            {
              key: 'save',
              sort: 1,
              type: 'primary',
              loading: saving,
              text: t('ok', '保存'),
              onClick: () => formRef.current?.submit(),
            },
          ]}
        />
      }
    >
      <SForm
        ref={formRef}
        schema={schema}
        uiSchema={AGENT_UI_SCHEMA}
        formData={formData}
        hideSubmit
        i18nNamespaces={['ai-agent', 'common']}
        onChange={e => onChange((e.formData ?? formData) as AgentFormValues)}
        onSubmit={e => onSubmit((e.formData ?? formData) as AgentFormValues)}
      />
    </ResourceDrawer>
  );
}
