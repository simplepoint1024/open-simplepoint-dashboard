import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Input, Space, Typography} from 'antd';
import {useMemo, useRef, useState} from 'react';
import {testToolExecution, type ToolSaveCommand, type ToolView} from '@/api/agent';
import {toolSourceLabel} from '../agentLabels';

const TOOL_SOURCE_TYPES = [
  'HTTP',
  'MCP',
  'WORKFLOW',
  'APP_ACTION',
  'SANDBOX',
  'PLATFORM_BUILTIN',
] as const;

const EXECUTION_CONFIG_EXAMPLES: Record<string, string> = {
  HTTP: JSON.stringify(
    {
      url: 'https://api.example.com/v1/query',
      method: 'POST',
      headers: {'X-Api-Key': 'replace-me'},
      allowPrivateNetwork: false,
    },
    null,
    2,
  ),
  MCP: JSON.stringify(
    {
      mcpServerId: 'mcp-server-id',
      mcpToolName: 'search_docs',
      headers: {},
    },
    null,
    2,
  ),
  WORKFLOW: JSON.stringify(
    {
      workflowDefinitionKey: 'leave_approval',
      titleTemplate: '审批申请 - {{applicant}}',
      businessKey: '',
      defaultVariables: {},
    },
    null,
    2,
  ),
  APP_ACTION: JSON.stringify(
    {
      actionKey: 'app_code:action_name',
      applicationId: 'application-id',
      pageId: 'page-id',
      defaultPayload: {},
    },
    null,
    2,
  ),
  SANDBOX: JSON.stringify(
    {
      poolId: 'runtime-pool-id',
      serverId: 'sandbox-runner',
      imageReference: 'ghcr.io/simplepoint/sandbox-runner:latest',
      command: 'python3',
      args: ['-c', "print('ok')"],
      memoryBytes: 268435456,
      nanoCpus: 500000000,
      pidsLimit: 128,
      timeoutSeconds: 60,
      networkMode: 'none',
      egressAllowlist: [],
      secretIds: [],
    },
    null,
    2,
  ),
  PLATFORM_BUILTIN: '{}',
};

const KNOWN_EXAMPLES = new Set(Object.values(EXECUTION_CONFIG_EXAMPLES).map(item => item.trim()));

function executionConfigHint(sourceType: string): string {
  switch (sourceType) {
    case 'HTTP':
      return '必填 url；可选 method (GET/POST/PUT/PATCH/DELETE)、headers、allowPrivateNetwork';
    case 'MCP':
      return '必填 mcpServerId（引用已注册 MCP Server ID）；可选 mcpToolName、headers';
    case 'WORKFLOW':
      return '必填 workflowDefinitionKey；可选 titleTemplate（支持 {{arg}} 模板）、businessKey、defaultVariables';
    case 'APP_ACTION':
      return '必填 actionKey（或 applicationId + pageId）；可选 defaultPayload';
    case 'SANDBOX':
      return '可选 poolId、serverId、imageReference、command、args、memoryBytes、nanoCpus、pidsLimit、networkMode、egressAllowlist、secretIds';
    case 'PLATFORM_BUILTIN':
      return '平台内置工具由系统按工具编码直接路由，无需额外执行配置 JSON';
    default:
      return '';
  }
}

export interface ToolFormValues {
  code: string;
  name: string;
  description: string;
  sourceType: string;
  category: string;
  riskLevel: string;
  confirmationPolicy: string;
  inputSchemaJson: string;
  executionConfigJson: string;
  requiredAuthority: string;
  timeoutSeconds: number;
  enabled: boolean;
}

export function defaultToolForm(): ToolFormValues {
  return {
    code: '',
    name: '',
    description: '',
    sourceType: 'HTTP',
    category: 'CUSTOM',
    riskLevel: 'READ',
    confirmationPolicy: 'HITL_CONFIRM',
    inputSchemaJson: JSON.stringify(
      {type: 'object', properties: {keyword: {type: 'string', description: '查询关键词'}}},
      null,
      2,
    ),
    executionConfigJson: EXECUTION_CONFIG_EXAMPLES.HTTP,
    requiredAuthority: '',
    timeoutSeconds: 30,
    enabled: true,
  };
}

