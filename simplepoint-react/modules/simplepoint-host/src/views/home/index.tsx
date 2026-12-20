import {getInstance} from '@module-federation/runtime';
import {loadDynamicPluginRemote} from '@simplepoint/shared/plugins/dynamicRemoteRuntime';
import {
  PortalRenderer,
  fetchActivePortal,
  resetPersonalPortalOverlay,
  resolvePortalText,
  savePersonalPortalOverlay,
  savePreferredPortal,
  type ActivePortalBundleView,
  type PortalWidgetContext,
  type PortalWidgetRenderer,
  type PortalWidgetRendererProps,
  type SavePersonalOverlayCommand,
} from '@simplepoint/components/Portal';
import TableActions from '@simplepoint/components/Table/Actions';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageActive, usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {AppstoreOutlined, BellOutlined, createIcon} from '@simplepoint/shared/types/icon';
import {userDisplayName} from '@simplepoint/shared/utils/userIdentity';
import {Alert, App, Badge, Empty, Spin, theme} from 'antd';
import {lazy, Suspense, useCallback, useEffect, useMemo, useState, type CSSProperties} from 'react';
import {useNavigate} from 'react-router';
import {useCurrentTenants} from '@/fetches/tenants';
import {useUserInfo} from '@/fetches/user';
import {useI18n} from '@/layouts/i18n/useI18n';
import {NotificationList} from '@/notifications/NotificationList';
import {useNotificationInbox, useNotifications} from '@/notifications/NotificationProvider';
import type {RouteInfo} from '@/store/routes';
import {cancelPrefetchLazyComponent, prefetchLazyComponent} from '@/utils/lazyComponent';
import {LocalContext} from './LocalContext';
import {PersonalOverview} from './PersonalOverview';
import {availableApps} from './preferences';
import {useHomePreferences} from './useHomePreferences';
import './index.css';

const HomeEditor = lazy(() => import('./HomeEditor'));

type HomeProps = {routes: RouteInfo[]; tenantType?: string; remoteRegistryKey?: string};

export function Home(props: HomeProps) {
  const scope = useQueryScope();
  const user = useUserInfo();
  return <HomeSession key={JSON.stringify([scope, user.data?.sub || user.data?.id])} {...props} />;
}

