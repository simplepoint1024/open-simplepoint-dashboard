import DataTable from '@simplepoint/components/DataTable';
import {useRemoteList} from '@simplepoint/components/DataTable/useRemoteList';
import type {TableButtonProps} from '@simplepoint/components/Table';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention} from '@simplepoint/shared/page/hooks';
import {Alert, App, Empty, Spin, theme} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {
  PLUGIN_TENANT_CATALOG_PAGE_URL,
  dispatchPluginsChangedEvent,
  pluginsApi,
  resolvePluginText,
  usePluginCapabilities,
  type PluginPreflightResult,
  type TenantPluginActionRequest,
  type TenantPluginView,
} from '@/api/plugins';
import {TENANT_CARDS_CONFIG, buildTenantColumns, buildTenantPluginActions} from './components/columns';
import InstallPluginDrawer from './components/InstallPluginDrawer';
import TenantLifecycleModals from './components/TenantLifecycleModals';
import TenantLowCodeDrawer from './components/TenantLowCodeDrawer';
import TenantPluginDetailDrawer from './components/TenantPluginDetailDrawer';

const OPERATION_OWNER = 'common/plugins/PluginCenter';
const I18N_NAMESPACES = ['plugins', 'table', 'common'];

function PluginCenterWorkspace() {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const operation = useOperationScope(OPERATION_OWNER);

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const capabilitiesQuery = usePluginCapabilities(operation.selected);
  const canViewTenant = !capabilitiesQuery.isError && capabilitiesQuery.data?.canViewTenant === true;
  const canManageTenant = !capabilitiesQuery.isError && capabilitiesQuery.data?.canManageTenant === true;

  const tenantList = useRemoteList<TenantPluginView>(
    PLUGIN_TENANT_CATALOG_PAGE_URL,
    operation.selected && canViewTenant,
  );

  // Install & Config Drawer
  const [installTarget, setInstallTarget] = useState<TenantPluginView | null>(null);
  const [installBusy, setInstallBusy] = useState(false);

  // Suspend Confirmation Modal
  const [suspendTarget, setSuspendTarget] = useState<TenantPluginView | null>(null);
  const [suspendReason, setSuspendReason] = useState('');
  const [suspendBusy, setSuspendBusy] = useState(false);

  // Resume inline busy state
  const [resumingPluginId, setResumingPluginId] = useState<string | null>(null);

  // Safe Uninstall Preflight Modal
  const [uninstallTarget, setUninstallTarget] = useState<TenantPluginView | null>(null);
  const [preflightLoading, setPreflightLoading] = useState(false);
  const [preflightResult, setPreflightResult] = useState<PluginPreflightResult | null>(null);
  const [preflightError, setPreflightError] = useState<string | null>(null);
  const [uninstallReason, setUninstallReason] = useState('');
  const [uninstallBusy, setUninstallBusy] = useState(false);

  // Detail Drawer
  const [detailPluginId, setDetailPluginId] = useState<string | null>(null);

  // Tenant Tier 3 Low-Code Extension Pack Visual Designer Drawer
  const [lowCodeOpen, setLowCodeOpen] = useState(false);
  const [lowCodeBusy, setLowCodeBusy] = useState(false);

  const hasActiveOverlay =
    Boolean(installTarget) ||
    Boolean(suspendTarget) ||
    Boolean(uninstallTarget) ||
    Boolean(detailPluginId) ||
    lowCodeOpen;

  const busy =
    operation.busy || installBusy || suspendBusy || uninstallBusy || lowCodeBusy || Boolean(resumingPluginId);

  usePageRetention(!hasActiveOverlay && !busy, hasActiveOverlay || busy);

  const refreshCatalog = useCallback(async () => {
    await tenantList.refresh();
  }, [tenantList]);

  const detailPlugin = useMemo(
    () => (detailPluginId ? (tenantList.page.content.find((p) => p.pluginId === detailPluginId) ?? null) : null),
    [detailPluginId, tenantList.page.content],
  );

  const handleConfirmInstall = useCallback(
    async (payload: TenantPluginActionRequest) => {
      if (!canManageTenant || !installTarget) return;
      const target = installTarget;
      const req = operation.begin();
      if (!req) return;
      setInstallBusy(true);
      try {
        await pluginsApi.installTenantPlugin(target.pluginId, payload, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            t('plugins.center.installed', '「{name}」已安装并启用，相关能力已就绪', {
              name: resolvePluginText(target.nameLocalization, target.name, locale),
            }),
          );
        }
        dispatchPluginsChangedEvent('tenant-install', target.pluginId);
        setInstallTarget(null);
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('plugins.center.installFailed', '安装插件失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setInstallBusy(false);
      }
    },
    [canManageTenant, installTarget, locale, message, operation, refreshCatalog, t],
  );

  const handleConfirmSuspend = useCallback(async () => {
    if (!canManageTenant || !suspendTarget) return;
    const target = suspendTarget;
    const req = operation.begin();
    if (!req) return;
    setSuspendBusy(true);
    try {
      await pluginsApi.suspendTenantPlugin(target.pluginId, {reason: suspendReason.trim() || undefined}, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(
          t('plugins.center.suspended', '「{name}」已停用，历史单据保持只读可读', {
            name: resolvePluginText(target.nameLocalization, target.name, locale),
          }),
        );
      }
      dispatchPluginsChangedEvent('tenant-suspend', target.pluginId);
      setSuspendTarget(null);
      setSuspendReason('');
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.center.suspendFailed', '停用插件失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setSuspendBusy(false);
    }
  }, [canManageTenant, locale, message, operation, refreshCatalog, suspendReason, suspendTarget, t]);

  const handleResume = useCallback(
    async (plugin: TenantPluginView) => {
      if (!canManageTenant) return;
      const req = operation.begin();
      if (!req) return;
      setResumingPluginId(plugin.pluginId);
      try {
        await pluginsApi.resumeTenantPlugin(plugin.pluginId, {}, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            t('plugins.center.resumed', '「{name}」已恢复启用', {
              name: resolvePluginText(plugin.nameLocalization, plugin.name, locale),
            }),
          );
        }
        dispatchPluginsChangedEvent('tenant-resume', plugin.pluginId);
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('plugins.center.resumeFailed', '恢复启用失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setResumingPluginId(null);
      }
    },
    [canManageTenant, locale, message, operation, refreshCatalog, t],
  );

  const openSafeUninstallPreflight = useCallback(
    async (plugin: TenantPluginView) => {
      if (!canManageTenant) return;
      const req = operation.beginRead();
      if (!req) return;
      setUninstallTarget(plugin);
      setPreflightLoading(true);
      setPreflightResult(null);
      setPreflightError(null);
      setUninstallReason('');
      try {
        const result = await pluginsApi.preflightUninstallTenantPlugin(plugin.pluginId, req.signal);
        if (!operation.current(req.signal)) return;
        setPreflightResult(result);
      } catch (reason) {
        if (operation.current(req.signal)) {
          setPreflightError(
            resolveApiErrorMessage(reason, t('plugins.center.preflightFailed', '安全卸载预检失败，请稍后重试')),
          );
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setPreflightLoading(false);
      }
    },
    [canManageTenant, operation, t],
  );

  const handleConfirmUninstall = useCallback(async () => {
    if (!canManageTenant || !uninstallTarget) return;
    const target = uninstallTarget;
    const req = operation.begin();
    if (!req) return;
    setUninstallBusy(true);
    try {
      await pluginsApi.uninstallTenantPlugin(
        target.pluginId,
        {reason: uninstallReason.trim() || undefined},
        req.signal,
      );
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(
          t('plugins.center.uninstalled', '「{name}」已安全卸载，历史单据已保留为只读摘要', {
            name: resolvePluginText(target.nameLocalization, target.name, locale),
          }),
        );
      }
      dispatchPluginsChangedEvent('tenant-uninstall', target.pluginId);
      setUninstallTarget(null);
      setPreflightResult(null);
      setPreflightError(null);
      setUninstallReason('');
      if (detailPluginId === target.pluginId && target.tenantOwned) {
        setDetailPluginId(null);
      }
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.center.uninstallFailed', '安全卸载失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setUninstallBusy(false);
    }
  }, [
    canManageTenant,
    detailPluginId,
    locale,
    message,
    operation,
    refreshCatalog,
    t,
    uninstallReason,
    uninstallTarget,
  ]);

  const actionCallbacks = useMemo(
    () => ({
      t,
      busy,
      resumingPluginId,
      canManageTenant,
      onDetail: (plugin: TenantPluginView) => setDetailPluginId(plugin.pluginId),
      onInstall: (plugin: TenantPluginView) => setInstallTarget(plugin),
      onSuspend: (plugin: TenantPluginView) => {
        setSuspendTarget(plugin);
        setSuspendReason('');
      },
      onResume: (plugin: TenantPluginView) => {
        void handleResume(plugin);
      },
      onUninstall: (plugin: TenantPluginView) => {
        void openSafeUninstallPreflight(plugin);
      },
    }),
    [busy, canManageTenant, handleResume, openSafeUninstallPreflight, resumingPluginId, t],
  );

  const columns = useMemo(
    () =>
      buildTenantColumns({
        ...actionCallbacks,
        locale,
        token,
      }),
    [actionCallbacks, locale, token],
  );

  const detailActionButtons = useMemo<TableButtonProps[]>(
    () => (detailPlugin ? buildTenantPluginActions(detailPlugin, actionCallbacks) : []),
    [actionCallbacks, detailPlugin],
  );

  const toolbarButtons = useMemo<TableButtonProps[]>(() => {
    if (!canManageTenant) return [];
    return [
      {
        key: 'createLowCode',
        sort: 1,
        type: 'primary',
        icon: 'CodeOutlined',
        text: t('plugins.center.action.createLowCode', '可视化扩展包设计器'),
        disabled: busy,
        onClick: () => setLowCodeOpen(true),
      },
    ];
  }, [busy, canManageTenant, t]);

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
      ) : !canViewTenant ? (
        <Alert
          type="warning"
          showIcon
          style={{flexShrink: 0}}
          title={t('plugins.center.noAccess', '当前账号缺少租户插件中心查看权限')}
        />
      ) : (
        <>
          {tenantList.error ? (
            <Alert
              type="error"
              showIcon
              style={{flexShrink: 0}}
              title={t('plugins.center.loadFailed', '加载工作空间插件中心失败')}
              description={resolveApiErrorMessage(tenantList.error, '请检查当前工作空间上下文或稍后重试')}
              action={
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'retryTenantCatalog',
                      sort: 1,
                      text: t('action.retry', '重试'),
                      onClick: tenantList.retry,
                    },
                  ]}
                />
              }
            />
          ) : null}

          <div style={{flex: 1, minHeight: 0, display: 'flex', flexDirection: 'column'}}>
            <DataTable<TenantPluginView>
              {...tenantList.tableProps}
              fitContainer
              rowKey="pluginId"
              storageKey="tenant.plugin-center"
              selectable={false}
              defaultOrder="provided"
              cards={TENANT_CARDS_CONFIG}
              columns={tenantList.columns(columns)}
              refresh={() => {
                if (!busy) void refreshCatalog();
              }}
              toolbarExtra={
                toolbarButtons.length > 0 ? (
                  <TableActions selectedKeys={[]} selectedRows={[]} buttons={toolbarButtons} />
                ) : undefined
              }
              locale={{
                emptyText: (
                  <Empty
                    description={
                      canManageTenant
                        ? t(
                            'plugins.center.emptyWithDesigner',
                            '暂无可用插件，可点击「可视化扩展包设计器」快速创建低代码扩展包',
                          )
                        : t('plugins.center.empty', '暂无可用插件')
                    }
                  />
                ),
              }}
            />
          </div>
        </>
      )}

      <InstallPluginDrawer
        target={canManageTenant ? installTarget : null}
        submitting={installBusy}
        onClose={() => {
          if (!installBusy) setInstallTarget(null);
        }}
        onConfirm={(payload) => {
          void handleConfirmInstall(payload);
        }}
      />

      <TenantLifecycleModals
        suspendTarget={canManageTenant ? suspendTarget : null}
        suspendReason={suspendReason}
        suspendBusy={suspendBusy}
        onSuspendReasonChange={setSuspendReason}
        onCancelSuspend={() => setSuspendTarget(null)}
        onConfirmSuspend={() => {
          void handleConfirmSuspend();
        }}
        uninstallTarget={canManageTenant ? uninstallTarget : null}
        preflightLoading={preflightLoading}
        preflightResult={preflightResult}
        preflightError={preflightError}
        uninstallReason={uninstallReason}
        uninstallBusy={uninstallBusy}
        onUninstallReasonChange={setUninstallReason}
        onCancelUninstall={() => {
          setUninstallTarget(null);
          setPreflightResult(null);
          setPreflightError(null);
        }}
        onConfirmUninstall={() => {
          void handleConfirmUninstall();
        }}
      />

      <TenantPluginDetailDrawer
        plugin={detailPlugin}
        actionButtons={detailActionButtons}
        onClose={() => setDetailPluginId(null)}
      />

      <TenantLowCodeDrawer
        open={lowCodeOpen && canManageTenant}
        busy={lowCodeBusy}
        onBusyChange={setLowCodeBusy}
        onClose={() => setLowCodeOpen(false)}
        onPublished={() => {
          setLowCodeOpen(false);
          void refreshCatalog();
        }}
      />
    </div>
  );
}

export default function PluginCenterPage() {
  return <PluginCenterWorkspace key={JSON.stringify(useQueryScope())} />;
}
