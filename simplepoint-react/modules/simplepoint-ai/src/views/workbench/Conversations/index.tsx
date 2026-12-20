import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TableActions from '@simplepoint/components/Table/Actions';
import DeleteConfirmation from '@simplepoint/components/Table/DeleteConfirmation';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {App as AntdApp, Tag} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {AI_WORKBENCH_URLS, deleteAuditConversation, type ConversationSummaryView} from '@/api/agent';
import {ConversationAuditDrawer} from './ConversationAuditDrawer';
import {thinkingEffortLabel} from '../agentLabels';

function ConversationsSession() {
  const {t, ensure, locale} = useI18n();
  useEffect(() => {
    void ensure(['ai-agent', 'ai-common', 'common']);
  }, [ensure, locale]);
  const {message} = AntdApp.useApp();
  const pageSelected = usePageSelected();
  const [inspectId, setInspectId] = useState<string | null>(null);
  const [deleteTarget, setDeleteTarget] = useState<ConversationSummaryView | null>(null);
  const [deleting, setDeleting] = useState(false);
  const [deleteError, setDeleteError] = useState('');

  const list = useRemoteList<ConversationSummaryView>(AI_WORKBENCH_URLS.conversations, pageSelected);

  const handleDelete = useCallback(async () => {
    if (!deleteTarget) return;
    setDeleting(true);
    setDeleteError('');
    try {
      await deleteAuditConversation(deleteTarget.id);
      message.success(t('ai.copilot.deleted', '会话已删除'));
      setDeleteTarget(null);
      await list.refresh();
    } catch (err) {
      setDeleteError(err instanceof Error ? err.message : t('error.operationFailed', '删除失败'));
    } finally {
      setDeleting(false);
    }
  }, [deleteTarget, list, message, t]);

  const columns = useMemo<ColumnsType<ConversationSummaryView>>(
    () => [
      {title: t('ai.conversations.field.title', '会话标题'), dataIndex: 'title', key: 'title', width: 260, ellipsis: true},
      {title: t('ai.conversations.field.agentName', '智能体'), dataIndex: 'agentName', key: 'agentName', width: 150},
      {title: t('ai.conversations.field.userName', '发起用户'), dataIndex: 'userName', key: 'userName', width: 140},
      {
        title: t('ai.conversations.field.thinkingEffort', '思考强度'),
        dataIndex: 'thinkingEffort',
        key: 'thinkingEffort',
        width: 110,
        render: (val?: string | null) => (val ? <Tag color="purple">{thinkingEffortLabel(t, val)}</Tag> : '-'),
      },
      {title: t('ai.conversations.field.messageCount', '消息数'), dataIndex: 'messageCount', key: 'messageCount', width: 90},
      {title: t('ai.conversations.field.totalTokens', '消耗 Token'), dataIndex: 'totalTokens', key: 'totalTokens', width: 110},
      {
        title: t('ai.conversations.field.lastMessageAt', '最近活跃时间'),
        dataIndex: 'lastMessageAt',
        key: 'lastMessageAt',
        width: 170,
        render: (val: string) => formatDateTime(val),
      },
      {
        title: t('table.actions', '操作'),
        key: 'actions',
        width: 170,
        fixed: 'right',
        render: (_: unknown, row: ConversationSummaryView) => (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            buttons={[
              {
                key: 'inspect',
                sort: 0,
                icon: 'EyeOutlined',
                text: t('ai.conversations.button.inspect', '查看详情'),
                onClick: () => setInspectId(row.id),
              },
              {
                key: 'delete',
                sort: 1,
                icon: 'DeleteOutlined',
                danger: true,
                text: t('table.button.delete', '删除'),
                onClick: () => setDeleteTarget(row),
              },
            ]}
          />
        ),
      },
    ],
    [t],
  );

  return (
    <>
      <DataTable<ConversationSummaryView>
        {...list.tableProps}
        storageKey="ai-workbench-conversations"
        rowKey="id"
        selectable={false}
        defaultOrder="provided"
        fitContainer
        columns={list.columns(columns)}
        refresh={() => {
          void list.refresh();
        }}
      />

      <ConversationAuditDrawer
        open={pageSelected && Boolean(inspectId)}
        conversationId={inspectId}
        onClose={() => setInspectId(null)}
      />

      <DeleteConfirmation
        open={pageSelected && Boolean(deleteTarget)}
        pending={deleting}
        error={deleteError}
        title={t('table.button.delete', '删除会话')}
        onConfirm={() => void handleDelete()}
        onCancel={() => {
          setDeleteTarget(null);
          setDeleteError('');
        }}
      >
        {deleteTarget?.title ?? ''}
      </DeleteConfirmation>
    </>
  );
}

export default function AiConversationsPage() {
  const scope = useQueryScope();
  return <ConversationsSession key={JSON.stringify(scope)} />;
}
