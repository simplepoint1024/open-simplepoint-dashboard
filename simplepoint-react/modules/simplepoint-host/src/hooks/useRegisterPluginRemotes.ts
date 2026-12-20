import {getInstance, loadRemote} from '@module-federation/runtime';
import {
  PLUGINS_CHANGED_EVENT,
  bindHostModuleFederationBridge,
  syncActivePluginRemotes,
  type PluginRemoteManifestView,
} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {useEffect, useLayoutEffect, useState} from 'react';

/**
 * Binds the host Module Federation runtime instance into the shared plugin remote bridge
 * and non-blockingly synchronizes active Tier 2 plugin remote manifests whenever the active
 * tenant changes or `sp:plugins-changed` fires.
 *
 * Failures are isolated and never block host startup or global route loading.
 */
export function useRegisterPluginRemotes(routesEnabled: boolean, tenantId?: string | null, hostRemotesReady = true) {
  const [pluginRemotes, setPluginRemotes] = useState<PluginRemoteManifestView[]>([]);
  const [pluginRemotesVersion, setPluginRemotesVersion] = useState(0);

  // Bind the host MF runtime singleton eagerly so remotes & portal widgets can load through it.
  useLayoutEffect(() => {
    const mf = getInstance();
    if (!mf) return;

    return bindHostModuleFederationBridge({
      registerRemotes: (remotes) => {
        if (remotes.length > 0) {
          mf.registerRemotes(remotes, {force: true});
        }
      },
      loadRemote: <T = unknown>(spec: string) => loadRemote<T>(spec),
    });
  }, [hostRemotesReady]);

  // Re-sync active plugin remotes when workspace/tenant changes or `sp:plugins-changed` fires.
  useEffect(() => {
    if (!routesEnabled || tenantId === '__system__' || tenantId === '__platform__') {
      setPluginRemotes([]);
      return;
    }

    let activeController: AbortController | null = null;

    const triggerSync = () => {
      activeController?.abort();
      const controller = new AbortController();
      activeController = controller;
      void syncActivePluginRemotes(controller.signal)
        .then((manifests) => {
          if (!controller.signal.aborted) {
            setPluginRemotes(manifests);
            setPluginRemotesVersion((prev) => prev + 1);
          }
        })
        .catch((error) => {
          if (!controller.signal.aborted) {
            console.warn('[Host] Non-blocking Tier 2 plugin remote sync failed:', error);
          }
        });
    };

    triggerSync();

    const onPluginsChanged = () => {
      triggerSync();
    };
    window.addEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);

    return () => {
      window.removeEventListener(PLUGINS_CHANGED_EVENT, onPluginsChanged);
      activeController?.abort();
    };
  }, [routesEnabled, tenantId]);

  return {pluginRemotes, pluginRemotesVersion};
}
