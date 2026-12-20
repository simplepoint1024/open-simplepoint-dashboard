import type {RJSFSchema} from '@rjsf/utils';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {Alert, Checkbox, Collapse, Input, Space, Typography, Upload} from 'antd';
import {useMemo, useRef, useState} from 'react';
import {
  importSkillMarkdown,
  type SkillSaveCommand,
  type SkillView,
  type ToolView,
} from '@/api/agent';

export interface SkillFormValues {
  code: string;
  name: string;
  description: string;
  category: string;
  skillVersion: string;
  status: string;
  triggerHintsText: string;
  boundToolCodes: string[];
  tagsText: string;
  instructionsMarkdown: string;
  enabled: boolean;
}

export function defaultSkillForm(): SkillFormValues {
  return {
    code: '',
    name: '',
    description: '',
    category: 'GENERAL',
    skillVersion: '1.0.0',
    status: 'PUBLISHED',
    triggerHintsText: '',
    boundToolCodes: [],
    tagsText: '',
    instructionsMarkdown: '# 技能执行步骤\n\n1. 先理解用户需求与当前上下文。\n2. 优先调用授权工具查询真实数据并附带出处。\n3. 给出清晰、可执行的结论。',
    enabled: true,
  };
}

export function toSkillForm(row: SkillView): SkillFormValues {
  return {
    code: row.code ?? '',
    name: row.name ?? '',
    description: row.description ?? '',
    category: row.category ?? 'GENERAL',
    skillVersion: row.skillVersion ?? '1.0.0',
    status: row.status ?? 'PUBLISHED',
    triggerHintsText: (row.triggerHints ?? []).join(', '),
    boundToolCodes: row.boundToolCodes ?? [],
    tagsText: (row.tags ?? []).join(', '),
    instructionsMarkdown: row.instructionsMarkdown ?? '',
    enabled: row.enabled !== false,
  };
}

function splitCsv(text: string): string[] {
  return text
    .split(/[,，\n]/)
    .map(s => s.trim())
    .filter(Boolean);
}

export function toSkillSaveCommand(form: SkillFormValues): SkillSaveCommand {
  return {
    code: form.code || null,
    name: form.name,
    description: form.description || null,
    category: form.category || 'GENERAL',
    skillVersion: form.skillVersion || '1.0.0',
    status: form.status || 'PUBLISHED',
    triggerHints: splitCsv(form.triggerHintsText),
    instructionsMarkdown: form.instructionsMarkdown,
    boundToolCodes: form.boundToolCodes ?? [],
    boundKnowledgeBaseIds: [],
    tags: splitCsv(form.tagsText),
    enabled: form.enabled,
  };
}

function buildLiveSkillMarkdown(form: SkillFormValues): string {
  const triggers = splitCsv(form.triggerHintsText);
  const tags = splitCsv(form.tagsText);
  const lines = [
    '---',
    `name: ${form.name || 'untitled-skill'}`,
    `code: ${form.code || 'untitled-skill'}`,
    ...(form.description ? [`description: ${form.description}`] : []),
    `category: ${form.category || 'GENERAL'}`,
    `version: ${form.skillVersion || '1.0.0'}`,
    ...(triggers.length ? ['triggers:', ...triggers.map(v => `  - ${v}`)] : []),
    ...(form.boundToolCodes.length ? ['tools:', ...form.boundToolCodes.map(v => `  - ${v}`)] : []),
    ...(tags.length ? ['tags:', ...tags.map(v => `  - ${v}`)] : []),
    '---',
    '',
    form.instructionsMarkdown || '',
  ];
  return lines.join('\n');
}

const SKILL_UI_SCHEMA = {
  description: {'ui:widget': 'textarea', 'ui:options': {rows: 2}},
  instructionsMarkdown: {'ui:widget': 'MarkdownEditor', 'ui:options': {minHeight: 340, maxHeight: 520, defaultMode: 'split'}},
  enabled: {'ui:widget': 'Switch'},
};

