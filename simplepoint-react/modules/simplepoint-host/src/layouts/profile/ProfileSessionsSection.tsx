import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {
  DesktopOutlined,
  GlobalOutlined,
  MobileOutlined,
} from '@simplepoint/shared/types/icon';
import DataTable from '@simplepoint/components/DataTable';
import TableActions from '@simplepoint/components/Table/Actions';
import {Alert, App, Space, Tag, Typography} from 'antd';
import type {ColumnsType} from 'antd/es/table';
import React, {useCallback, useMemo, useState} from 'react';
import {useI18n} from '@/layouts/i18n/useI18n';
import {
  type OnlineDeviceSession,
  revokeOnlineSession,
  revokeOtherOnlineSessions,
  useOnlineSessions,
} from '@/fetches/accountSecurity';

const formatTime = (value?: string | null) => (value ? formatDateTime(value) : '-');

function renderClientIcon(clientType: string) {
  const upper = (clientType || '').toUpperCase();
  if (upper === 'ANDROID' || upper === 'IOS') {
    return <MobileOutlined/>;
  }
  if (upper === 'WEB') {
    return <DesktopOutlined/>;
  }
  return <GlobalOutlined/>;
}

export const ProfileSessionsSection: React.FC = () => {
  const {t} = useI18n();
  const {message, modal} = App.useApp();
  const query = useOnlineSessions(true);
  const [busyKey, setBusyKey] = useState<string | null>(null);

  const clientTypeLabel = useCallback((clientType: string) => {
    switch ((clientType || '').toUpperCase()) {
      case 'ANDROID':
        return 'Android';
      case 'IOS':
        return 'iOS';
      case 'WEB':
        return t('profile.sessions.clientWeb', 'Web 浏览器');
      default:
        return t('profile.sessions.clientOther', '客户端');
    }
  }, [t]);

  const handleRevokeOne = useCallback((record: OnlineDeviceSession) => {
    modal.confirm({
      title: record.current
        ? t('profile.sessions.revokeCurrentTitle', '确认下线当前设备？')
        : t('profile.sessions.revokeOneTitle', '确认强制下线该设备？'),
      content: record.current
        ? t('profile.sessions.revokeCurrentDesc', '下线当前设备后，当前浏览器将立即退出登录。')
        : t('profile.sessions.revokeOneDesc', '下线后「{device}」将立即失效，需要重新登录验证。', {
          device: record.deviceName || clientTypeLabel(record.clientType),
        }),
      okText: t('profile.sessions.revokeAction', '强制下线'),
      okType: 'danger',
      cancelText: t('action.cancel', '取消'),
      onOk: async () => {
        setBusyKey(record.id);
        try {
          await revokeOnlineSession(record.id);
          message.success(t('profile.sessions.revokedSuccess', '设备已强制下线'));
          if (record.current) {
            window.location.reload();
            return;
          }
          await query.refetch();
        } catch (error) {
          message.error(resolveApiErrorMessage(error, t('profile.sessions.revokeFailed', '设备下线失败，请重试')));
        } finally {
          setBusyKey(null);
        }
      },
    });
  }, [clientTypeLabel, message, modal, query, t]);

  const handleRevokeOthers = useCallback(() => {
    modal.confirm({
      title: t('profile.sessions.revokeOthersTitle', '确认下线其他全部设备？'),
      content: t('profile.sessions.revokeOthersDesc', '除当前正在使用的会话外，其余所有 Web 端与移动端登录都将立即失效。'),
      okText: t('profile.sessions.revokeOthersAction', '下线其他全部设备'),
      okType: 'danger',
      cancelText: t('action.cancel', '取消'),
      onOk: async () => {
        setBusyKey('__others__');
        try {
          const result = await revokeOtherOnlineSessions();
          message.success(t('profile.sessions.revokedOthersSuccess', '已下线 {count} 台其他设备', {
            count: result?.revokedCount ?? 0,
          }));
          await query.refetch();
        } catch (error) {
          message.error(resolveApiErrorMessage(error, t('profile.sessions.revokeFailed', '设备下线失败，请重试')));
        } finally {
          setBusyKey(null);
        }
      },
    });
  }, [message, modal, query, t]);

  const sessions = query.data ?? [];
  const otherCount = useMemo(() => sessions.filter(item => !item.current).length, [sessions]);

  const columns = useMemo<ColumnsType<OnlineDeviceSession>>(() => [
    {
      key: 'device',
      title: t('profile.sessions.device', '设备 / 客户端'),
      width: 240,
      render: (_value, record) => (
        <Space size={8} wrap>
          {renderClientIcon(record.clientType)}
          <span>
            <strong>{record.deviceName || clientTypeLabel(record.clientType)}</strong>
            {record.appVersion ? ` v${record.appVersion}` : ''}
          </span>
          {record.current && (
            <Tag color="success">{t('profile.sessions.currentBadge', '当前设备')}</Tag>
          )}
        </Space>
      ),
    },
    {
      key: 'clientType',
      dataIndex: 'clientType',
      title: t('profile.sessions.type', '端类型'),
      width: 110,
      render: (_value, record) => (
        <Tag color={record.clientType === 'WEB' ? 'blue' : 'purple'}>
          {clientTypeLabel(record.clientType)}
        </Tag>
      ),
    },
    {
      key: 'ipAddress',
      dataIndex: 'ipAddress',
      title: t('profile.sessions.ip', '登录 IP'),
      width: 140,
      render: (value?: string | null) => value || '-',
    },
    {
      key: 'lastActiveAt',
      dataIndex: 'lastActiveAt',
      title: t('profile.sessions.lastActive', '最近活跃'),
      width: 170,
      render: (value?: string | null) => formatTime(value),
    },
    {
      key: 'createdAt',
      dataIndex: 'createdAt',
      title: t('profile.sessions.loginTime', '首次登录'),
      width: 170,
      render: (value?: string | null) => formatTime(value),
    },
    {
      key: 'actions',
      title: t('table.actions', '操作'),
      width: 120,
      fixed: 'right',
      render: (_value, record) => (
        <TableActions
          appearance="row"
          selectedKeys={[record.id]}
          selectedRows={[record]}
          buttons={[
            {
              key: 'revoke',
              sort: 0,
              icon: 'LogoutOutlined',
              danger: true,
              text: t('profile.sessions.revokeAction', '强制下线'),
              loading: busyKey === record.id,
              disabled: !!busyKey && busyKey !== record.id,
              onClick: () => handleRevokeOne(record),
            },
          ]}
        />
      ),
    },
  ], [busyKey, clientTypeLabel, handleRevokeOne, t]);

  return (
    <div className="profile-content-group">
      <div className="profile-group-heading">
        <div>
          <h3>{t('profile.sessions.title', '在线设备与会话管理')}</h3>
          <Typography.Text type="secondary">
            {t('profile.sessions.description', '查看当前账号在 PC Web 与移动端的全部在线登录状态，可随时移除并立即强制下线可疑或闲置设备。')}
          </Typography.Text>
        </div>
      </div>

      {query.isError && (
        <Alert
          type="error"
          showIcon
          style={{marginBottom: 12}}
          title={t('profile.sessions.loadFailed', '在线设备列表加载失败')}
          action={(
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retry',
                  sort: 0,
                  size: 'small',
                  icon: 'ReloadOutlined',
                  text: t('action.refresh', '刷新'),
                  onClick: () => { void query.refetch(); },
                },
              ]}
            />
          )}
        />
      )}

      <DataTable<OnlineDeviceSession>
        storageKey="profile.online-sessions.v1"
        rowKey="id"
        defaultOrder="provided"
        settings={false}
        cards={false}
        loading={query.isLoading || query.isFetching}
        dataSource={sessions}
        columns={columns}
        pagination={false}
        scroll={{x: 920, y: 320}}
        refresh={() => { void query.refetch(); }}
        toolbarExtra={(
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'revokeOthers',
                sort: 0,
                icon: 'DisconnectOutlined',
                danger: true,
                text: t('profile.sessions.revokeOthersAction', '下线其他全部设备'),
                loading: busyKey === '__others__',
                disabled: otherCount === 0 || !!busyKey,
                onClick: handleRevokeOthers,
              },
            ]}
          />
        )}
      />
    </div>
  );
};
