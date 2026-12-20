import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Input, Space, Typography} from 'antd';
import {useMemo, useRef, useState} from 'react';
import {testToolExecution, type ToolSaveCommand, type ToolView} from '@/api/agent';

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
    executionConfigJson: JSON.stringify(
      {url: 'https://httpbin.org/get', method: 'GET', headers: {}},
      null,
      2,
    ),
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

const TOOL_UI_SCHEMA = {
  description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  inputSchemaJson: {'ui:widget': 'textarea', 'ui:options': {rows: 6}},
  executionConfigJson: {'ui:widget': 'textarea', 'ui:options': {rows: 5}},
  enabled: {'ui:widget': 'Switch'},
};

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
          enum: ['HTTP', 'PLATFORM_BUILTIN', 'MCP', 'WORKFLOW', 'APP_ACTION'],
          enumNames: [
            t('ai.tools.source.HTTP', '自定义 HTTP'),
            t('ai.tools.source.BUILTIN', '平台内置'),
            t('ai.tools.source.MCP', 'MCP 能力'),
            'WORKFLOW',
            'APP_ACTION',
          ],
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
        timeoutSeconds: {type: 'integer', title: t('ai.tools.field.timeoutSeconds', '超时时间(秒)'), minimum: 3, maximum: 120},
        enabled: {type: 'boolean', title: t('ai.tools.field.enabled', '启用状态')},
        inputSchemaJson: {type: 'string', title: t('ai.tools.field.inputSchemaJson', '参数 JSON Schema')},
        executionConfigJson: {type: 'string', title: t('ai.tools.field.executionConfigJson', 'HTTP 执行配置 JSON')},
      },
    }),
    [editing, t],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={640}
      locked={saving}
      title={editing ? t('ai.tools.drawer.editTitle', '编辑工具配置') : t('ai.tools.drawer.createTitle', '新建自定义 HTTP 工具')}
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
        uiSchema={TOOL_UI_SCHEMA}
        formData={formData}
        hideSubmit
        i18nNamespaces={['ai-agent', 'common']}
        onChange={e => onChange((e.formData ?? formData) as ToolFormValues)}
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
