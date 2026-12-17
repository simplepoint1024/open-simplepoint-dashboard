import SimpleTable from '@simplepoint/components/SimpleTable';
import StatusTag from '@simplepoint/components/StatusTag';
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

const BASE_URL = '/common/system/notifications/mobile/devices/page';
const ACTION_BASE_URL = '/common/system/notifications/mobile/devices';
const TABLE_NAME = 'mobile-push-devices';
const I18N_NAMESPACES = ['notifications', 'table', 'common'];

type AdminMobileDeviceRow = {
  id: string;
  userId?: string | null;
  deviceId?: string | null;
  platform?: string | null;
  pushChannel?: string | null;
  tokenPreview?: string | null;
  appVersion?: string | null;
  osVersion?: string | null;
  locale?: string | null;
  active?: boolean | null;
  lastSeenAt?: string | null;
  createdAt?: string | null;
};

function usableId(row: unknown): row is AdminMobileDeviceRow {
  const id = (row as AdminMobileDeviceRow | undefined)?.id;
  return typeof id === 'string' && id.trim().length > 0 && !/^\*+$/.test(id.trim());
}

function canDeactivateDevice(row: unknown): row is AdminMobileDeviceRow {
  return usableId(row) && row.active === true;
}

function MobilePushDevicesView() {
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

  const [pending, setPending] = useState<AdminMobileDeviceRow>();
  const pendingRef = useRef<AdminMobileDeviceRow | undefined>(undefined);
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

  const openDeactivate = useCallback(
    (_keys: Key[], rows: AdminMobileDeviceRow[]) => {
      if (
        !isCurrentOperation() ||
        !isSelected() ||
        isBusy() ||
        rootLockRef.current ||
        pendingRef.current ||
        permissions.error ||
        !permissions.data?.buttons.some(button => button.key === 'deactivate') ||
        rows.length !== 1 ||
        !canDeactivateDevice(rows[0])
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

  const confirmDeactivate = useCallback(async () => {
    const captured = pendingRef.current;
    if (
      !captured ||
      permissions.error ||
      !permissions.data?.buttons.some(button => button.key === 'deactivate') ||
      !canDeactivateDevice(captured)
    ) {
      return;
    }
    const request = beginOperation();
    if (!request) return;
    setError(undefined);
    try {
      await post<AdminMobileDeviceRow>(
        `${ACTION_BASE_URL}/${encodeURIComponent(captured.id)}/deactivate`,
        {},
        {signal: request.signal, notifyOnError: false},
      );
      if (!isCurrentOperation(request.signal) || pendingRef.current !== captured) return;
      reset();
      if (isSelected()) {
        void message.success(t('notifications.mobile.deactivateSuccess', '已停用该移动推送设备'));
      }
      void client.invalidateQueries({queryKey: scopedQueryKey(scope, [BASE_URL, TABLE_NAME])});
    } catch (reason) {
      if (isCurrentOperation(request.signal)) {
        setError(resolveApiErrorMessage(reason, t('notifications.mobile.deactivateFailed', '停用设备失败')));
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
    Record<string, (selectedRowKeys: Key[], selectedRows: AdminMobileDeviceRow[], props: TableButtonProps) => void>
  >(
    () => ({
      deactivate: openDeactivate,
    }),
    [openDeactivate],
  );

  const isButtonDisabled = useCallback(
    (button: TableButtonProps, _selectedRowKeys: Key[], selectedRows: AdminMobileDeviceRow[]) => {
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
      if (button.key === 'deactivate') {
        return selectedRows.some(row => !canDeactivateDevice(row));
      }
      return false;
    },
    [isBusy, operationBusy, pageSelected, pending, permissions.data, permissions.error, rootLocked],
  );

  const columnOverrides = useMemo(
    () => ({
      userId: {width: 190, ellipsis: true},
      deviceId: {width: 180, ellipsis: true},
      platform: {width: 100},
      pushChannel: {width: 115},
      tokenPreview: {
        width: 150,
        ellipsis: true,
        render: (value?: string | null) => (value ? <Typography.Text code>{value}</Typography.Text> : '—'),
      },
      appVersion: {
        width: 110,
        render: (value?: string | null) => value || '—',
      },
      osVersion: {
        width: 120,
        render: (value?: string | null) => value || '—',
      },
      locale: {
        width: 100,
        render: (value?: string | null) => value || '—',
      },
      active: {
        width: 100,
        render: (value?: boolean | null) =>
          value === true ? (
            <StatusTag label={t('notifications.mobile.device.statusActive', '在线')} tone="success" />
          ) : value === false ? (
            <StatusTag label={t('notifications.mobile.device.statusInactive', '已停用')} tone="neutral" />
          ) : (
            <StatusTag label="—" tone="neutral" />
          ),
      },
      lastSeenAt: {
        width: 180,
        render: (value?: string | null) => formatTemporal(value, {locale}),
      },
      createdAt: {
        width: 180,
        render: (value?: string | null) => formatTemporal(value, {locale}),
      },
    }),
    [locale, t],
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
        <SimpleTable<AdminMobileDeviceRow>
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
          title={t('notifications.mobile.action.deactivate', '停用')}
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
                  danger: true,
                  text: t('notifications.mobile.action.deactivate', '停用'),
                  loading: operationBusy,
                  disabled:
                    Boolean(permissions.error) ||
                    !permissions.data?.buttons.some(button => button.key === 'deactivate'),
                  onClick: () => {
                    void confirmDeactivate();
                  },
                },
              ]}
            />
          }
        >
          <Typography.Paragraph style={{marginBottom: 8}}>
            {`${t('notifications.mobile.device.deviceId', '设备标识')}: ${pending.deviceId || '—'}`}
          </Typography.Paragraph>
          <Typography.Paragraph type="secondary" style={{marginBottom: error ? 12 : 0}}>
            {`${t('notifications.mobile.device.userId', '用户 ID')}: ${pending.userId || '—'}`}
          </Typography.Paragraph>
          {error ? <Alert type="error" showIcon title={error} /> : null}
        </Modal>
      ) : null}
    </div>
  );
}

export default function MobilePushDevicesPage() {
  return <MobilePushDevicesView key={JSON.stringify(useQueryScope())} />;
}
