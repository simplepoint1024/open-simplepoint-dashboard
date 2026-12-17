import SimpleTable from '@simplepoint/components/SimpleTable';
import StatusTag, {type StatusTone} from '@simplepoint/components/StatusTag';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {post} from '@simplepoint/shared/api/methods';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {useSchema} from '@simplepoint/shared/hooks/useSchema';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, App, Modal, Typography} from 'antd';
import {type Key, useCallback, useMemo, useRef, useState} from 'react';

const BASE_URL = '/common/system/notifications/mobile/outbox/page';
const ACTION_BASE_URL = '/common/system/notifications/mobile/outbox';
const TABLE_NAME = 'mobile-push-outbox';
const I18N_NAMESPACES = ['notifications', 'table', 'common'];

type MobilePushOutboxRow = {
  id: string;
  userId?: string | null;
  tenantId?: string | null;
  source?: string | null;
  priority?: string | null;
  sanitizedTitle?: string | null;
  routePath?: string | null;
  status?: string | null;
  attempts?: number | null;
  nextAttemptAt?: string | null;
  sentAt?: string | null;
  lastError?: string | null;
  createdAt?: string | null;
};

function usableId(row: unknown): row is MobilePushOutboxRow {
  const id = (row as MobilePushOutboxRow | undefined)?.id;
  return typeof id === 'string' && id.trim().length > 0 && !/^\*+$/.test(id.trim());
}

function canRetryOutbox(row: unknown): row is MobilePushOutboxRow {
  if (!usableId(row)) return false;
  return row.status === 'FAILED' || row.status === 'RETRY' || row.status === 'DEAD';
}

function outboxStatusTone(status?: string | null): StatusTone {
  switch (status) {
    case 'SENT':
      return 'success';
    case 'DEAD':
    case 'FAILED':
      return 'error';
    case 'RETRY':
      return 'warning';
    case 'PENDING':
      return 'processing';
    default:
      return 'neutral';
  }
}

function priorityTone(priority?: string | null): StatusTone {
  switch (priority) {
    case 'URGENT':
      return 'error';
    case 'HIGH':
      return 'warning';
    case 'NORMAL':
      return 'processing';
    case 'LOW':
      return 'neutral';
    default:
      return 'neutral';
  }
}

