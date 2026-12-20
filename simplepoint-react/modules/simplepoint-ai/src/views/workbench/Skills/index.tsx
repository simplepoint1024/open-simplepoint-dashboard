import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {App as AntdApp, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  AI_WORKBENCH_URLS,
  createSkill,
  deleteSkill,
  exportSkillMarkdown,
  fetchAuthorizedTools,
  fetchSkillCapabilities,
  updateSkill,
  type AiWorkbenchCapabilitiesView,
  type SkillView,
  type ToolView,
} from '@/api/agent';
import {
  SkillDesignerDrawer,
  SkillImportDrawer,
  defaultSkillForm,
  toSkillForm,
  toSkillSaveCommand,
  type SkillFormValues,
} from './SkillDrawers';
import {agentStatusLabel, skillCategoryLabel} from '../agentLabels';

const STATUS_TONES: Record<string, StatusTone> = {
  PUBLISHED: 'success',
  DRAFT: 'warning',
  ARCHIVED: 'neutral',
};

function SkillsSession() {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {
    void ensure(['ai-agent', 'ai-common', 'common']);
  }, [ensure, locale]);
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();
  const [caps, setCaps] = useState<AiWorkbenchCapabilitiesView | null>(null);
  const [tools, setTools] = useState<ToolView[]>([]);
  const [designerOpen, setDesignerOpen] = useState(false);
  const [importOpen, setImportOpen] = useState(false);
  const [editing, setEditing] = useState<SkillView | null>(null);
  const [formData, setFormData] = useState<SkillFormValues>(defaultSkillForm);
  const [saving, setSaving] = useState(false);
  const [deleteTarget, setDeleteTarget] = useState<SkillView | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const list = useRemoteList<SkillView>(AI_WORKBENCH_URLS.skills, pageSelected);

  useEffect(() => {
    void fetchSkillCapabilities()
      .then(setCaps)
      .catch(() => undefined);
    void fetchAuthorizedTools()
      .then(res => setTools(Array.isArray(res) ? res : []))
      .catch(() => undefined);
  }, []);

  const openCreate = useCallback(() => {
    setEditing(null);
    setFormData(defaultSkillForm());
    setDesignerOpen(true);
  }, []);

  const openEdit = useCallback((row: SkillView) => {
    setEditing(row);
    setFormData(toSkillForm(row));
    setDesignerOpen(true);
  }, []);

  const handleSave = useCallback(
    async (values: SkillFormValues) => {
      setSaving(true);
      try {
        const cmd = toSkillSaveCommand(values);
        if (editing) {
          await updateSkill(editing.id, cmd);
        } else {
          await createSkill(cmd);
        }
        message.success(t('ai.skills.message.saved', '技能已保存'));
        setDesignerOpen(false);
        await list.refresh();
      } finally {
        setSaving(false);
      }
    },
    [editing, list, message, t],
  );

  const handleExport = useCallback(
    async (row: SkillView) => {
      const exported = await exportSkillMarkdown(row.code);
      const blob = new Blob([exported.markdown], {type: 'text/markdown;charset=utf-8'});
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = exported.fileName || `${row.code}.SKILL.md`;
      document.body.appendChild(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
      message.success(t('ai.skills.message.exported', 'SKILL.md 已导出'));
    },
    [message, t],
  );

  const handleDelete = useCallback(async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await deleteSkill(deleteTarget.id);
      message.success(t('ai.skills.message.deleted', '技能已删除'));
      setDeleteTarget(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : t('error.operationFailed', '删除失败'));
    } finally {
      setDeleting(false);
    }
  }, [deleteTarget, list, message, t]);

  const columns = useMemo<ColumnsType<SkillView>>(
    () => [
      {title: t('ai.skills.field.code', '技能编码'), dataIndex: 'code', key: 'code', width: 200, ellipsis: true},
      {title: t('ai.skills.field.name', '技能名称'), dataIndex: 'name', key: 'name', width: 180, ellipsis: true},
      {
        title: t('ai.skills.field.category', '业务分类'),
        dataIndex: 'category',
        key: 'category',
        width: 110,
        render: (val: string) => <Tag color="geekblue">{skillCategoryLabel(t, val)}</Tag>,
      },
      {title: t('ai.skills.field.version', '版本'), dataIndex: 'skillVersion', key: 'skillVersion', width: 90},
      {
        title: t('ai.skills.field.status', '状态'),
        dataIndex: 'status',
        key: 'status',
        width: 100,
        render: (val: string) => <StatusTag tone={STATUS_TONES[val] ?? 'neutral'} label={agentStatusLabel(t, val)} />,
      },
      {
        title: t('ai.skills.field.enabled', '启用状态'),
        dataIndex: 'enabled',
        key: 'enabled',
        width: 90,
        render: (val: boolean) => (
          <StatusTag tone={val ? 'success' : 'neutral'} label={val ? t('ai.common.enabled', '启用') : t('ai.common.disabled', '停用')} />
        ),
      },
      {
        title: t('ai.skills.field.createdAt', '创建时间'),
        dataIndex: 'createdAt',
        key: 'createdAt',
        width: 170,
        render: (val: string) => formatDateTime(val),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 240,
        fixed: 'right',
        render: (_: unknown, row: SkillView) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'export',
                sort: 0,
                icon: 'DownloadOutlined',
                text: t('ai.skills.button.exportMd', '导出 SKILL.md'),
                onClick: () => void handleExport(row),
              },
              ...(caps?.canEdit
                ? [
                    {
                      key: 'edit',
                      sort: 1,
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
                      sort: 2,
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
    [caps, handleExport, openEdit, t],
  );

  return (
    <>
      <DataTable<SkillView>
        {...list.tableProps}
        storageKey="ai-workbench-skills"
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
                  text: t('ai.skills.button.create', '设计新技能'),
                  onClick: openCreate,
                },
                {
                  key: 'importMd',
                  sort: 1,
                  icon: 'UploadOutlined',
                  text: t('ai.skills.button.importMd', '导入 SKILL.md'),
                  onClick: () => setImportOpen(true),
                },
              ]}
            />
          ) : null
        }
      />

      <SkillDesignerDrawer
        open={pageSelected && designerOpen}
        editing={editing}
        formData={formData}
        tools={tools}
        saving={saving}
        onChange={setFormData}
        onSubmit={values => void handleSave(values)}
        onClose={() => setDesignerOpen(false)}
      />

      <SkillImportDrawer
        open={pageSelected && importOpen}
        onImported={async () => {
          message.success(t('ai.skills.message.imported', 'SKILL.md 已导入成功'));
          await list.refresh();
        }}
        onClose={() => setImportOpen(false)}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleteTarget)}
        pending={deleting}
        error={deleteError}
        title={t('table.button.delete', '删除技能')}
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

export default function AiSkillsPage() {
  const scope = useQueryScope();
  return <SkillsSession key={JSON.stringify(scope)} />;
}
