import DataTable from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {Alert, Spin} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {PLUGIN_PLATFORM_AUDITS_PAGE_URL, usePluginCapabilities, type PluginLifecycleAuditView} from '@/api/plugins';
import {buildPluginAuditColumns} from '../components/pluginShared';
import AuditDetailDrawer from './components/AuditDetailDrawer';

const OPERATION_OWNER = 'common/plugins/PluginAudits';
const I18N_NAMESPACES = ['plugins', 'table', 'common'];

function PluginAuditsWorkspace() {
  const {t, locale, ensure} = useI18n();
  const operation = useOperationScope(OPERATION_OWNER);
  const [inspectRecord, setInspectRecord] = useState<PluginLifecycleAuditView | null>(null);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const capabilitiesQuery = usePluginCapabilities(operation.selected);
  const canViewAudits = !capabilitiesQuery.isError && capabilitiesQuery.data?.canViewAudits === true;
  const auditsList = useRemoteList<PluginLifecycleAuditView>(
    PLUGIN_PLATFORM_AUDITS_PAGE_URL,
    operation.selected && canViewAudits,
  );

  const hasActiveOverlay = Boolean(inspectRecord);
  usePageRetention(!hasActiveOverlay, hasActiveOverlay);

  const columns = useMemo(
    () =>
      buildPluginAuditColumns({
        locale,
        t,
        includePluginColumn: true,
        includeOperatorIdColumn: true,
        onInspect: (row) => setInspectRecord(row),
      }),
    [locale, t],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        display: 'flex',
        flexDirection: 'column',
        gap: 12,
        padding: 12,
        boxSizing: 'border-box',
        overflow: 'hidden',
      }}
    >
      {capabilitiesQuery.isError ? (
        <Alert
          type="error"
          showIcon
          style={{flexShrink: 0}}
          title={t('plugins.capabilities.loadFailed', '加载插件治理权限能力失败')}
          description={resolveApiErrorMessage(capabilitiesQuery.error)}
          action={
            <TableActions
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'retryCapabilities',
                  sort: 1,
                  text: t('action.retry', '重试'),
                  loading: capabilitiesQuery.isFetching,
                  onClick: () => {
                    void capabilitiesQuery.refetch();
                  },
                },
              ]}
            />
          }
        />
      ) : capabilitiesQuery.isPending ? (
        <div style={{flex: 1, minHeight: 0, display: 'flex', alignItems: 'center', justifyContent: 'center'}}>
          <Spin />
        </div>
      ) : !canViewAudits ? (
        <Alert
          type="warning"
          showIcon
          style={{flexShrink: 0}}
          title={t('plugins.audits.noAccess', '当前账号缺少平台级插件审计查看权限')}
        />
      ) : (
        <>
          {auditsList.error ? (
            <Alert
              type="error"
              showIcon
              style={{flexShrink: 0}}
              title={t('plugins.audits.loadFailed', '加载插件生命周期审计日志失败')}
              description={resolveApiErrorMessage(auditsList.error)}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retryAudits',
                      sort: 1,
                      text: t('action.retry', '重试'),
                      onClick: auditsList.retry,
                    },
                  ]}
                />
              }
            />
          ) : null}

          <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
            <DataTable<PluginLifecycleAuditView>
              {...auditsList.tableProps}
              fitContainer
              rowKey="id"
              storageKey="platform.plugin-audits"
              selectable={false}
              defaultOrder="provided"
              columns={auditsList.columns(columns)}
              refresh={() => {
                void auditsList.refresh();
              }}
              onRow={(record) => ({
                onDoubleClick: () => setInspectRecord(record),
              })}
            />
          </div>
        </>
      )}

      <AuditDetailDrawer record={inspectRecord} onClose={() => setInspectRecord(null)} />
    </div>
  );
}

export default function PluginAuditsPage() {
  return <PluginAuditsWorkspace key={JSON.stringify(useQueryScope())} />;
}