function MobilePushOutboxView() {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const scope = useQueryScope();
  const client = useQueryClient();
  const operation = useOperationScope(BASE_URL);
  const {
    selected: pageSelected,
    busy: operationBusy,
    isSelected,
    isBusy,
    begin: beginOperation,
    finish: finishOperation,
    current: isCurrentOperation,
  } = operation;
  const permissions = useSchema(BASE_URL, {staleTime: 30_000, retry: false});

  const [pending, setPending] = useState<MobilePushOutboxRow>();
  const pendingRef = useRef<MobilePushOutboxRow | undefined>(undefined);
  const [error, setError] = useState<string>();
  const [rootLocked, setRootLocked] = useState(false);
  const rootLockRef = useRef(false);

  const blocked = Boolean(pending) || operationBusy || rootLocked;
  usePageRetention(!blocked, blocked);

  const rootInteraction = useCallback((locked: boolean) => {
    rootLockRef.current = locked;
    setRootLocked(locked);
  }, []);

  const reset = useCallback(() => {
    pendingRef.current = undefined;
    setPending(undefined);
    setError(undefined);
  }, []);

  const close = useCallback(() => {
    if (!isCurrentOperation() || !isSelected() || isBusy()) return;
    reset();
  }, [isBusy, isCurrentOperation, isSelected, reset]);

  const openRetry = useCallback(
    (_keys: Key[], rows: MobilePushOutboxRow[]) => {
      if (
        !isCurrentOperation() ||
        !isSelected() ||
        isBusy() ||
        rootLockRef.current ||
        pendingRef.current ||
        permissions.error ||
        !permissions.data?.buttons.some(button => button.key === 'retry') ||
        rows.length !== 1 ||
        !canRetryOutbox(rows[0])
      ) {
        return;
      }
      const captured = structuredClone(rows[0]);
      pendingRef.current = captured;
      setPending(captured);
      setError(undefined);
    },
    [isBusy, isCurrentOperation, isSelected, permissions.data, permissions.error],
  );

  const confirmRetry = useCallback(async () => {
    const captured = pendingRef.current;
    if (
      !captured ||
      permissions.error ||
      !permissions.data?.buttons.some(button => button.key === 'retry') ||
      !canRetryOutbox(captured)
    ) {
      return;
    }
    const request = beginOperation();
    if (!request) return;
    setError(undefined);
    try {
      await post<MobilePushOutboxRow>(
        `${ACTION_BASE_URL}/${encodeURIComponent(captured.id)}/retry`,
        {},
        {signal: request.signal, notifyOnError: false},
      );
      if (!isCurrentOperation(request.signal) || pendingRef.current !== captured) return;
      reset();
      if (isSelected()) {
        void message.success(t('notifications.mobile.retrySuccess', '已重新加入推送发送队列'));
      }
      void client.invalidateQueries({queryKey: scopedQueryKey(scope, [BASE_URL, TABLE_NAME])});
    } catch (reason) {
      if (isCurrentOperation(request.signal)) {
        setError(resolveApiErrorMessage(reason, t('notifications.mobile.retryFailed', '推送重试失败')));
      }
    } finally {
      finishOperation(request);
    }
  }, [
    beginOperation,
    client,
    finishOperation,
    isCurrentOperation,
    isSelected,
    message,
    permissions.data,
    permissions.error,
    reset,
    scope,
    t,
  ]);

  const customButtonEvents = useMemo<
    Record<string, (selectedRowKeys: Key[], selectedRows: MobilePushOutboxRow[], props: TableButtonProps) => void>
  >(
    () => ({
      retry: openRetry,
    }),
    [openRetry],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _selectedRowKeys: Key[], selectedRows: MobilePushOutboxRow[]) => {
      if (
        !pageSelected ||
        pending ||
        pendingRef.current ||
        operationBusy ||
        isBusy() ||
        rootLocked ||
        rootLockRef.current ||
        permissions.error ||
        !permissions.data
      ) {
        return true;
      }
      if (selectedRows.length === 0) return false;
      if (button.key === 'retry') {
        return selectedRows.some(row => !canRetryOutbox(row));
      }
      return false;
    },
    [isBusy, operationBusy, pageSelected, pending, permissions.data, permissions.error, rootLocked],
  );

  const priorityLabel = useCallback(
    (priority?: string | null) => {
      switch (priority) {
        case 'LOW':
          return t('notifications.priority.LOW', '低');
        case 'NORMAL':
          return t('notifications.priority.NORMAL', '普通');
        case 'HIGH':
          return t('notifications.priority.HIGH', '高');
        case 'URGENT':
          return t('notifications.priority.URGENT', '紧急');
        default:
          return priority || '—';
      }
    },
    [t],
  );

  const columnOverrides = useMemo(
    () => ({
      sanitizedTitle: {width: 240, ellipsis: true},
      status: {
        width: 120,
        render: (value?: string | null) => <StatusTag label={value || '—'} tone={outboxStatusTone(value)} />,
      },
      priority: {
        width: 110,
        render: (value?: string | null) => <StatusTag label={priorityLabel(value)} tone={priorityTone(value)} />,
      },
      source: {width: 120, ellipsis: true},
      userId: {width: 190, ellipsis: true},
      tenantId: {
        width: 180,
        ellipsis: true,
        render: (value?: string | null) => value || '—',
      },
      routePath: {
        width: 200,
        ellipsis: true,
        render: (value?: string | null) =>
          value ? <Typography.Text ellipsis={{tooltip: value}}>{value}</Typography.Text> : '—',
      },
      attempts: {width: 100},
      nextAttemptAt: {
        width: 180,
        render: (value?: string | null) => formatTemporal(value, {locale}),
      },
      sentAt: {
        width: 180,
        render: (value?: string | null) => formatTemporal(value, {locale}),
      },
      lastError: {
        width: 240,
        ellipsis: true,
        render: (value?: string | null) =>
          value ? <Typography.Text ellipsis={{tooltip: value}}>{value}</Typography.Text> : '—',
      },
      createdAt: {
        width: 180,
        render: (value?: string | null) => formatTemporal(value, {locale}),
      },
    }),
    [locale, priorityLabel],
  );

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column'}}>
      {permissions.error ? (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 12}}
          title={t('table.schemaLoadFail', '页面结构加载失败，请稍后重试。')}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  text: t('table.retry', '重试'),
                  disabled: !pageSelected,
                  onClick: () => {
                    void permissions.refetch();
                  },
                },
              ]}
            />
          }
        />
      ) : null}
      <div style={{flex: 1, minHeight: 0}}>
        <SimpleTable<MobilePushOutboxRow>
          baseUrl={BASE_URL}
          name={TABLE_NAME}
          i18nNamespaces={I18N_NAMESPACES}
          rowActions
          schemaStaleTime={30_000}
          allowTabEviction={!pending && !operationBusy}
          onInteractionLockChange={rootInteraction}
          onReadAccessDenied={reset}
          rowSelection={{
            isRowSelectable: () => !pendingRef.current && !isBusy() && !rootLockRef.current,
          }}
          customButtonEvents={customButtonEvents}
          isButtonDisabled={isButtonDisabled}
          columnOverrides={columnOverrides}
        />
      </div>
      {pending && pageSelected ? (
        <Modal
          open
          destroyOnHidden
          mask={{closable: false}}
          closable={!operationBusy}
          keyboard={!operationBusy}
          title={t('notifications.mobile.action.retry', '重试')}
          onCancel={close}
          footer={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'cancel',
                  sort: 0,
                  text: t('cancel', '取消'),
                  disabled: operationBusy,
                  onClick: close,
                },
                {
                  key: 'confirm',
                  sort: 1,
                  type: 'primary',
                  text: t('notifications.mobile.action.retry', '重试'),
                  loading: operationBusy,
                  disabled:
                    Boolean(permissions.error) || !permissions.data?.buttons.some(button => button.key === 'retry'),
                  onClick: () => {
                    void confirmRetry();
                  },
                },
              ]}
            />
          }
        >
          <Typography.Paragraph style={{marginBottom: 8}}>
            {`${t('notifications.mobile.outbox.title', '推送标题')}: ${pending.sanitizedTitle || '—'}`}
          </Typography.Paragraph>
          <Typography.Paragraph type="secondary" style={{marginBottom: error ? 12 : 0}}>
            {`${t('notifications.mobile.outbox.userId', '目标用户')}: ${pending.userId || '—'}`}
          </Typography.Paragraph>
          {error ? <Alert type="error" showIcon title={error} /> : null}
        </Modal>
      ) : null}
    </div>
  );
}

export default function MobilePushOutboxPage() {
  return <MobilePushOutboxView key={JSON.stringify(useQueryScope())} />;
}