export function SkillDesignerDrawer({
  open,
  editing,
  formData,
  tools,
  saving,
  onChange,
  onSubmit,
  onClose,
}: {
  open: boolean;
  editing: SkillView | null;
  formData: SkillFormValues;
  tools: ToolView[];
  saving: boolean;
  onChange: (next: SkillFormValues) => void;
  onSubmit: (values: SkillFormValues) => void;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const formRef = useRef<SFormHandle>(null);

  const schema = useMemo<RJSFSchema>(
    () => ({
      type: 'object',
      required: ['name', 'instructionsMarkdown'],
      properties: {
        code: {type: 'string', title: t('ai.skills.field.code', '技能编码'), readOnly: Boolean(editing?.builtin)},
        name: {type: 'string', title: t('ai.skills.field.name', '技能名称')},
        description: {type: 'string', title: t('ai.skills.field.description', '技能说明')},
        category: {
          type: 'string',
          title: t('ai.skills.field.category', '业务分类'),
          enum: ['GENERAL', 'CONTENT', 'APP', 'DNA', 'WORKFLOW', 'CUSTOM'],
          enumNames: [
            t('ai.skills.category.GENERAL', '通用协作'),
            t('ai.skills.category.CONTENT', '内容与制度'),
            t('ai.skills.category.APP', '低代码应用'),
            t('ai.skills.category.DNA', '数据与 SQL'),
            'WORKFLOW',
            'CUSTOM',
          ],
        },
        skillVersion: {type: 'string', title: t('ai.skills.field.version', '版本')},
        status: {
          type: 'string',
          title: t('ai.skills.field.status', '状态'),
          enum: ['DRAFT', 'PUBLISHED', 'ARCHIVED'],
          enumNames: [
            t('ai.agents.status.DRAFT', '草稿'),
            t('ai.agents.status.PUBLISHED', '已发布'),
            t('ai.agents.status.ARCHIVED', '已归档'),
          ],
        },
        triggerHintsText: {type: 'string', title: t('ai.skills.field.triggerHints', '触发提示词（逗号分隔）')},
        boundToolCodes: {
          type: 'array',
          title: t('ai.skills.field.boundToolCodes', '绑定工具'),
          uniqueItems: true,
          items: {
            type: 'string',
            enum: tools.map(tool => tool.code),
            enumNames: tools.map(tool => `${tool.name} (${tool.code})`),
          },
        },
        tagsText: {type: 'string', title: t('ai.skills.field.tags', '标签（逗号分隔）')},
        enabled: {type: 'boolean', title: t('ai.skills.field.enabled', '启用状态')},
        instructionsMarkdown: {type: 'string', title: t('ai.skills.field.instructionsMarkdown', '技能指令 SOP (Markdown)')},
      },
    }),
    [editing, t, tools],
  );

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={960}
      locked={saving}
      title={editing ? t('ai.skills.drawer.editTitle', '编辑技能设计') : t('ai.skills.drawer.createTitle', '可视化设计技能')}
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
      <Space orientation="vertical" size={14} style={{width: '100%'}}>
        <SForm
          ref={formRef}
          schema={schema}
          uiSchema={SKILL_UI_SCHEMA}
          formData={formData}
          hideSubmit
          i18nNamespaces={['ai-agent', 'common']}
          onChange={e => onChange((e.formData ?? formData) as SkillFormValues)}
          onSubmit={e => onSubmit((e.formData ?? formData) as SkillFormValues)}
        />
        <Collapse
          size="small"
          items={[
            {
              key: 'mdPreview',
              label: t('ai.skills.button.previewMd', '实时预览标准 SKILL.md'),
              children: (
                <Input.TextArea
                  readOnly
                  rows={10}
                  style={{fontFamily: 'monospace', fontSize: 12}}
                  value={buildLiveSkillMarkdown(formData)}
                />
              ),
            },
          ]}
        />
      </Space>
    </ResourceDrawer>
  );
}

const SAMPLE_SKILL_MD = `---
name: 费用报销合规检查
code: expense-compliance-check
description: 依据公司现行财务报销制度检查费用明细是否符合标准
category: CONTENT
version: 1.0.0
triggers:
  - 报销标准
  - 差旅合规
tools:
  - content_search_policies
  - app_query_records
tags:
  - finance
  - compliance
---

# 费用报销合规检查 SOP

1. 调用 \`content_search_policies\` 检索现行有效的差旅与费用报销规章制度。
2. 对照制度标准逐项核对金额、住宿与交通档次。
3. 明确列出合规项、超标项及引用制度编号。
`;

export function SkillImportDrawer({
  open,
  onImported,
  onClose,
}: {
  open: boolean;
  onImported: () => Promise<void>;
  onClose: () => void;
}) {
  const {t} = useI18n();
  const [markdown, setMarkdown] = useState(SAMPLE_SKILL_MD);
  const [overwrite, setOverwrite] = useState(true);
  const [importing, setImporting] = useState(false);
  const [errorText, setErrorText] = useState('');

  const handleImport = async () => {
    if (!markdown.trim()) return;
    setImporting(true);
    setErrorText('');
    try {
      await importSkillMarkdown(markdown, overwrite);
      await onImported();
      onClose();
    } catch (err) {
      setErrorText(err instanceof Error ? err.message : t('ai.agent.error.skillMarkdownInvalid', 'SKILL.md 格式无效'));
    } finally {
      setImporting(false);
    }
  };

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={640}
      locked={importing}
      title={t('ai.skills.drawer.importTitle', '导入标准 SKILL.md')}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'cancel', sort: 0, text: t('cancel', '取消'), disabled: importing, onClick: onClose},
            {
              key: 'import',
              sort: 1,
              type: 'primary',
              icon: 'UploadOutlined',
              loading: importing,
              disabled: !markdown.trim(),
              text: t('ai.skills.import.confirm', '导入技能'),
              onClick: () => void handleImport(),
            },
          ]}
        />
      }
    >
      <Space orientation="vertical" size={12} style={{width: '100%'}}>
        <Typography.Text type="secondary">
          {t('ai.skills.import.uploadHint', '选择本地 .md 文件或直接粘贴标准 SKILL.md 内容（YAML Frontmatter + Markdown SOP）')}
        </Typography.Text>
        <Upload
          accept=".md,.markdown,text/markdown,text/plain"
          showUploadList={false}
          beforeUpload={file => {
            void file.text().then(text => setMarkdown(text));
            return false;
          }}
        >
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'pickFile',
                sort: 0,
                icon: 'FileMarkdownOutlined',
                text: t('ai.skills.button.importMd', '选择 SKILL.md 文件'),
                onClick: () => undefined,
              },
            ]}
          />
        </Upload>
        <Checkbox checked={overwrite} onChange={e => setOverwrite(e.target.checked)}>
          {t('ai.skills.import.overwrite', '如存在同编码技能则覆盖更新')}
        </Checkbox>
        {errorText && <Alert type="error" showIcon title={errorText} />}
        <Input.TextArea
          rows={18}
          style={{fontFamily: 'monospace', fontSize: 12}}
          value={markdown}
          onChange={e => setMarkdown(e.target.value)}
        />
      </Space>
    </ResourceDrawer>
  );
}
