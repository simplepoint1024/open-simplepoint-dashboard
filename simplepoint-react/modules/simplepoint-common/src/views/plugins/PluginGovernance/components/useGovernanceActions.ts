import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {App} from 'antd';
import {useCallback, useState} from 'react';
import {
  PLUGIN_MAX_PACKAGE_BYTES,
  dispatchPluginsChangedEvent,
  pluginsApi,
  resolvePluginText,
  type PluginCatalogView,
  type PluginHealthResult,
  type PluginPreflightResult,
  type RegisterRemotePluginRequest,
  type UpgradePluginRequest,
} from '@/api/plugins';
import {
  createInitialUpgradeFormValues,
  defaultRemoteFormValues,
  parseExtensionsJson,
  validateJsonObjectText,
  type RemotePluginFormValues,
  type UpgradeFormValues,
} from './schemas';

type OperationScopeHandle = ReturnType<typeof useOperationScope>;

export interface UseGovernanceActionsOptions {
  operation: OperationScopeHandle;
  canManagePlatform: boolean;
  refreshCatalog: () => Promise<void>;
}

export function useGovernanceActions({operation, canManagePlatform, refreshCatalog}: UseGovernanceActionsOptions) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();

  // Upload .sppkg Drawer
  const [uploadOpen, setUploadOpen] = useState(false);
  const [uploading, setUploading] = useState(false);
  const [uploadResult, setUploadResult] = useState<PluginCatalogView | null>(null);
  const [uploadError, setUploadError] = useState<string | null>(null);

  // Register Tier 2 Remote Plugin Drawer
  const [remoteDrawerOpen, setRemoteDrawerOpen] = useState(false);
  const [remoteFormData, setRemoteFormData] = useState<RemotePluginFormValues>(defaultRemoteFormValues);
  const [remoteSaving, setRemoteSaving] = useState(false);

  // Upgrade Drawer
  const [upgradeTarget, setUpgradeTarget] = useState<PluginCatalogView | null>(null);
  const [upgradeFormData, setUpgradeFormData] = useState<UpgradeFormValues>({version: ''});
  const [upgradeSaving, setUpgradeSaving] = useState(false);

  // Disable Confirmation Modal
  const [disableTarget, setDisableTarget] = useState<PluginCatalogView | null>(null);
  const [disableReason, setDisableReason] = useState('');
  const [disableBusy, setDisableBusy] = useState(false);

  // Uninstall Preflight Modal
  const [uninstallTarget, setUninstallTarget] = useState<PluginCatalogView | null>(null);
  const [preflightLoading, setPreflightLoading] = useState(false);
  const [preflightResult, setPreflightResult] = useState<PluginPreflightResult | null>(null);
  const [preflightError, setPreflightError] = useState<string | null>(null);
  const [uninstallReason, setUninstallReason] = useState('');
  const [uninstallBusy, setUninstallBusy] = useState(false);

  // Health Check Modal
  const [healthTarget, setHealthTarget] = useState<PluginCatalogView | null>(null);
  const [healthLoading, setHealthLoading] = useState(false);
  const [healthResult, setHealthResult] = useState<PluginHealthResult | null>(null);
  const [healthError, setHealthError] = useState<string | null>(null);

  // Sync / Quick toggle busy indicator
  const [syncingBuiltIn, setSyncingBuiltIn] = useState(false);
  const [togglingPluginId, setTogglingPluginId] = useState<string | null>(null);

  const handleSyncBuiltIn = useCallback(async () => {
    if (!canManagePlatform) return;
    const req = operation.begin();
    if (!req) return;
    setSyncingBuiltIn(true);
    try {
      const synced = await pluginsApi.syncBuiltInPlugins(req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(
          t('plugins.governance.syncSuccess', '内置原生插件目录同步完成（共 {count} 个插件）', {
            count: synced.length,
          }),
        );
      }
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.governance.syncFailed', '同步内置插件失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setSyncingBuiltIn(false);
    }
  }, [canManagePlatform, message, operation, refreshCatalog, t]);

  const handleUploadPackage = useCallback(
    async (file: File) => {
      if (!canManagePlatform) return;
      if (!file.name.toLowerCase().endsWith('.sppkg')) {
        setUploadError('仅支持上传 .sppkg 格式的 SimplePoint 标准插件归档包');
        return;
      }
      if (file.size > PLUGIN_MAX_PACKAGE_BYTES) {
        setUploadError('插件包文件超过 32 MiB 上限，请精简后重新上传');
        return;
      }
      const req = operation.begin();
      if (!req) return;
      setUploading(true);
      setUploadError(null);
      setUploadResult(null);
      try {
        const result = await pluginsApi.uploadPluginPackage(file, req.signal);
        if (!operation.current(req.signal)) return;
        setUploadResult(result);
        if (operation.isSelected()) {
          message.success(
            t('plugins.governance.uploadSuccess', '插件包校验通过并已登记：{name} v{version}', {
              name: resolvePluginText(result.nameLocalization, result.name, locale),
              version: result.currentVersion,
            }),
          );
        }
        dispatchPluginsChangedEvent('platform-upload', result.pluginId);
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal)) {
          const msg = resolveApiErrorMessage(reason, t('plugins.governance.uploadFailed', '插件包校验或安装失败'));
          setUploadError(msg);
          if (operation.isSelected()) message.error(msg);
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setUploading(false);
      }
    },
    [canManagePlatform, locale, message, operation, refreshCatalog, t],
  );

  const handleRegisterRemote = useCallback(
    async (values: RemotePluginFormValues) => {
      if (!canManagePlatform) return;
      const parsedExt = parseExtensionsJson(values.extensionsJson);
      if (parsedExt.error) {
        message.error(parsedExt.error);
        return;
      }
      const req = operation.begin();
      if (!req) return;
      setRemoteSaving(true);
      try {
        const payload: RegisterRemotePluginRequest = {
          pluginId: values.pluginId.trim(),
          version: values.version.trim(),
          name: values.name.trim(),
          summary: values.summary?.trim() || undefined,
          vendor: values.vendor?.trim() || undefined,
          icon: values.icon?.trim() || undefined,
          remoteEndpoint: values.remoteEndpoint.trim(),
          httpNamespace: values.httpNamespace?.trim() || undefined,
          frontendRemoteName: values.frontendRemoteName?.trim() || undefined,
          frontendRemoteEntry: values.frontendRemoteEntry?.trim() || undefined,
          frontendMfVersion: values.frontendMfVersion?.trim() || '2.0',
          frontendRemoteVersion: values.frontendRemoteVersion?.trim() || undefined,
          frontendRemoteIntegrity: values.frontendRemoteIntegrity?.trim() || undefined,
          extensions: parsedExt.declarations ?? [],
          uninstallPolicyMode: values.uninstallPolicyMode,
          autoEnable: Boolean(values.autoEnable),
        };
        const created = await pluginsApi.registerRemotePlugin(payload, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(
            t('plugins.governance.remoteRegistered', '远程插件「{name}」已注册', {
              name: created.name,
            }),
          );
        }
        dispatchPluginsChangedEvent('platform-register-remote', created.pluginId);
        setRemoteDrawerOpen(false);
        setRemoteFormData(defaultRemoteFormValues());
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('plugins.governance.remoteFailed', '注册远程插件失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setRemoteSaving(false);
      }
    },
    [canManagePlatform, message, operation, refreshCatalog, t],
  );

  const handleEnablePlugin = useCallback(
    async (row: PluginCatalogView) => {
      if (!canManagePlatform) return;
      const req = operation.begin();
      if (!req) return;
      setTogglingPluginId(row.pluginId);
      try {
        const updated = await pluginsApi.enablePlatformPlugin(row.pluginId, {}, req.signal);
        if (!operation.current(req.signal)) return;
        if (uploadResult?.pluginId === row.pluginId) {
          setUploadResult(updated);
        }
        if (operation.isSelected()) {
          message.success(
            t('plugins.governance.enabled', '插件「{name}」已在平台启用', {
              name: resolvePluginText(row.nameLocalization, row.name, locale),
            }),
          );
        }
        dispatchPluginsChangedEvent('platform-enable', row.pluginId);
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, t('plugins.governance.enableFailed', '启用插件失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setTogglingPluginId(null);
      }
    },
    [canManagePlatform, locale, message, operation, refreshCatalog, t, uploadResult?.pluginId],
  );

  const handleConfirmDisable = useCallback(async () => {
    if (!canManagePlatform || !disableTarget) return;
    const target = disableTarget;
    const req = operation.begin();
    if (!req) return;
    setDisableBusy(true);
    try {
      await pluginsApi.disablePlatformPlugin(target.pluginId, {reason: disableReason.trim() || undefined}, req.signal);
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(
          t('plugins.governance.disabled', '插件「{name}」已从平台停用', {
            name: resolvePluginText(target.nameLocalization, target.name, locale),
          }),
        );
      }
      dispatchPluginsChangedEvent('platform-disable', target.pluginId);
      setDisableTarget(null);
      setDisableReason('');
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.governance.disableFailed', '停用插件失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setDisableBusy(false);
    }
  }, [canManagePlatform, disableReason, disableTarget, locale, message, operation, refreshCatalog, t]);

  const openUninstallPreflight = useCallback(
    async (row: PluginCatalogView) => {
      if (!canManagePlatform) return;
      const req = operation.beginRead();
      if (!req) return;
      setUninstallTarget(row);
      setPreflightLoading(true);
      setPreflightResult(null);
      setPreflightError(null);
      setUninstallReason('');
      try {
        const result = await pluginsApi.preflightUninstallPlatformPlugin(row.pluginId, req.signal);
        if (!operation.current(req.signal)) return;
        setPreflightResult(result);
      } catch (reason) {
        if (operation.current(req.signal)) {
          setPreflightError(
            resolveApiErrorMessage(reason, t('plugins.governance.preflightFailed', '卸载影响面预检失败')),
          );
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setPreflightLoading(false);
      }
    },
    [canManagePlatform, operation, t],
  );

  const handleDisableFromPreflight = useCallback(async () => {
    if (!canManagePlatform || !uninstallTarget) return;
    const target = uninstallTarget;
    const req = operation.begin();
    if (!req) return;
    setUninstallBusy(true);
    try {
      const updated = await pluginsApi.disablePlatformPlugin(target.pluginId, {reason: '平台卸载前置停用'}, req.signal);
      if (!operation.current(req.signal)) return;
      setUninstallTarget(updated);
      const nextPreflight = await pluginsApi.preflightUninstallPlatformPlugin(target.pluginId, req.signal);
      if (!operation.current(req.signal)) return;
      setPreflightResult(nextPreflight);
      if (operation.isSelected()) {
        message.success('插件已停用，现可继续确认安全软卸载');
      }
      dispatchPluginsChangedEvent('platform-disable', target.pluginId);
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.governance.disableFailed', '停用插件失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setUninstallBusy(false);
    }
  }, [canManagePlatform, message, operation, refreshCatalog, t, uninstallTarget]);

  const handleConfirmUninstall = useCallback(async () => {
    if (!canManagePlatform || !uninstallTarget) return;
    const target = uninstallTarget;
    const req = operation.begin();
    if (!req) return;
    setUninstallBusy(true);
    try {
      await pluginsApi.uninstallPlatformPlugin(
        target.pluginId,
        {reason: uninstallReason.trim() || undefined},
        req.signal,
      );
      if (!operation.current(req.signal)) return;
      if (operation.isSelected()) {
        message.success(
          t('plugins.governance.uninstalled', '插件「{name}」已安全软卸载', {
            name: resolvePluginText(target.nameLocalization, target.name, locale),
          }),
        );
      }
      dispatchPluginsChangedEvent('platform-uninstall', target.pluginId);
      setUninstallTarget(null);
      setPreflightResult(null);
      setPreflightError(null);
      setUninstallReason('');
      await refreshCatalog();
    } catch (reason) {
      if (operation.current(req.signal) && operation.isSelected()) {
        message.error(resolveApiErrorMessage(reason, t('plugins.governance.uninstallFailed', '卸载插件失败')));
      }
    } finally {
      operation.finish(req);
      if (operation.current()) setUninstallBusy(false);
    }
  }, [canManagePlatform, locale, message, operation, refreshCatalog, t, uninstallReason, uninstallTarget]);

  const handleHealthCheck = useCallback(
    async (row: PluginCatalogView) => {
      const req = operation.beginRead();
      if (!req) return;
      setHealthTarget(row);
      setHealthLoading(true);
      setHealthResult(null);
      setHealthError(null);
      try {
        const result = await pluginsApi.checkPluginHealth(row.pluginId, req.signal);
        if (!operation.current(req.signal)) return;
        setHealthResult(result);
      } catch (reason) {
        if (operation.current(req.signal)) {
          setHealthError(resolveApiErrorMessage(reason, t('plugins.governance.healthFailed', '健康探测失败')));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setHealthLoading(false);
      }
    },
    [operation, t],
  );

  const openUpgradeDrawer = useCallback(
    (plugin: PluginCatalogView) => {
      if (!canManagePlatform) return;
      setUpgradeTarget(plugin);
      setUpgradeFormData(createInitialUpgradeFormValues(plugin));
    },
    [canManagePlatform],
  );

  const handleUpgradeSubmit = useCallback(
    async (values: UpgradeFormValues) => {
      if (!canManagePlatform || !upgradeTarget) return;
      if (values.bundleJson?.trim()) {
        const jsonErr = validateJsonObjectText(values.bundleJson);
        if (jsonErr) {
          message.error(jsonErr);
          return;
        }
      }
      const req = operation.begin();
      if (!req) return;
      setUpgradeSaving(true);
      try {
        const payload: UpgradePluginRequest = {
          version: values.version.trim(),
          summary: values.summary?.trim() || undefined,
          remoteEndpoint:
            upgradeTarget.tier === 'REMOTE_SERVICE' ? values.remoteEndpoint?.trim() || undefined : undefined,
          frontendRemoteEntry: values.frontendRemoteEntry?.trim() || undefined,
          frontendRemoteVersion: values.frontendRemoteVersion?.trim() || undefined,
          frontendMfVersion: values.frontendMfVersion?.trim() || undefined,
          frontendRemoteIntegrity: values.frontendRemoteIntegrity?.trim() || undefined,
          bundleJson: upgradeTarget.tier === 'LOWCODE_PACK' ? values.bundleJson?.trim() || undefined : undefined,
          reason: values.reason?.trim() || undefined,
        };
        const updated = await pluginsApi.upgradePlatformPlugin(upgradeTarget.pluginId, payload, req.signal);
        if (!operation.current(req.signal)) return;
        if (operation.isSelected()) {
          message.success(`插件「${updated.name}」已升级至 v${updated.currentVersion}`);
        }
        dispatchPluginsChangedEvent('platform-upgrade', updated.pluginId);
        setUpgradeTarget(null);
        await refreshCatalog();
      } catch (reason) {
        if (operation.current(req.signal) && operation.isSelected()) {
          message.error(resolveApiErrorMessage(reason, '升级插件版本失败'));
        }
      } finally {
        operation.finish(req);
        if (operation.current()) setUpgradeSaving(false);
      }
    },
    [canManagePlatform, message, operation, refreshCatalog, upgradeTarget],
  );

  return {
    uploadOpen,
    setUploadOpen,
    uploading,
    uploadResult,
    setUploadResult,
    uploadError,
    setUploadError,
    remoteDrawerOpen,
    setRemoteDrawerOpen,
    remoteFormData,
    setRemoteFormData,
    remoteSaving,
    upgradeTarget,
    setUpgradeTarget,
    upgradeFormData,
    setUpgradeFormData,
    upgradeSaving,
    disableTarget,
    setDisableTarget,
    disableReason,
    setDisableReason,
    disableBusy,
    uninstallTarget,
    setUninstallTarget,
    preflightLoading,
    preflightResult,
    setPreflightResult,
    preflightError,
    setPreflightError,
    uninstallReason,
    setUninstallReason,
    uninstallBusy,
    healthTarget,
    setHealthTarget,
    healthLoading,
    healthResult,
    setHealthResult,
    healthError,
    setHealthError,
    syncingBuiltIn,
    togglingPluginId,
    handleSyncBuiltIn,
    handleUploadPackage,
    handleRegisterRemote,
    handleEnablePlugin,
    handleConfirmDisable,
    openUninstallPreflight,
    handleDisableFromPreflight,
    handleConfirmUninstall,
    handleHealthCheck,
    openUpgradeDrawer,
    handleUpgradeSubmit,
  };
}
