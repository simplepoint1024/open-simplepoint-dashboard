import DataTable from '@simplepoint/components/DataTable';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {get, post, useData} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {DEFAULT_TABLE_PAGE_SIZE} from '@simplepoint/shared/types/pagination';
import {Alert, App, Segmented, Space, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import {useMemo, useRef, useState} from 'react';

type AdminMobileDevice = {
  id: string;
  userId: string;
  deviceId: string;
  platform: string;
  pushChannel: string;
  tokenPreview: string;
  appVersion?: string | null;
  osVersion?: string | null;
  locale?: string | null;
  active: boolean;
  lastSeenAt?: string | null;
};

type MobilePushOutboxItem = {
  id: string;
  userId: string;
  tenantId?: string | null;
  source: string;
  priority: string;
  sanitizedTitle: string;
  routePath?: string | null;
  status: 'PENDING' | 'RETRY' | 'SENT' | 'DEAD';
  attempts: number;
  nextAttemptAt?: string | null;
  sentAt?: string | null;
  lastError?: string | null;
  createdAt?: string | null;
};

type MobilePushPage<T> = {
  content: T[];
  totalElements: number;
  page: number;
  size: number;
};

export default function MobilePushPanel({baseUrl, active}: {baseUrl: string; active: boolean}) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const [subView, setSubView] = useState<'outbox' | 'devices'>('outbox');
  const [statusFilter, setStatusFilter] = useState<'ALL' | 'PENDING' | 'RETRY' | 'DEAD' | 'SENT'>('ALL');
  const [page, setPage] = useState(0);
  const [size, setSize] = useState(DEFAULT_TABLE_PAGE_SIZE);
  const [busy, setBusy] = useState(false);
  const busyRef = useRef(false);

  const mobileBase = `${baseUrl}/mobile`;

  const outboxQuery = useData(
    [mobileBase, 'outbox', statusFilter, page, size],
    ({signal}) =>
      get<MobilePushPage<MobilePushOutboxItem>>(
        `${mobileBase}/outbox`,
        {
          ...(statusFilter === 'ALL' ? {} : {status: statusFilter}),
          page,
          size,
        },
        {signal},
      ),
    {enabled: active && subView === 'outbox', retry: false},
  );

  const devicesQuery = useData(
    [mobileBase, 'devices', page, size],
    ({signal}) => get<MobilePushPage<AdminMobileDevice>>(`${mobileBase}/devices`, {page, size}, {signal}),
    {enabled: active && subView === 'devices', retry: false},
  );

  const handleRetryOutbox = async (row: MobilePushOutboxItem) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    try {
      await post(`${mobileBase}/outbox/${encodeURIComponent(row.id)}/retry`, {});
      message.success(t('notifications.mobile.retrySuccess', '已重新加入推送发送队列'));
      void outboxQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('notifications.mobile.retryFailed', '推送重试失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const handleDeactivateDevice = async (row: AdminMobileDevice) => {
    if (busyRef.current) return;
    busyRef.current = true;
    setBusy(true);
    try {
      await post(`${mobileBase}/devices/${encodeURIComponent(row.id)}/deactivate`, {});
      message.success(t('notifications.mobile.deactivateSuccess', '已停用该移动推送设备'));
      void devicesQuery.refetch();
    } catch (reason) {
      message.error(resolveApiErrorMessage(reason, t('notifications.mobile.deactivateFailed', '停用设备失败')));
    } finally {
      busyRef.current = false;
      setBusy(false);
    }
  };

  const outboxColumns = useMemo<ColumnsType<MobilePushOutboxItem>>(() => [
    {title: t('notifications.mobile.outbox.title', '推送标题'), dataIndex: 'sanitizedTitle', width: 220, ellipsis: true},
    {title: t('notifications.mobile.outbox.source', '来源'), dataIndex: 'source', width: 110},
    {title: t('notifications.mobile.outbox.userId', '目标用户'), dataIndex: 'userId', width: 180, ellipsis: true},
    {
      title: t('notifications.mobile.outbox.status', '投递状态'),
      dataIndex: 'status',
      width: 110,
      render: (v: MobilePushOutboxItem['status']) => (
        <StatusTag
          label={v}
          tone={v === 'SENT' ? 'success' : v === 'DEAD' ? 'error' : v === 'RETRY' ? 'warning' : 'processing'}
        />
      ),
    },
    {title: t('notifications.mobile.outbox.attempts', '尝试次数'), dataIndex: 'attempts', width: 95},
    {title: t('notifications.mobile.outbox.lastError', '最近错误'), dataIndex: 'lastError', width: 220, ellipsis: true, render: v => v || '—'},
    {
      title: t('notifications.mobile.outbox.createdAt', '创建时间'),
      dataIndex: 'createdAt',
      width: 175,
      render: (v?: string | null) => (v ? formatDateTime(v, locale) : '—'),
    },
    {
      title: t('notifications.mobile.actions', '操作'),
      key: 'actions',
      width: 110,
      fixed: 'right',
      render: (_, row) =>
        row.status !== 'SENT' ? (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonDisabled={() => busy}
            buttons={[{key: 'retry', sort: 1, icon: 'ReloadOutlined', text: t('notifications.mobile.action.retry', '重试'), type: 'link'}]}
            onButtonEvents={{retry: () => void handleRetryOutbox(row)}}
          />
        ) : (
          <Typography.Text type="secondary">—</Typography.Text>
        ),
    },
  ], [busy, locale, t]);

  const deviceColumns = useMemo<ColumnsType<AdminMobileDevice>>(() => [
    {title: t('notifications.mobile.device.userId', '用户 ID'), dataIndex: 'userId', width: 190, ellipsis: true},
    {title: t('notifications.mobile.device.deviceId', '设备标识'), dataIndex: 'deviceId', width: 180, ellipsis: true},
    {title: t('notifications.mobile.device.platform', '平台'), dataIndex: 'platform', width: 95},
    {title: t('notifications.mobile.device.channel', '推送通道'), dataIndex: 'pushChannel', width: 105},
    {title: t('notifications.mobile.device.token', '令牌预览'), dataIndex: 'tokenPreview', width: 140},
    {title: t('notifications.mobile.device.appVersion', '应用版本'), dataIndex: 'appVersion', width: 105, render: v => v || '—'},
    {
      title: t('notifications.mobile.device.active', '状态'),
      dataIndex: 'active',
      width: 95,
      render: (v: boolean) => (
        <StatusTag
          label={v ? t('notifications.mobile.device.statusActive', '在线') : t('notifications.mobile.device.statusInactive', '已停用')}
          tone={v ? 'success' : 'neutral'}
        />
      ),
    },
    {
      title: t('notifications.mobile.device.lastSeenAt', '最近心跳'),
      dataIndex: 'lastSeenAt',
      width: 175,
      render: (v?: string | null) => (v ? formatDateTime(v, locale) : '—'),
    },
    {
      title: t('notifications.mobile.actions', '操作'),
      key: 'actions',
      width: 110,
      fixed: 'right',
      render: (_, row) =>
        row.active ? (
          <TableActions
            appearance="row"
            selectedKeys={[row.id]}
            selectedRows={[row]}
            isButtonDisabled={() => busy}
            buttons={[{key: 'deactivate', sort: 1, icon: 'StopOutlined', text: t('notifications.mobile.action.deactivate', '停用'), type: 'link', danger: true}]}
            onButtonEvents={{deactivate: () => void handleDeactivateDevice(row)}}
          />
        ) : (
          <Typography.Text type="secondary">—</Typography.Text>
        ),
    },
  ], [busy, locale, t]);

  const activeError = subView === 'outbox' ? outboxQuery.error : devicesQuery.error;

  return (
    <div style={{height: '100%', minHeight: 0, display: 'flex', flexDirection: 'column', gap: 12}}>
      <Space wrap style={{justifyContent: 'space-between', width: '100%'}}>
        <Space wrap>
          <Segmented
            value={subView}
            onChange={v => {
              setSubView(v as 'outbox' | 'devices');
              setPage(0);
            }}
            options={[
              {value: 'outbox', label: t('notifications.mobile.tab.outbox', '推送出箱队列')},
              {value: 'devices', label: t('notifications.mobile.tab.devices', '已注册移动设备')},
            ]}
          />
          {subView === 'outbox' && (
            <Segmented
              value={statusFilter}
              onChange={v => {
                setStatusFilter(v as typeof statusFilter);
                setPage(0);
              }}
              options={[
                {value: 'ALL', label: t('notifications.mobile.filter.all', '全部')},
                {value: 'PENDING', label: 'PENDING'},
                {value: 'RETRY', label: 'RETRY'},
                {value: 'DEAD', label: 'DEAD'},
                {value: 'SENT', label: 'SENT'},
              ]}
            />
          )}
        </Space>
        <TableActions
          appearance="toolbar"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refresh',
              sort: 1,
              icon: 'ReloadOutlined',
              text: t('notifications.mobile.action.refresh', '刷新'),
              loading: subView === 'outbox' ? outboxQuery.isFetching : devicesQuery.isFetching,
            },
          ]}
          onButtonEvents={{
            refresh: () => void (subView === 'outbox' ? outboxQuery.refetch() : devicesQuery.refetch()),
          }}
        />
      </Space>
      {activeError && (
        <Alert type="error" showIcon title={resolveApiErrorMessage(activeError, t('notifications.mobile.loadFailed', '加载移动推送运维数据失败'))} />
      )}
      <div style={{flex: 1, minHeight: 0}}>
        {subView === 'outbox' ? (
          <DataTable<MobilePushOutboxItem>
            rowKey="id"
            fitContainer
            storageKey="system.notifications.mobile.outbox"
            columns={outboxColumns}
            dataSource={outboxQuery.data?.content ?? []}
            loading={outboxQuery.isFetching}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: outboxQuery.data?.totalElements ?? 0,
              showSizeChanger: true,
              onChange: (p, s) => {
                setPage(p - 1);
                setSize(s);
              },
            }}
            scroll={{x: 1180}}
          />
        ) : (
          <DataTable<AdminMobileDevice>
            rowKey="id"
            fitContainer
            storageKey="system.notifications.mobile.devices"
            columns={deviceColumns}
            dataSource={devicesQuery.data?.content ?? []}
            loading={devicesQuery.isFetching}
            pagination={{
              current: page + 1,
              pageSize: size,
              total: devicesQuery.data?.totalElements ?? 0,
              showSizeChanger: true,
              onChange: (p, s) => {
                setPage(p - 1);
                setSize(s);
              },
            }}
            scroll={{x: 1180}}
          />
        )}
      </div>
    </div>
  );
}
