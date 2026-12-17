import DataTable from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import PluginExtensionDesigner from '@simplepoint/components/PluginExtensionDesigner/Lazy';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {scopedQueryKey} from '@simplepoint/shared/api/queryScope';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {useQueryClient} from '@tanstack/react-query';
import {Alert, Spin, theme} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';
import {
  PLUGIN_PLATFORM_CATALOG_PAGE_URL,
  pluginsApi,
  usePluginCapabilities,
  type PluginCatalogView,
} from '@/api/plugins';
import {resolveStudioDrawerWidth} from '../components/pluginShared';
import {buildCatalogColumns} from './components/columns';
import GovernanceModals from './components/GovernanceModals';
import PluginDetailDrawer from './components/PluginDetailDrawer';
import RegisterRemoteDrawer from './components/RegisterRemoteDrawer';
import {defaultRemoteFormValues} from './components/schemas';
import UpgradePluginDrawer from './components/UpgradePluginDrawer';
import UploadPackageDrawer from './components/UploadPackageDrawer';
import {useGovernanceActions} from './components/useGovernanceActions';

const OPERATION_OWNER = 'common/plugins/PluginGovernance';
const I18N_NAMESPACES = ['plugins', 'table', 'common'];

function PluginGovernanceWorkspace() {
  const {t, locale, ensure} = useI18n();
  const {token} = theme.useToken();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const queryScope = useQueryScope();
  const operation = useOperationScope(OPERATION_OWNER);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const capabilitiesQuery = usePluginCapabilities(operation.selected);
  const canViewPlatform = !capabilitiesQuery.isError && capabilitiesQuery.data?.canViewPlatform === true;
  const canManagePlatform = !capabilitiesQuery.isError && capabilitiesQuery.data?.canManagePlatform === true;
  const canViewAudits = !capabilitiesQuery.isError && capabilitiesQuery.data?.canViewAudits === true;

  const catalogList = useRemoteList<PluginCatalogView>(
    PLUGIN_PLATFORM_CATALOG_PAGE_URL,
    operation.selected && canViewPlatform,
  );

  // Register Tier 3 Low-Code Pack Visual Designer Drawer
  const [lowCodeDrawerOpen, setLowCodeDrawerOpen] = useState(false);
  const [lowCodeBusy, setLowCodeBusy] = useState(false);

  // Detail Drawer
  const [detailPluginId, setDetailPluginId] = useState<string | null>(null);
  const [detailTab, setDetailTab] = useState('extensions');

  const detailQuery = useOwnedData<PluginCatalogView>(
    ['plugins', 'platform', 'detail', detailPluginId],
    ({signal}) => pluginsApi.getPlatformCatalogDetail(detailPluginId!, signal),
    {enabled: Boolean(detailPluginId) && canViewPlatform, retry: false},
  );

  const refreshCatalog = useCallback(async () => {
    await catalogList.refresh();
    if (detailPluginId) {
      await queryClient.invalidateQueries({
        queryKey: scopedQueryKey(queryScope, ['plugins', 'platform', 'detail', detailPluginId]),
      });
    }
  }, [catalogList, detailPluginId, queryClient, queryScope]);

  const actions = useGovernanceActions({
    operation,
    canManagePlatform,
    refreshCatalog,
  });

  const hasActiveOverlay =
    actions.uploadOpen ||
    actions.remoteDrawerOpen ||
    lowCodeDrawerOpen ||
    Boolean(detailPluginId) ||
    Boolean(actions.upgradeTarget) ||
    Boolean(actions.disableTarget) ||
    Boolean(actions.uninstallTarget) ||
    Boolean(actions.healthTarget);

  const busy =
    operation.busy ||
    actions.uploading ||
    actions.remoteSaving ||
    lowCodeBusy ||
    actions.upgradeSaving ||
    actions.disableBusy ||
    actions.uninstallBusy ||
    actions.syncingBuiltIn ||
    Boolean(actions.togglingPluginId);

  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const catalogColumns = useMemo(
    () =>
      buildCatalogColumns({
        t,
        locale,
        token,
        busy,
        togglingPluginId: actions.togglingPluginId,
        canManagePlatform,
        onDetail: (pluginId) => {
          setDetailTab('extensions');
          setDetailPluginId(pluginId);
        },
        onEnable: (row) => {
          void actions.handleEnablePlugin(row);
        },
        onDisable: (row) => {
          actions.setDisableTarget(row);
          actions.setDisableReason('');
        },
        onHealth: (row) => {
          void actions.handleHealthCheck(row);
        },
        onUninstall: (row) => {
          void actions.openUninstallPreflight(row);
        },
      }),
    [actions, busy, canManagePlatform, locale, t, token],
  );

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    const buttons: TableButtonProps[] = [];
    if (canManagePlatform) {
      buttons.push(
        {
          key: 'upload',
          sort: 1,
          type: 'primary',
          icon: 'CloudUploadOutlined',
          text: t('plugins.governance.action.upload', '上传插件包 (.sppkg)'),
          disabled: busy,
          onClick: () => {
            actions.setUploadResult(null);
            actions.setUploadError(null);
            actions.setUploadOpen(true);
          },
        },
        {
          key: 'registerRemote',
          sort: 2,
          icon: 'ApiOutlined',
          text: t('plugins.governance.action.registerRemote', '注册远程插件 (Tier 2)'),
          disabled: busy,
          onClick: () => {
            actions.setRemoteFormData(defaultRemoteFormValues());
            actions.setRemoteDrawerOpen(true);
          },
        },
        {
          key: 'registerLowCode',
          sort: 3,
          icon: 'CodeOutlined',
          text: t('plugins.governance.action.registerLowCode', '可视化低代码扩展包设计器 (Tier 3)'),
          disabled: busy,
          onClick: () => setLowCodeDrawerOpen(true),
        },
        {
          key: 'syncBuiltIn',
          sort: 4,
          icon: 'SyncOutlined',
          text: t('plugins.governance.action.syncBuiltIn', '同步内置插件'),
          loading: actions.syncingBuiltIn,
          disabled: busy && !actions.syncingBuiltIn,
          onClick: () => {
            void actions.handleSyncBuiltIn();
          },
        },
      );
    }
    if (canViewAudits) {
      buttons.push({
        key: 'audits',
        sort: 5,
        icon: 'AuditOutlined',
        text: t('plugins.governance.action.audits', '生命周期审计'),
        disabled: busy,
        onClick: () => {
          void navigate('/plugins/audits');
        },
      });
    }
    return buttons;
  }, [actions, busy, canManagePlatform, canViewAudits, navigate, t]);

  const activeDetail =
    detailQuery.data ?? catalogList.page.content.find((item) => item.pluginId === detailPluginId) ?? null;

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
      ) : !canViewPlatform ? (
        <Alert
          type="warning"
          showIcon
          style={{flexShrink: 0}}
          title={t('plugins.governance.noAccess', '当前账号缺少平台级插件治理查看权限')}
        />
      ) : (
        <>
          {catalogList.error ? (
            <Alert
              type="error"
              showIcon
              style={{flexShrink: 0}}
              title={t('plugins.governance.loadFailed', '加载平台插件目录失败')}
              description={resolveApiErrorMessage(catalogList.error, '请检查权限或稍后重试')}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retryCatalog',
                      sort: 1,
                      text: t('action.retry', '重试'),
                      onClick: catalogList.retry,
                    },
                  ]}
                />
              }
            />
          ) : null}

          <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
            <DataTable<PluginCatalogView>
              {...catalogList.tableProps}
              fitContainer
              rowKey="pluginId"
              storageKey="platform.plugin-governance"
              selectable={false}
              defaultOrder="provided"
              columns={catalogList.columns(catalogColumns)}
              refresh={() => {
                if (!busy) void refreshCatalog();
              }}
              toolbarExtra={
                toolbarButtons.length > 0 ? (
                  <TableActions selectedKeys={[]} selectedRows={[]} buttons={toolbarButtons} />
                ) : undefined
              }
            />
          </div>
        </>
      )}

      <UploadPackageDrawer
        open={actions.uploadOpen && canManagePlatform}
        uploading={actions.uploading}
        uploadResult={actions.uploadResult}
        uploadError={actions.uploadError}
        togglingPluginId={actions.togglingPluginId}
        canManagePlatform={canManagePlatform}
        onClose={() => {
          if (!actions.uploading) actions.setUploadOpen(false);
        }}
        onUploadFile={(file) => {
          void actions.handleUploadPackage(file);
        }}
        onEnableUploaded={(plugin) => {
          void actions.handleEnablePlugin(plugin);
        }}
        onViewUploadedDetail={(pluginId) => {
          actions.setUploadOpen(false);
          setDetailTab('extensions');
          setDetailPluginId(pluginId);
        }}
      />

      <RegisterRemoteDrawer
        open={actions.remoteDrawerOpen && canManagePlatform}
        saving={actions.remoteSaving}
        formData={actions.remoteFormData}
        onFormDataChange={actions.setRemoteFormData}
        onClose={() => {
          if (!actions.remoteSaving) actions.setRemoteDrawerOpen(false);
        }}
        onSubmit={(values) => {
          void actions.handleRegisterRemote(values);
        }}
      />

      <ResourceDrawer
        rootClassName="plugin-register-lowcode-drawer"
        placement="right"
        defaultWidth={resolveStudioDrawerWidth()}
        bodyPadding={0}
        open={lowCodeDrawerOpen && canManagePlatform}
        locked={lowCodeBusy}
        title={t('plugins.governance.lowCodeDrawerTitle', '可视化低代码扩展包设计器 (Tier 3)')}
        onClose={() => {
          if (!lowCodeBusy) setLowCodeDrawerOpen(false);
        }}
      >
        {lowCodeDrawerOpen && canManagePlatform ? (
          <PluginExtensionDesigner
            scope="platform"
            onBusyChange={setLowCodeBusy}
            onCancel={() => setLowCodeDrawerOpen(false)}
            onPublished={() => {
              setLowCodeDrawerOpen(false);
              void refreshCatalog();
            }}
          />
        ) : null}
      </ResourceDrawer>

      <PluginDetailDrawer
        pluginId={detailPluginId}
        detail={activeDetail}
        loading={detailQuery.isFetching}
        busy={busy}
        canManagePlatform={canManagePlatform}
        activeTab={detailTab}
        onTabChange={setDetailTab}
        onClose={() => setDetailPluginId(null)}
        onUpgrade={actions.openUpgradeDrawer}
      />

      <UpgradePluginDrawer
        target={canManagePlatform ? actions.upgradeTarget : null}
        saving={actions.upgradeSaving}
        formData={actions.upgradeFormData}
        onFormDataChange={actions.setUpgradeFormData}
        onClose={() => {
          if (!actions.upgradeSaving) actions.setUpgradeTarget(null);
        }}
        onSubmit={(values) => {
          void actions.handleUpgradeSubmit(values);
        }}
      />

      <GovernanceModals
        disableTarget={canManagePlatform ? actions.disableTarget : null}
        disableReason={actions.disableReason}
        disableBusy={actions.disableBusy}
        onDisableReasonChange={actions.setDisableReason}
        onCancelDisable={() => actions.setDisableTarget(null)}
        onConfirmDisable={() => {
          void actions.handleConfirmDisable();
        }}
        uninstallTarget={canManagePlatform ? actions.uninstallTarget : null}
        preflightLoading={actions.preflightLoading}
        preflightResult={actions.preflightResult}
        preflightError={actions.preflightError}
        uninstallReason={actions.uninstallReason}
        uninstallBusy={actions.uninstallBusy}
        onUninstallReasonChange={actions.setUninstallReason}
        onCancelUninstall={() => {
          actions.setUninstallTarget(null);
          actions.setPreflightResult(null);
          actions.setPreflightError(null);
        }}
        onDisableFromPreflight={() => {
          void actions.handleDisableFromPreflight();
        }}
        onConfirmUninstall={() => {
          void actions.handleConfirmUninstall();
        }}
        healthTarget={actions.healthTarget}
        healthLoading={actions.healthLoading}
        healthResult={actions.healthResult}
        healthError={actions.healthError}
        onRecheckHealth={(plugin) => {
          void actions.handleHealthCheck(plugin);
        }}
        onCloseHealth={() => {
          actions.setHealthTarget(null);
          actions.setHealthResult(null);
          actions.setHealthError(null);
        }}
      />
    </div>
  );
}

export default function PluginGovernancePage() {
  return <PluginGovernanceWorkspace key={JSON.stringify(useQueryScope())} />;
}
