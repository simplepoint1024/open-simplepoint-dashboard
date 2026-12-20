import {
  PortalRenderer,
  fetchPortalView,
  resetPersonalPortalOverlay,
  savePersonalPortalOverlay,
  savePreferredPortal,
  type ActivePortalBundleView,
  type PortalWidgetRenderer,
  type SavePersonalOverlayCommand,
} from '@simplepoint/components/Portal';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import type {QueryScope} from '@simplepoint/shared/api/queryScope';
import {useAvailablePaths, usePageLocation} from '@simplepoint/shared/page/hooks';
import {loadDynamicPluginRemote} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {Alert, App, Empty, Spin} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import {useNavigate} from 'react-router';

function parsePortalIdFromLocation(location: string): string | null {
  const segments = location.split(/[?#]/)[0].split('/').filter(Boolean);
  if (segments.length === 3 && segments[0] === 'portal' && segments[1] === 'view') {
    return decodeURIComponent(segments[2]);
  }
  return null;
}

export default function PortalViewPage() {
  const location = usePageLocation();
  const scope = useQueryScope();
  return <PortalViewWorkspace key={JSON.stringify([scope, location])} location={location} scope={scope} />;
}

function PortalViewWorkspace({location, scope}: {location: string; scope: QueryScope}) {
  const {t, locale, ensure} = useI18n();
  const {message} = App.useApp();
  const navigate = useNavigate();

  const initialPortalId = useMemo(() => parsePortalIdFromLocation(location), [location]);
  const [activePortalId, setActivePortalId] = useState<string | null>(initialPortalId);
  const [bundle, setBundle] = useState<ActivePortalBundleView | null>(null);
  const [loading, setLoading] = useState(true);
  const [switching, setSwitching] = useState(false);
  const [savingOverlay, setSavingOverlay] = useState(false);
  const [errorText, setErrorText] = useState<string | null>(null);

  useEffect(() => {
    void ensure(['portal', 'common', 'menu']);
  }, [ensure, locale]);

  const loadPortal = useCallback(
    (targetId: string, signal?: AbortSignal) => {
      setLoading(true);
      setErrorText(null);
      fetchPortalView(targetId, {client: 'WEB', signal})
        .then(data => {
          if (signal?.aborted) return;
          setBundle(data);
        })
        .catch(err => {
          if (signal?.aborted) return;
          setBundle(null);
          setErrorText(resolveApiErrorMessage(err, t('portal.error.viewForbidden', '加载门户视图失败')));
        })
        .finally(() => {
          if (!signal?.aborted) setLoading(false);
        });
    },
    [t],
  );

  useEffect(() => {
    if (!activePortalId) {
      setLoading(false);
      setErrorText(t('portal.error.invalidId', '门户路径参数无效'));
      return;
    }
    const controller = new AbortController();
    loadPortal(activePortalId, controller.signal);
    return () => controller.abort();
  }, [activePortalId, loadPortal]);

  const handleSwitchPortal = async (nextPortalId: string) => {
    setSwitching(true);
    try {
      await savePreferredPortal(nextPortalId);
      const nextBundle = await fetchPortalView(nextPortalId, {client: 'WEB'});
      setActivePortalId(nextPortalId);
      setBundle(nextBundle);
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('portal.error.switchForbidden', '切换门户失败')));
    } finally {
      setSwitching(false);
    }
  };

  const handleSaveOverlay = async (portalId: string, command: SavePersonalOverlayCommand) => {
    setSavingOverlay(true);
    try {
      await savePersonalPortalOverlay(portalId, command);
      const updated = await fetchPortalView(portalId, {client: 'WEB'});
      setBundle(updated);
      message.success(t('portal.personal.saved', '个人门户布局已保存'));
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('portal.error.customizeForbidden', '保存个人门户布局失败')));
    } finally {
      setSavingOverlay(false);
    }
  };

  const handleResetOverlay = async (portalId: string) => {
    setSavingOverlay(true);
    try {
      await resetPersonalPortalOverlay(portalId);
      const updated = await fetchPortalView(portalId, {client: 'WEB'});
      setBundle(updated);
      message.success(t('portal.personal.resetDone', '已恢复默认门户布局'));
    } catch (err) {
      message.error(resolveApiErrorMessage(err, t('portal.error.resetForbidden', '恢复默认门户布局失败')));
    } finally {
      setSavingOverlay(false);
    }
  };

  const availablePaths = useAvailablePaths();
  const authorizedRoutes = useMemo(
    () => (availablePaths ? Array.from(availablePaths, (path) => ({path, label: path})) : []),
    [availablePaths],
  );

  const portalContext = useMemo(
    () => ({
      locale,
      t,
      tenantId: scope[0] ?? undefined,
      workspaceName: bundle?.activePortal?.name ?? '',
      navigate: (path: string) => navigate(path),
      routes: authorizedRoutes,
      onOpenSearch: () => window.dispatchEvent(new Event('sp-open-search')),
      loadRemoteWidget: (spec: string) => loadDynamicPluginRemote<{default: PortalWidgetRenderer}>(spec),
    }),
    [locale, t, scope, bundle?.activePortal?.name, navigate, authorizedRoutes],
  );

  return (
    <div style={{height: '100%', overflow: 'auto', padding: 16}}>
      {errorText && (
        <Alert
          type="error"
          showIcon
          title={errorText}
          style={{marginBottom: 16}}
          action={
            activePortalId ? (
              <TableActions
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: 'retry',
                    sort: 0,
                    size: 'small',
                    text: t('portal.action.retry', '重试'),
                    onClick: () => loadPortal(activePortalId),
                  },
                ]}
              />
            ) : undefined
          }
        />
      )}
      <Spin spinning={loading && !bundle} delay={150}>
        {bundle ? (
          <PortalRenderer
            bundle={bundle}
            context={portalContext}
            switching={switching}
            savingOverlay={savingOverlay}
            onSwitchPortal={handleSwitchPortal}
            onSavePersonalOverlay={handleSaveOverlay}
            onResetPersonalOverlay={handleResetOverlay}
            onOpenManage={
              (bundle.capabilities?.manageView ?? bundle.canManage)
                ? () => navigate('/portal/manage')
                : undefined
            }
          />
        ) : (
          !loading && !errorText && <Empty style={{marginTop: 64}} />
        )}
      </Spin>
    </div>
  );
}
