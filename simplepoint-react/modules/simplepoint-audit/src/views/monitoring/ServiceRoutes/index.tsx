import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {usePageActive, usePageSelected} from '@simplepoint/shared/page/hooks';
import {Alert, App as AntApp, Tag} from 'antd';
import {useMemo, useRef, useState} from 'react';
import {INFRA_BASE, refreshServiceRouteCache, type ServiceRouteRow} from '@/api/infra';
import {useInfraPageContext} from '../infraShared';
import '../infra.css';

const LAYER_COLORS: Record<string, string> = {
  RPC: 'geekblue',
  HTTP: 'cyan',
  GATEWAY: 'purple',
};

export default function ServiceRoutesPage() {
  const {scopeKey} = useInfraPageContext();
  return <ScopedServiceRoutesPage key={scopeKey} />;
}

function ScopedServiceRoutesPage() {
  const {t, capabilities} = useInfraPageContext();
  const {message} = AntApp.useApp();
  const active = usePageActive();
  const selected = usePageSelected();
  const list = useRemoteList<ServiceRouteRow>(`${INFRA_BASE}/routes`, active);

  const formRef = useRef<SFormHandle>(null);
  const [refreshOpen, setRefreshOpen] = useState(false);
  const [reasonData, setReasonData] = useState<{reason?: string}>({});
  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState('');

  const columns = useMemo<ColumnsType<ServiceRouteRow>>(
    () =>
      list.columns([
        {
          title: t('infra.route.layer', '路由层级'),
          dataIndex: 'layer',
          key: 'layer',
          width: 110,
          render: (val: string) => <Tag color={LAYER_COLORS[val] ?? 'default'}>{val}</Tag>,
        },
        {title: t('infra.route.serviceId', '所属服务'), dataIndex: 'serviceId', key: 'serviceId', width: 170},
        {title: t('infra.route.routeKey', '路由键 / 路径'), dataIndex: 'routeKey', key: 'routeKey', width: 240},
        {title: t('infra.route.target', '目标处理器 / 上游'), dataIndex: 'target', key: 'target', width: 220},
        {title: t('infra.route.method', '方法 / 协议'), dataIndex: 'method', key: 'method', width: 110},
        {title: t('infra.route.source', '路由来源'), dataIndex: 'source', key: 'source', width: 140},
        {
          title: t('infra.route.overrideActive', '显式覆写'),
          dataIndex: 'overrideActive',
          key: 'overrideActive',
          width: 100,
          render: (val: boolean) => (
            <StatusTag tone={val ? 'warning' : 'neutral'} label={val ? t('infra.common.yes', '是') : t('infra.common.no', '否')} />
          ),
        },
        {title: t('infra.route.totalCalls', '累计调用'), dataIndex: 'totalCalls', key: 'totalCalls', width: 100},
        {
          title: t('infra.route.failedCalls', '失败次数'),
          dataIndex: 'failedCalls',
          key: 'failedCalls',
          width: 100,
          render: (val: number) => (val > 0 ? <StatusTag tone="error" label={String(val)} /> : '0'),
        },
        {title: t('infra.route.avgLatencyMs', '平均耗时 (ms)'), dataIndex: 'avgLatencyMs', key: 'avgLatencyMs', width: 120},
      ]),
    [list, t],
  );

  const handleRefreshSubmit = async (values: Record<string, unknown>) => {
    const reason = String(values.reason ?? '').trim();
    if (!reason) return;
    setSubmitting(true);
    setSubmitError('');
    try {
      await refreshServiceRouteCache(reason);
      message.success(t('infra.route.cacheRefreshed', '路由发现缓存已刷新'));
      setRefreshOpen(false);
      setReasonData({});
      await list.refresh();
    } catch (err) {
      setSubmitError(resolveApiErrorMessage(err, t('infra.common.loadFailed', '操作失败')));
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="infra-bounded-page">
      {list.error && (
        <Alert
          type="error"
          showIcon
          title={resolveApiErrorMessage(list.error, t('infra.common.loadFailed', '加载失败'))}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[{key: 'retry', sort: 1, text: t('table.retry', '重试'), onClick: list.retry}]}
            />
          }
        />
      )}
      <div className="infra-table-fill">
        <DataTable<ServiceRouteRow>
          {...list.tableProps}
          fitContainer
          rowKey={(row) => `${row.layer}|${row.serviceId}|${row.routeKey}|${row.method ?? ''}`}
          defaultOrder="provided"
          selectable={false}
          columns={columns}
          scroll={{x: 'max-content'}}
          toolbarExtra={
            capabilities.canRefreshRoutes ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'refreshCache',
                    sort: 1,
                    type: 'primary',
                    icon: 'SyncOutlined',
                    text: t('infra.route.action.refreshCache', '刷新路由缓存'),
                    disabled: !selected || submitting,
                    onClick: () => {
                      setSubmitError('');
                      setReasonData({});
                      setRefreshOpen(true);
                    },
                  },
                ]}
              />
            ) : undefined
          }
        />
      </div>

      <ResourceDrawer
        open={refreshOpen}
        placement="right"
        defaultWidth={520}
        minWidth={380}
        locked={submitting}
        title={t('infra.route.drawer.refreshCache', '受审计刷新服务路由缓存')}
        onClose={() => setRefreshOpen(false)}
        footer={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'cancel',
                sort: 1,
                text: t('infra.common.cancel', '取消'),
                disabled: submitting,
                onClick: () => setRefreshOpen(false),
              },
              {
                key: 'submit',
                sort: 2,
                type: 'primary',
                text: t('infra.common.submit', '确认提交'),
                loading: submitting,
                onClick: () => formRef.current?.submit(),
              },
            ]}
          />
        }
      >
        {submitError && <Alert type="error" showIcon title={submitError} style={{marginBottom: 12}} />}
        <SForm
          ref={formRef}
          hideSubmit
          disabled={submitting}
          formData={reasonData}
          onChange={({formData}) => setReasonData(formData as {reason?: string})}
          onSubmit={({formData}) => {
            void handleRefreshSubmit(formData as Record<string, unknown>);
          }}
          schema={{
            type: 'object',
            required: ['reason'],
            properties: {
              reason: {
                type: 'string',
                minLength: 2,
                title: t('infra.common.reason', '操作原因'),
                description: t('infra.common.reasonPlaceholder', '请填写本次运维操作的原因说明（将写入审计日志）'),
              },
            },
          }}
        />
      </ResourceDrawer>
    </div>
  );
}