export function toToolForm(row: ToolView): ToolFormValues {
  return {
    code: row.code ?? '',
    name: row.name ?? '',
    description: row.description ?? '',
    sourceType: row.sourceType ?? 'HTTP',
    category: row.category ?? 'CUSTOM',
    riskLevel: row.riskLevel ?? 'READ',
    confirmationPolicy: row.confirmationPolicy ?? 'HITL_CONFIRM',
    inputSchemaJson: row.inputSchemaJson ?? '{}',
    executionConfigJson: row.executionConfigJson ?? '{}',
    requiredAuthority: row.requiredAuthority ?? '',
    timeoutSeconds: row.timeoutSeconds ?? 30,
    enabled: row.enabled !== false,
  };
}

export function toToolSaveCommand(form: ToolFormValues): ToolSaveCommand {
  return {
    code: form.code,
    name: form.name,
    description: form.description || null,
    sourceType: form.sourceType || 'HTTP',
    category: form.category || 'CUSTOM',
    riskLevel: form.riskLevel || 'READ',
    confirmationPolicy: form.confirmationPolicy || 'HITL_CONFIRM',
    inputSchemaJson: form.inputSchemaJson || '{}',
    executionConfigJson: form.executionConfigJson || null,
    requiredAuthority: form.requiredAuthority || null,
    timeoutSeconds: form.timeoutSeconds ?? 30,
    enabled: form.enabled,
  };
}

export function ToolEditorDrawer({
  open,
  editing,
  formData,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: ToolView | null;
  formData: ToolFormValues;
  saving: boolean;
  onChange: (next: ToolFormValues) => void;
  onSubmit: (values: ToolFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const activeSourceType = formData.sourceType || 'HTTP';
  const currentExample = EXECUTION_CONFIG_EXAMPLES[activeSourceType] ?? '{}';

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['code', 'name'],
      properties: {
        code: {type: 'string', title: t('ai.tools.field.code', '工具编码'), readOnly: Boolean(editing?.builtin)},
        name: {type: 'string', title: t('ai.tools.field.name', '工具名称')},
        description: {type: 'string', title: t('ai.tools.field.description', '能力说明')},
        sourceType: {
          type: 'string',
          title: t('ai.tools.field.sourceType', '来源类型'),
          enum: [...TOOL_SOURCE_TYPES],
          enumNames: TOOL_SOURCE_TYPES.map(item => toolSourceLabel(t, item)),
          readOnly: Boolean(editing?.builtin),
        },
        category: {type: 'string', title: t('ai.tools.field.category', '所属分类')},
        riskLevel: {
          type: 'string',
          title: t('ai.tools.field.riskLevel', '风险等级'),
          enum: ['READ', 'WRITE', 'DESTRUCTIVE'],
          enumNames: [
            t('ai.tools.risk.READ', '只读'),
            t('ai.tools.risk.WRITE', '写入'),
            t('ai.tools.risk.HIGH_RISK', '高危'),
          ],
        },
        confirmationPolicy: {
          type: 'string',
          title: t('ai.tools.field.confirmationPolicy', '执行确认策略'),
          enum: ['AUTO', 'HITL_CONFIRM', 'DENY'],
          enumNames: [
            t('ai.tools.policy.AUTO', '免确认自动执行'),
            t('ai.tools.policy.HITL_CONFIRM', '人工确认后执行'),
            t('ai.tools.policy.DENY', '禁止执行'),
          ],
        },
        requiredAuthority: {type: 'string', title: t('ai.tools.field.requiredAuthority', '所需权限编码')},
        timeoutSeconds: {
          type: 'integer',
          title: t('ai.tools.field.timeoutSeconds', '超时时间(秒)'),
          minimum: 3,
          maximum: 600,
        },
        enabled: {type: 'boolean', title: t('ai.tools.field.enabled', '启用状态')},
        inputSchemaJson: {type: 'string', title: t('ai.tools.field.inputSchemaJson', '参数 JSON Schema')},
        executionConfigJson: {
          type: 'string',
          title: `${t('ai.tools.field.executionConfigJson', '执行配置 JSON')} (${toolSourceLabel(t, activeSourceType)})`,
          description: executionConfigHint(activeSourceType),
        },
      },
    }),
    [activeSourceType, editing, t],
  );

  const uiSchema = useMemo(
    () => ({
      description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
      inputSchemaJson: {'ui:widget': 'textarea', 'ui:options': {rows: 5}},
      executionConfigJson: {
        'ui:widget': 'textarea',
        'ui:placeholder': currentExample,
        'ui:options': {rows: 7},
      },
      enabled: {'ui:widget': 'Switch'},
    }),
    [currentExample],
  );

  const handleFormChange = (next: ToolFormValues) => {
    if (!editing && next.sourceType !== formData.sourceType) {
      const currentRaw = (next.executionConfigJson || '').trim();
      const shouldReplace = !currentRaw || currentRaw === '{}' || KNOWN_EXAMPLES.has(currentRaw);
      if (shouldReplace) {
        onChange({
          ...next,
          executionConfigJson: EXECUTION_CONFIG_EXAMPLES[next.sourceType] ?? '{}',
        });
        return;
      }
    }
    onChange(next);
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={680}
      locked={saving}
      title={editing ? t('ai.tools.drawer.editTitle', '编辑工具配置') : t('ai.tools.button.create', '新建自定义工具')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: saving, onClick: onClose},
            ...(!editing?.builtin
              ? [
                  {
                    key: 'fillTemplate',
                    sort: 1,
                    icon: 'FileTextOutlined',
                    disabled: saving,
                    text: t('ai.tools.button.fillExample', '填入配置示例'),
                    onClick: () =>
                      onChange({
                        ...formData,
                        executionConfigJson: currentExample,
                      }),
                  },
                ]
              : []),
            {
              key: 'save',
              sort: 2,
              type: 'primary',
              icon: 'SaveOutlined',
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
        uiSchema={uiSchema}
        formData={formData}
        hideSubmit
        i18nNamespaces={['ai-agent', 'common']}
        onChange={e => handleFormChange((e.formData ?? formData) as ToolFormValues)}
        onSubmit={e => onSubmit((e.formData ?? formData) as ToolFormValues)}
      />
    </ResourceDrawer>
  );
}

