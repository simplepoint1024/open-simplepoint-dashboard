import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App, Modal, Tag, Typography} from 'antd';
import {useCallback, useEffect, useState} from 'react';
import DataTable, {type ColumnsType} from '../DataTable';
import ResourceDrawer from '../ResourceDrawer';
import TableActions from '../Table/Actions';
import {fetchPortalRevisions, rollbackPortalRevision} from './api';
import type {PortalDefinitionView, PortalRevisionView} from './types';

export interface PortalRevisionDrawerProps {
  open: boolean;
  portalId?: string | null;
  portalName?: string;
  t: (key: string, fallback?: string) => string;
  onClose: () => void;
  onRolledBack?: (updated: PortalDefinitionView) => void;
}

/** Shared immutable publish history & one-click rollback drawer for Portal Designer & Management. */
export default function PortalRevisionDrawer({
  open,
  portalId,
  portalName,
  t,
  onClose,
  onRolledBack,
}: PortalRevisionDrawerProps) {
  const {message} = App.useApp();
  const selected = usePageSelected();
  const [revisions, setRevisions] = useState<PortalRevisionView[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [confirmTarget, setConfirmTarget] = useState<{rev: PortalRevisionView; publish: boolean} | null>(null);
  const [working, setWorking] = useState(false);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (!portalId || !open) return;
      setLoading(true);
      setError(null);
      try {
        const list = await fetchPortalRevisions(portalId, signal);
        if (!signal?.aborted) setRevisions(Array.isArray(list) ? list : []);
      } catch (err) {
        if (!signal?.aborted) {
          setError(err instanceof Error ? err.message : t('portal.revisions.loadFailed', '历史版本加载失败'));
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [portalId, open, t],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load]);

  const executeRollback = async () => {
    if (!portalId || !confirmTarget || working) return;
    setWorking(true);
    try {
      const updated = await rollbackPortalRevision(
        portalId,
        confirmTarget.rev.id,
        confirmTarget.publish,
      );
      message.success(
        confirmTarget.publish
          ? t('portal.revisions.rollbackPublished', '已回滚并发布为新版本')
          : t('portal.revisions.rollbackDraft', '已将历史快照恢复至当前草稿'),
      );
      setConfirmTarget(null);
      onRolledBack?.(updated);
      void load();
    } catch (err) {
      message.error(err instanceof Error ? err.message : t('portal.revisions.rollbackFailed', '回滚失败'));
    } finally {
      setWorking(false);
    }
  };

  const columns: ColumnsType<PortalRevisionView> = [
    {
      key: 'revisionNumber',
      dataIndex: 'revisionNumber',
      title: t('portal.revisions.version', '版本号'),
      width: 90,
      render: (v: number) => <Tag color="blue">v{v}</Tag>,
    },
    {
      key: 'summary',
      dataIndex: 'summary',
      title: t('portal.revisions.summary', '变更说明'),
      ellipsis: true,
      render: (s?: string | null) => s || '—',
    },
    {
      key: 'widgetCount',
      dataIndex: 'widgetCount',
      title: t('portal.manage.col.widgets', '区块数'),
      width: 84,
      render: (n: number) => <Tag>{n}</Tag>,
    },
    {
      key: 'priority',
      dataIndex: 'priority',
      title: t('portal.manage.col.priority', '优先级'),
      width: 84,
    },
    {
      key: 'createdAt',
      dataIndex: 'createdAt',
      title: t('portal.revisions.publishedAt', '发布时间'),
      width: 170,
      render: (val?: string | null) =>
        val ? formatTemporal(val, {kind: 'datetime'}) : '—',
    },
    {
      key: 'actions',
      title: t('table.actions', '操作'),
      fixed: 'right',
      width: 210,
      render: (_: unknown, row: PortalRevisionView) => (
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'restoreDraft',
              sort: 0,
              icon: 'HistoryOutlined',
              text: t('portal.revisions.restoreDraft', '恢复草稿'),
              disabled: working,
              onClick: () => setConfirmTarget({rev: row, publish: false}),
            },
            {
              key: 'rollbackPublish',
              sort: 1,
              icon: 'RollbackOutlined',
              text: t('portal.revisions.rollbackAndPublish', '回滚发布'),
              disabled: working,
              onClick: () => setConfirmTarget({rev: row, publish: true}),
            },
          ]}
        />
      ),
    },
  ];

  return (
    <ResourceDrawer
      open={open}
      placement="right"
      defaultWidth={860}
      locked={working}
      title={`${portalName || t('portal.revisions.title', '门户')} · ${t('portal.revisions.title', '历史发布版本')}`}
      onClose={() => !working && onClose()}
    >
      {error && (
        <Alert type="error" showIcon title={error} style={{marginBottom: 12, flexShrink: 0}} />
      )}
      <Typography.Paragraph type="secondary" style={{marginBottom: 12, flexShrink: 0}}>
        {t(
          'portal.revisions.hint',
          '每次发布都会自动保留不可变快照，可一键恢复到草稿继续微调，或直接回滚并发布生效。',
        )}
      </Typography.Paragraph>
      <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
        <DataTable<PortalRevisionView>
          rowKey="id"
          size="small"
          loading={loading}
          columns={columns}
          dataSource={revisions}
          settings={false}
          pagination={false}
          selectable={false}
          fitContainer
          scroll={{x: 780}}
          defaultOrder="provided"
        />
      </div>
      <Modal
        open={Boolean(confirmTarget) && selected}
        title={
          confirmTarget?.publish
            ? t('portal.revisions.confirmPublishTitle', '确认回滚并立即发布')
            : t('portal.revisions.confirmDraftTitle', '确认恢复历史快照至草稿')
        }
        closable={!working}
        keyboard={!working}
        mask={{closable: false}}
        onCancel={() => !working && setConfirmTarget(null)}
        destroyOnHidden
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancelRollback',
                sort: 1,
                text: t('cancel', '取消'),
                disabled: working,
                onClick: () => setConfirmTarget(null),
              },
              {
                key: 'confirmRollback',
                sort: 2,
                type: 'primary',
                icon: confirmTarget?.publish ? 'RollbackOutlined' : 'HistoryOutlined',
                text: t('action.confirm', '确认'),
                loading: working,
                onClick: () => void executeRollback(),
              },
            ]}
          />
        }
      >
        <Typography.Paragraph>
          {confirmTarget?.publish
            ? `将门户布局、受众与生效窗口回滚至 v${confirmTarget.rev.revisionNumber} 并生成新发布版本立即生效？`
            : `将 v${confirmTarget?.rev.revisionNumber} 的布局与配置恢复到当前草稿（不影响当前线上已发布版本）？`}
        </Typography.Paragraph>
      </Modal>
    </ResourceDrawer>
  );
}