function HomeSession({routes, tenantType, remoteRegistryKey}: HomeProps) {
  const {t, ensure, locale} = useI18n();
  const {message} = App.useApp();
  const {token} = theme.useToken();
  const navigate = useNavigate();
  const active = usePageActive();
  const selected = usePageSelected();
  const scope = useQueryScope();
  const user = useUserInfo();
  const tenants = useCurrentTenants();
  const prefs = useHomePreferences(user.data?.sub || user.data?.id);
  const {unread, setOpen, busy, markRead} = useNotifications();
  const inbox = useNotificationInbox(active);

  const [editingApps, setEditingApps] = useState(false);
  const [bundle, setBundle] = useState<ActivePortalBundleView | null>(null);
  const [portalLoading, setPortalLoading] = useState(true);
  const [portalError, setPortalError] = useState<string | null>(null);
  const [switchingPortal, setSwitchingPortal] = useState(false);
  const [savingOverlay, setSavingOverlay] = useState(false);

  usePageRetention(!editingApps && !prefs.saving && !savingOverlay);

  useEffect(() => {
    void ensure(['host-dashboard', 'portal', 'menu', 'common', 'notifications', 'personal']);
  }, [ensure, locale]);

  const loadPortal = useCallback(
    (signal?: AbortSignal, requestedPortalId?: string) => {
      setPortalLoading(true);
      setPortalError(null);
      fetchActivePortal({client: 'WEB', portalId: requestedPortalId, signal})
        .then((res) => {
          if (!signal?.aborted) setBundle(res);
        })
        .catch((err) => {
          if (!signal?.aborted) {
            setPortalError(err instanceof Error ? err.message : t('home.loadError', '门户加载失败'));
          }
        })
        .finally(() => {
          if (!signal?.aborted) setPortalLoading(false);
        });
    },
    [t],
  );

  useEffect(() => {
    const controller = new AbortController();
    loadPortal(controller.signal);
    return () => controller.abort();
  }, [scope, loadPortal]);

  const apps = useMemo(() => availableApps(routes, tenantType), [routes, tenantType]);
  const appMap = useMemo(() => new Map(apps.map((app) => [app.path, app])), [apps]);
  const appLabel = useCallback((app: RouteInfo) => t(app.title || '', app.label || app.path || ''), [t]);
  const groups = prefs.data?.groups || [];
  const favorites = new Set(groups.flatMap((group) => group.paths.filter((path) => appMap.has(path)))).size;
  const workspace = tenants.data?.find((tenant) => tenant.tenantId === scope[0])?.tenantName || '—';
  const username = userDisplayName(user.data) || '';
  const availablePathSet = useMemo(() => new Set(apps.map((app) => app.path)), [apps]);

  const style = {
    '--home-bg': token.colorBgContainer,
    '--home-border': token.colorBorderSecondary,
    '--home-muted': token.colorTextSecondary,
    '--home-primary': token.colorPrimary,
    '--home-tint': token.colorPrimaryBg,
    color: token.colorText,
  } as CSSProperties;

  const actions = (buttons: React.ComponentProps<typeof TableActions>['buttons']) => (
    <TableActions selectedKeys={[]} selectedRows={[]} buttons={buttons} />
  );

  const handleSwitchPortal = async (portalId: string) => {
    setSwitchingPortal(true);
    try {
      const next = await savePreferredPortal(portalId, 'WEB');
      setBundle(next);
    } catch (err) {
      message.error(err instanceof Error ? err.message : t('portal.error.switchForbidden', '切换门户失败'));
    } finally {
      setSwitchingPortal(false);
    }
  };

  const handleSaveOverlay = async (portalId: string, command: SavePersonalOverlayCommand) => {
    setSavingOverlay(true);
    try {
      await savePersonalPortalOverlay(portalId, command);
      message.success(t('portal.personal.saved', '个人门户布局已保存'));
      const refreshed = await fetchActivePortal({client: 'WEB', portalId});
      setBundle(refreshed);
    } catch (err) {
      message.error(err instanceof Error ? err.message : t('portal.error.conflict', '保存个人门户布局失败'));
    } finally {
      setSavingOverlay(false);
    }
  };

  const handleResetOverlay = async (portalId: string) => {
    setSavingOverlay(true);
    try {
      await resetPersonalPortalOverlay(portalId);
      message.success(t('portal.personal.resetDone', '已恢复默认门户布局'));
      const refreshed = await fetchActivePortal({client: 'WEB', portalId});
      setBundle(refreshed);
    } catch (err) {
      message.error(err instanceof Error ? err.message : t('portal.error.conflict', '恢复默认门户失败'));
    } finally {
      setSavingOverlay(false);
    }
  };

  const hostSlots = useMemo<NonNullable<PortalWidgetContext['hostSlots']>>(
    () => ({
      'personal.overview': () => <PersonalOverview availablePaths={availablePathSet} />,
      'personal.notifications': ({instance}: PortalWidgetRendererProps) => {
        const limit = Math.max(1, Math.min(20, Number(instance.config?.limit) || 5));
        const heading =
          resolvePortalText(instance.titleLocalization, instance.title, locale) ||
          t('home.notifications', '通知与公告');
        return (
          <section className="sp-home-panel" style={{height: '100%'}} aria-label={heading}>
            <div className="sp-home-section-heading">
              <h2>
                <BellOutlined /> {heading} <Badge count={unread} />
              </h2>
              {actions([
                {
                  key: 'readAll',
                  sort: 0,
                  size: 'small',
                  disabled: !unread || busy,
                  loading: busy,
                  text: t('nav.markAllRead', '全部已读'),
                  onClick: () => void markRead(),
                },
                {
                  key: 'allNotifications',
                  sort: 1,
                  size: 'small',
                  type: 'link',
                  text: t('home.viewAll', '查看全部'),
                  onClick: () => setOpen(true),
                },
              ])}
            </div>
            <NotificationList
              items={inbox.data?.content.slice(0, limit) || []}
              loading={inbox.isLoading}
              error={inbox.isError}
              active={selected}
              onRetry={() => void inbox.refetch()}
            />
          </section>
        );
      },
      'platform.local-context': () => <LocalContext region={prefs.data?.region} timeZone={prefs.data?.timeZone} />,
      'platform.quick-apps': ({instance}: PortalWidgetRendererProps) => {
        const heading =
          resolvePortalText(instance.titleLocalization, instance.title, locale) || t('home.apps', '常用应用');
        const rawRec = instance.config?.recommendedPaths;
        const recommendedApps = Array.isArray(rawRec)
          ? rawRec.filter((p): p is string => typeof p === 'string' && appMap.has(p)).map((p) => appMap.get(p)!)
          : [];
        const includePersonalGroups = instance.config?.includePersonalGroups !== false;

        return (
          <section className="sp-home-panel" style={{height: '100%'}} aria-label={heading}>
            <div className="sp-home-section-heading">
              <h2>
                <AppstoreOutlined /> {heading}
              </h2>
              <div style={{display: 'flex', alignItems: 'center', gap: 8}}>
                <span className="sp-home-muted">
                  {favorites} / {apps.length}
                </span>
                {actions([
                  {
                    key: 'editFavoriteApps',
                    sort: 0,
                    size: 'small',
                    icon: 'EditOutlined',
                    text: t('home.customize', '配置应用分组'),
                    disabled: !prefs.data || prefs.isLoading,
                    onClick: () => setEditingApps(true),
                  },
                ])}
              </div>
            </div>
            {prefs.isError && (
              <Alert
                type="error"
                showIcon
                title={t('home.loadError', '首页设置加载失败，请先重试。')}
                action={actions([
                  {
                    key: 'retryPreferences',
                    sort: 0,
                    size: 'small',
                    text: t('action.retry', '重试'),
                    onClick: () => void prefs.refetch(),
                  },
                ])}
              />
            )}
            <Spin spinning={prefs.isLoading || user.isLoading} delay={200}>
              {recommendedApps.length > 0 && (
                <section className="sp-home-group">
                  <h3>{t('portal.switcher.defaultBadge', '推荐入口')}</h3>
                  <div className="sp-home-apps">
                    {recommendedApps.map((app) => (
                      <a
                        key={app.path}
                        href={`#${app.path}`}
                        className="sp-home-app"
                        onClick={(event) => {
                          if (event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey)
                            return;
                          event.preventDefault();
                          void navigate(app.path);
                        }}
                        onMouseEnter={() => prefetchLazyComponent(app.component, remoteRegistryKey)}
                        onFocus={() => prefetchLazyComponent(app.component, remoteRegistryKey)}
                        onMouseLeave={() => cancelPrefetchLazyComponent(app.component, remoteRegistryKey)}
                        onBlur={() => cancelPrefetchLazyComponent(app.component, remoteRegistryKey)}
                      >
                        <span className="sp-home-app-icon">{createIcon(app.icon || 'AppstoreOutlined')}</span>
                        <span>{appLabel(app)}</span>
                      </a>
                    ))}
                  </div>
                </section>
              )}

              {includePersonalGroups &&
                groups.map((group) => (
                  <section className="sp-home-group" key={group.id}>
                    <h3>{group.name}</h3>
                    <div className="sp-home-apps">
                      {group.paths
                        .filter((path) => appMap.has(path))
                        .map((path) => {
                          const app = appMap.get(path)!;
                          return (
                            <a
                              key={path}
                              href={`#${path}`}
                              className="sp-home-app"
                              onClick={(event) => {
                                if (
                                  event.button !== 0 ||
                                  event.ctrlKey ||
                                  event.metaKey ||
                                  event.shiftKey ||
                                  event.altKey
                                )
                                  return;
                                event.preventDefault();
                                void navigate(path);
                              }}
                              onMouseEnter={() => prefetchLazyComponent(app.component, remoteRegistryKey)}
                              onFocus={() => prefetchLazyComponent(app.component, remoteRegistryKey)}
                              onMouseLeave={() => cancelPrefetchLazyComponent(app.component, remoteRegistryKey)}
                              onBlur={() => cancelPrefetchLazyComponent(app.component, remoteRegistryKey)}
                            >
                              <span className="sp-home-app-icon">{createIcon(app.icon || 'AppstoreOutlined')}</span>
                              <span>{appLabel(app)}</span>
                            </a>
                          );
                        })}
                    </div>
                    {!group.paths.some((path) => appMap.has(path)) && (
                      <p className="sp-home-muted">
                        {t('home.groupEmpty', '此分组暂无当前角色可访问的应用，请在配置应用分组中添加。')}
                      </p>
                    )}
                  </section>
                ))}

              {recommendedApps.length === 0 &&
                (!includePersonalGroups || groups.length === 0) &&
                !prefs.isError &&
                !prefs.isLoading && (
                  <Empty
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description={t('home.empty', '把常用应用放在这里，按工作习惯自由分组。')}
                  >
                    {actions([
                      {
                        key: 'addApps',
                        sort: 0,
                        type: 'primary',
                        disabled: !prefs.data,
                        text: t('home.addApps', '添加常用应用'),
                        onClick: () => setEditingApps(true),
                      },
                    ])}
                  </Empty>
                )}
            </Spin>
          </section>
        );
      },
    }),
    [
      availablePathSet,
      locale,
      t,
      unread,
      busy,
      markRead,
      setOpen,
      inbox.data,
      inbox.isLoading,
      inbox.isError,
      inbox.refetch,
      selected,
      prefs.data,
      prefs.isError,
      prefs.isLoading,
      prefs.refetch,
      user.isLoading,
      appMap,
      apps,
      favorites,
      groups,
      navigate,
      remoteRegistryKey,
      appLabel,
    ],
  );

  const portalContext = useMemo(
    () => ({
      locale,
      t,
      tenantId: scope[0],
      workspaceName: workspace,
      userDisplayName: username,
      navigate: (path: string) => navigate(path),
      routes: apps.map((app) => ({
        path: app.path,
        label: app.label,
        title: app.title,
        icon: app.icon,
        component: app.component,
      })),
      remoteRegistryKey,
      onOpenSearch: () => window.dispatchEvent(new Event('sp-open-search')),
      onOpenNotifications: () => setOpen(true),
      onOpenHomePreferences: () => setEditingApps(true),
      hostSlots,
      loadRemoteWidget: async (spec: string) => {
        const remoteName = spec.split('/')[0]?.trim();
        const registered = getInstance()?.options?.remotes?.some((remote) => remote.name === remoteName);
        if (remoteName && !registered) {
          return null;
        }
        return loadDynamicPluginRemote<{default: PortalWidgetRenderer}>(spec);
      },
    }),
    [locale, t, scope, workspace, username, navigate, apps, remoteRegistryKey, setOpen, hostSlots],
  );

  return (
    <main className="sp-home" style={style} tabIndex={0} aria-label={t('menu.home', '首页')}>
      {portalError && (
        <div style={{padding: '16px 24px 0'}}>
          <Alert
            type="error"
            showIcon
            title={portalError}
            action={actions([
              {
                key: 'retryPortal',
                sort: 0,
                size: 'small',
                text: t('portal.action.retry', '重试'),
                onClick: () => loadPortal(),
              },
            ])}
          />
        </div>
      )}

      <Spin spinning={portalLoading && !bundle} delay={150}>
        {bundle ? (
          <PortalRenderer
            bundle={bundle}
            context={portalContext}
            switching={switchingPortal}
            savingOverlay={savingOverlay}
            onSwitchPortal={handleSwitchPortal}
            onSavePersonalOverlay={handleSaveOverlay}
            onResetPersonalOverlay={handleResetOverlay}
            onOpenManage={
              (bundle.capabilities?.manageView ?? bundle.canManage) ? () => navigate('/portal/manage') : undefined
            }
          />
        ) : (
          !portalLoading && !portalError && <Empty style={{marginTop: 64}} />
        )}
      </Spin>

      {editingApps && prefs.data && (
        <Suspense fallback={<Spin />}>
          <HomeEditor
            initial={prefs.data}
            options={apps.map((app) => ({label: appLabel(app), value: app.path}))}
            saving={prefs.saving}
            onSave={prefs.save}
            onClose={() => setEditingApps(false)}
          />
        </Suspense>
      )}
    </main>
  );
}