export function ToolTestDrawer({
  open,
  tool,
  onClose,
}: {
  open: boolean;
  tool: ToolView | null;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const [argsJson, setArgsJson] = useState('{}');
  const [running, setRunning] = useState(false);
  const [resultText, setResultText] = useState('');
  const [errorText, setErrorText] = useState('');

  const run = async () => {
    if (!tool) return;
    setRunning(true);
    setErrorText('');
    setResultText('');
    try {
      const parsed = argsJson.trim() ? (JSON.parse(argsJson) as Record<string, unknown>) : {};
      const out = await testToolExecution(tool.code, parsed);
      setResultText(JSON.stringify(out, null, 2));
    } catch (err) {
      setErrorText(err instanceof Error ? err.message : t('error.operationFailed', '操作失败'));
    } finally {
      setRunning(false);
    }
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={560}
      locked={running}
      title={`${t('ai.tools.drawer.testTitle', '工具调试执行')}${tool ? ` · ${tool.name}` : ''}`}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'close', sort: 0, text: t('close', '关闭'), disabled: running, onClick: onClose},
            {
              key: 'run',
              sort: 1,
              type: 'primary',
              icon: 'PlayCircleOutlined',
              loading: running,
              text: t('ai.tools.test.run', '立即执行'),
              onClick: () => void run(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        {tool?.description && <Typography.Text type="secondary">{tool.description}</Typography.Text>}
        <div>
          <Typography.Text strong>{t('ai.tools.test.arguments', '调用参数 JSON')}</Typography.Text>
          <Input.TextArea
            rows={6}
            style={{marginTop: 6, fontFamily: 'monospace'}}
            value={argsJson}
            onChange={e => setArgsJson(e.target.value)}
          />
        </div>
        {errorText && <Alert type="error" showIcon title={errorText} />}
        {resultText && (
          <div>
            <Typography.Text strong>{t('ai.tools.test.result', '执行结果')}</Typography.Text>
            <Input.TextArea
              rows={12}
              readOnly
              style={{marginTop: 6, fontFamily: 'monospace'}}
              value={resultText}
            />
          </div>
        )}
      </Space>
    </ResourceDrawer>
  );
}
