import {useAppearance} from '@/appearance/useAppearance';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import TableActions from '@simplepoint/components/Table/Actions';
import {
  CloseOutlined,
  CloseCircleOutlined,
  DeleteOutlined,
  MenuFoldOutlined,
  MenuUnfoldOutlined,
  MoreOutlined,
  ReloadOutlined,
  VerticalLeftOutlined,
  VerticalRightOutlined
} from '@simplepoint/shared/types/icon';
import {Alert, App as AntApp, Breadcrumb, Button, Drawer, Dropdown, Layout, Menu, Skeleton, Tabs} from 'antd';
import type {MenuProps, TabsProps} from 'antd';
import {DndContext, PointerSensor, useSensor, closestCenter} from '@dnd-kit/core';
import type {DragEndEvent} from '@dnd-kit/core';
import {SortableContext, horizontalListSortingStrategy, useSortable, arrayMove} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import {createIcon} from '@simplepoint/shared/types/icon';
import {buildSideNavigation} from "@/hooks/routes";
import {useLocation, useNavigate} from "react-router";
import {findRouteChainByPath, flattenRoutes, getRouteKey, RouteInfo} from "@/store/routes";
import {menuSyncIdentity} from '@/store/routes/identity';
import {aboutMeItem, HeaderLogo, HeaderSearchBar, RoleSwitcherTop, TenantSwitcherTop, WorkspaceTools, toolsSwitcherGroupItem} from "@/layouts/navigation-bar/top-bar.tsx";
import {useI18n} from "@/layouts/i18n/useI18n.ts";
import MenuSearchModal from "@/layouts/navigation-bar/menu-search-modal.tsx";
import {TabPanels} from './TabPanels';
import {NavigationGuardContext} from './NavigationGuard';
import {closeTargets} from './tabCache';
import {useReleaseUpdate} from './useReleaseUpdate';
import {useResponsiveSider} from './useResponsiveSider';
import {useCurrentTenantProfile, useCurrentTenants} from '@/fetches/tenants.ts';
import {getTenantId} from '@/store/tenant.ts';
import {
  DASHBOARD_PATH,
  migrateLegacyAiWorkspacePath,
  migrateLegacyAiWorkspaceTabs,
  resolveLegacyAiWorkspaceTarget,
} from '@/components/legacyAiWorkspace';
import {isWorkflowEntryLocation, migrateWorkflowLocation, migrateWorkflowTabs, resolveWorkflowTargets} from '@/components/legacyWorkflow';

const {Header, Content, Footer, Sider} = Layout;
const MAX_VISIBLE_TABS = 10;
const CURRENT_YEAR = new Date().getFullYear();

import {pageRoutePath as normalizeRoutePath, pageTabIdentity, pageViewSelection} from '@simplepoint/shared/page/viewIdentity';

interface DraggableTabNodeProps extends React.HTMLAttributes<HTMLDivElement> {
  'data-node-key': string;
}

interface NavigationTab {
  key: string;
  location: string;
  label: React.ReactNode;
  closable?: boolean;
}

const DraggableTabNode: React.FC<DraggableTabNodeProps> = ({className, ...props}) => {
  const {attributes, listeners, setNodeRef, transform, transition, isDragging} = useSortable({
    id: props['data-node-key'],
  });
  const style: React.CSSProperties = {
    ...props.style,
    transform: CSS.Translate.toString(transform),
    transition,
    zIndex: isDragging ? 1 : 0,
    cursor: isDragging ? 'grabbing' : 'grab',
  };
  return <div ref={setNodeRef} style={style} {...attributes} {...listeners} {...props} className={className} />;
};

const NavigateBar: React.FC<{
  children?: React.ReactElement;
  data?: Array<RouteInfo>;
  availablePaths?: ReadonlySet<string>;
  remoteRegistryKey?: string;
}> = ({children, data, availablePaths, remoteRegistryKey}) => {
  const [collapsed, setCollapsed, narrow] = useResponsiveSider();
  const navigate = useNavigate();
  const navigatePath = useCallback((path: string) => {
    void navigate(path);
  }, [navigate]);
  const location = useLocation();
  const {t} = useI18n();
  const {modal} = AntApp.useApp();
  const updateAvailable = useReleaseUpdate();
  const guardedTabs = useRef(new Set<string>());
  const onGuardChange = useCallback((key: string, blocked: boolean) => {
    if (blocked) guardedTabs.current.add(key);
    else guardedTabs.current.delete(key);
  }, []);
  const confirmDiscard = useCallback((keys: string[]) => {
    if (!keys.some(key => guardedTabs.current.has(key))) return Promise.resolve(true);
    return new Promise<boolean>(resolve => {
      modal.confirm({
        title: t('nav.unsavedTitle', '确认离开编辑页面'),
        content: t('nav.unsavedContent', '页面中有打开的编辑器或未完成的操作，继续可能丢失未保存内容。是否继续？'),
        onOk: () => resolve(true),
        onCancel: () => resolve(false),
      });
    });
  }, [modal, t]);
  const confirmWorkspaceChange = useCallback(() => confirmDiscard([...guardedTabs.current]), [confirmDiscard]);
  useEffect(() => {
    const handler = (event: BeforeUnloadEvent) => {
      if (!guardedTabs.current.size) return;
      event.preventDefault();
      event.returnValue = '';
    };
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, []);
  const [activeTenantId, setActiveTenantId] = useState<string | undefined>(() => getTenantId());
  const {data: currentTenants} = useCurrentTenants();
  const activeTenant = currentTenants?.find(tenant => tenant.tenantId === activeTenantId);
  const tenantMenuEnabled = !!activeTenant && activeTenant.tenantType !== 'PLATFORM' && activeTenant.tenantType !== 'SYSTEM';
  const {data: currentTenantProfile} = useCurrentTenantProfile(activeTenantId, tenantMenuEnabled);

  useEffect(() => {
    const handler = (event: Event) => {
      setActiveTenantId((event as CustomEvent<string | undefined>).detail ?? getTenantId());
    };
    window.addEventListener('sp-set-tenant', handler as EventListener);
    return () => window.removeEventListener('sp-set-tenant', handler as EventListener);
  }, []);

  // 侧边栏宽度拖动调整，按用户隔离持久化
  const SIDER_MIN = 140;
  const SIDER_MAX = 480;
  const SIDER_DEFAULT = 240;
  const getSiderStorageKey = () => {
    try {
      const raw = sessionStorage.getItem('sp.userinfo');
      if (raw) {
        const info = JSON.parse(raw) as Record<string, unknown>;
        const id = info?.sub ?? info?.id ?? info?.username ?? info?.preferred_username;
        if (id != null) return `sp.sider.width.${String(id)}`;
      }
    } catch { /* ignore */ }
    return 'sp.sider.width.anonymous';
  };
  const [siderWidth, setSiderWidth] = useState<number>(() => {
    try {
      const v = Number(localStorage.getItem(getSiderStorageKey()));
      if (v >= SIDER_MIN && v <= SIDER_MAX) return v;
    } catch { /* ignore */ }
    return SIDER_DEFAULT;
  });
  const isResizingRef = useRef(false);
  const startXRef = useRef(0);
  const startWidthRef = useRef(siderWidth);

  const onResizeHandleMouseDown = useCallback((e: React.MouseEvent) => {
    e.preventDefault();
    isResizingRef.current = true;
    startXRef.current = e.clientX;
    startWidthRef.current = siderWidth;

    const onMouseMove = (ev: MouseEvent) => {
      if (!isResizingRef.current) return;
      const next = Math.min(SIDER_MAX, Math.max(SIDER_MIN, startWidthRef.current + ev.clientX - startXRef.current));
      setSiderWidth(next);
    };
    const onMouseUp = (ev: MouseEvent) => {
      if (!isResizingRef.current) return;
      isResizingRef.current = false;
      const final = Math.min(SIDER_MAX, Math.max(SIDER_MIN, startWidthRef.current + ev.clientX - startXRef.current));
      setSiderWidth(final);
      try { localStorage.setItem(getSiderStorageKey(), String(final)); } catch { /* ignore */ }
      document.removeEventListener('mousemove', onMouseMove);
      document.removeEventListener('mouseup', onMouseUp);
      document.body.style.cursor = '';
      document.body.style.userSelect = '';
    };
    document.addEventListener('mousemove', onMouseMove);
    document.addEventListener('mouseup', onMouseUp);
    document.body.style.cursor = 'col-resize';
    document.body.style.userSelect = 'none';
  }, [siderWidth]);

  const {appearance, resolvedMode} = useAppearance();
  const workspaceStyle = appearance.preset === 'google';
  const drawerNavigation = workspaceStyle && narrow;

  // Ctrl+K 菜单搜索
  const [searchOpen, setSearchOpen] = useState(false);
  useEffect(() => {
    const onKeydown = (e: KeyboardEvent) => {
      if ((e.metaKey || e.ctrlKey) && e.key === 'k') {
        e.preventDefault();
        setSearchOpen(prev => !prev);
      }
    };
    const onOpenSearch = () => setSearchOpen(true);
    window.addEventListener('keydown', onKeydown);
    window.addEventListener('sp-open-search', onOpenSearch);
    return () => {
      window.removeEventListener('keydown', onKeydown);
      window.removeEventListener('sp-open-search', onOpenSearch);
    };
  }, []);

  const STORAGE_KEY = 'sp.nav.tabs';
  const routesReady = data !== undefined;
  const routeData = useMemo(() => data ?? [], [data]);
  // 统一拍平叶子菜单，供后续映射复用
  const leafNodes = useMemo(() => flattenRoutes(routeData), [routeData]);
  const legacyAiWorkspaceTarget = useMemo(
    () => resolveLegacyAiWorkspaceTarget(routeData),
    [routeData],
  );
  const workflowTargets = useMemo(() => resolveWorkflowTargets(routeData), [routeData]);

  // 补充：对未在菜单中的内部路由，提供固定的名称与图标
  const extraTabs = useMemo(() => ([
    { path: '/dashboard', label: t('menu.home', '首页'), icon: 'HomeOutlined' },
    { path: '/profile', label: t('menu.profile', '个人资料'), icon: 'UserOutlined' },
    { path: '/settings', label: t('menu.settings', '系统设置'), icon: 'SettingOutlined' },
    { path: '/tenant', label: t('menu.tenantHome', '租户主页'), icon: 'HomeOutlined' },
  ]), [t]);

  // 根据菜单构建 path -> label 映射（复用 leafNodes + extras）
  const pathLabelMap = useMemo(() => {
    const map = new Map<string, string>();
    leafNodes.forEach((n) => {
      if (n.path) map.set(n.path, t(n.title || '', n.label || n.title || n.path!));
    });
    extraTabs.forEach(it => map.set(it.path, it.label));
    return map;
  }, [leafNodes, extraTabs, t]);

  // 构建 path -> 图标 的映射（复用 leafNodes + extras）
  const pathIconMap = useMemo(() => {
    const map = new Map<string, React.ReactNode>();
    leafNodes.forEach((n) => {
      if (n?.path && n?.icon) {
        map.set(n.path, createIcon(n.icon));
      }
    });
    extraTabs.forEach(it => map.set(it.path, createIcon(it.icon)));
    return map;
  }, [leafNodes, extraTabs]);

  // 构建 path -> 图标名 的映射（用于持久化）（复用 leafNodes + extras）
  const pathIconNameMap = useMemo(() => {
    const map = new Map<string, string>();
    leafNodes.forEach((n) => {
      if (n?.path && typeof n?.icon === 'string') {
        map.set(n.path, n.icon);
      }
    });
    extraTabs.forEach(it => map.set(it.path, it.icon));
    return map;
  }, [leafNodes, extraTabs]);

  // 从本地存储读取上次的标签文本，作为名称降级来源
  const storedLabelMap = useMemo(() => {
    const map = new Map<string, string>();
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Array<{ key: string; label: string; icon?: string }>;
        if (Array.isArray(parsed)) {
          parsed.forEach(it => {
            if (it?.key) map.set(it.key, it.label || it.key);
          });
        }
      }
    } catch (e) { console.warn('[nav] Failed to read stored tab labels:', e);
    }
    return map;
  }, []);

  // 从本地存储读取上次的图标名，作为图标降级来源
  const storedIconMap = useMemo(() => {
    const map = new Map<string, string>();
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Array<{ key: string; icon?: string }>;
        if (Array.isArray(parsed)) {
          parsed.forEach(it => {
            if (it?.key && it?.icon) map.set(it.key, it.icon);
          });
        }
      }
    } catch (e) { console.warn('[nav] Failed to read stored tab icons:', e);
    }
    return map;
  }, []);

  // 生成包含图标的标签
  const getTabLabel = useCallback((path: string): React.ReactNode => {
    const route = normalizeRoutePath(path);
    const icon = pathIconMap.get(route) ?? (storedIconMap.get(path) ? createIcon(storedIconMap.get(path)!) : undefined);
    const text = pathLabelMap.get(route) ?? storedLabelMap.get(route) ?? storedLabelMap.get(path) ?? route;
    const detail = pageViewSelection(path).state !== 'none';
    return (
      <span className="nb-tab-label">
        {icon ? <span className="anticon nb-tab-label-icon">{icon}</span> : null}
        <span>{text}{detail ? ` · ${t('nav.detailView', '详情')}` : ''}</span>
      </span>
    );
  }, [pathIconMap, pathLabelMap, storedLabelMap, storedIconMap, t]);

  const getDashboardTab = useCallback(() => ({
    key: DASHBOARD_PATH,
    location: DASHBOARD_PATH,
    label: getTabLabel(DASHBOARD_PATH),
    closable: false
  }), [getTabLabel]);

  // 统一持久化 tabs 到本地存储（debounced to reduce writes during rapid navigation）
  const persistTimerRef = useRef<ReturnType<typeof setTimeout> | undefined>(undefined);
  const persistTabs = useCallback((arr: NavigationTab[]) => {
    clearTimeout(persistTimerRef.current);
    persistTimerRef.current = setTimeout(() => {
      try {
        const simple = arr.map(t => {
          const labelText = (
            pathLabelMap.get(normalizeRoutePath(t.key)) ??
            storedLabelMap.get(t.key) ??
            (typeof t.label === 'string' ? t.label : undefined) ??
            t.key
          );
          const iconName = pathIconNameMap.get(normalizeRoutePath(t.key)) ?? storedIconMap.get(t.key);
          return {
            key: t.key,
            location: t.location,
            label: labelText,
            icon: iconName,
            closable: t.closable !== false
          };
        });
        localStorage.setItem(STORAGE_KEY, JSON.stringify(simple));
      } catch (e) { console.warn('[nav] Failed to persist tabs:', e); }
    }, 300);
  }, [pathLabelMap, storedLabelMap, pathIconNameMap, storedIconMap]);
  useEffect(() => () => clearTimeout(persistTimerRef.current), []);

  // 规范化 tabs：去重、dashboard 固定在首位且不可关闭
  const normalizeTabs = useCallback((input: NavigationTab[]) => {
    const normalized = input.map(t => {
      const route = normalizeRoutePath(t.key || t.location);
      const preserved = normalizeRoutePath(t.location) === route ? t.location : t.key;
      const normalizedKey = pageTabIdentity(preserved);
      // 根路由只负责重定向到 Dashboard，不应成为一个独立页签。
      // 同时迁移旧版本已持久化的根页签和 AI Workspace 页签。
      const rootNormalizedKey = route === '/' ? DASHBOARD_PATH : normalizedKey;
      return {
        ...t,
        key: rootNormalizedKey,
        location: route === '/' ? DASHBOARD_PATH : preserved,
      };
    });
    const out = migrateWorkflowTabs(migrateLegacyAiWorkspaceTabs(
      normalized,
      legacyAiWorkspaceTarget,
      routesReady,
    ), workflowTargets, routesReady).map(tab => ({...tab, label: getTabLabel(tab.key)}));
    const dashboardTab = getDashboardTab();
    const filtered = out.filter(t => t.key !== DASHBOARD_PATH);
    return [dashboardTab, ...filtered];
  }, [getDashboardTab, getTabLabel, legacyAiWorkspaceTarget, workflowTargets, routesReady]);

  // 普通查询仍复用资源页签；显式版本化视图身份独立保留，不能替换来源编辑器。
  const getCurrentLocation = useCallback(
    () => migrateWorkflowLocation(`${migrateLegacyAiWorkspacePath(normalizeRoutePath(location.pathname || '/'),
      legacyAiWorkspaceTarget, routesReady)}${location.search || ''}${location.hash || ''}`, workflowTargets, routesReady),
    [legacyAiWorkspaceTarget, workflowTargets, routesReady, location.pathname, location.hash, location.search],
  );
  const getCurrentPath = useCallback(() => pageTabIdentity(getCurrentLocation()), [getCurrentLocation]);

  // 页签状态：key 使用路由 path
  const [tabs, setTabs] = useState<NavigationTab[]>(() => {
    try {
      const raw = localStorage.getItem(STORAGE_KEY);
      if (raw) {
        const parsed = JSON.parse(raw) as Array<{ key: string; location?: string; label: string; closable?: boolean }>;
        if (Array.isArray(parsed)) {
          const base = parsed.map(t => ({
            key: pageTabIdentity(t.key),
            location: t.location || t.key,
            label: getTabLabel(t.key),
            closable: t.closable ?? true,
          }));
          return normalizeTabs(base);
        }
      }
    } catch (e) { console.warn('[nav] Failed to restore tabs from storage:', e);
    }
    return normalizeTabs([getDashboardTab()]);
  });

  // 工作空间拥有独立的菜单、权限和页面状态。切换工作空间时将现有 Tab
  // 视为全部关闭，立即卸载缓存页面，避免旧租户状态泄漏到新上下文。
  const tabWorkspaceRef = useRef<string | undefined>(activeTenantId);
  useEffect(() => {
    const handleWorkspaceChange = (event: Event) => {
      const nextTenantId = (event as CustomEvent<string | undefined>).detail ?? getTenantId();
      const previousTenantId = tabWorkspaceRef.current;
      if ((previousTenantId ?? '') === (nextTenantId ?? '')) return;
      tabWorkspaceRef.current = nextTenantId;
      clearTimeout(persistTimerRef.current);
      try {
        localStorage.removeItem(STORAGE_KEY);
      } catch (error) {
        console.warn('[nav] Failed to clear tabs after workspace switch:', error);
      }
      const onlyDashboard = [getDashboardTab()];
      setTabs(onlyDashboard);
      persistTabs(onlyDashboard);
      setSearchOpen(false);
      // On first sign-in keep the requested URL for the authorized route check below.
      if (previousTenantId) window.setTimeout(() => navigate(DASHBOARD_PATH, {replace: true}), 0);
    };
    window.addEventListener('sp-set-tenant', handleWorkspaceChange as EventListener);
    return () => window.removeEventListener('sp-set-tenant', handleWorkspaceChange as EventListener);
  }, [getDashboardTab, navigate, persistTabs]);

  // 已授权菜单允许从 URL 创建首个页签。页签缓存可能尚未写入或已被清理，
  // 不能据此把合法业务地址重定向到首页；页签存储本身不授予访问权限。
  const initialSynced = useRef(false);
  useEffect(() => {
    if (initialSynced.current || !routesReady) return;
    const requested = normalizeRoutePath(location.pathname || '/');
    const current = getCurrentPath();
    if (requested !== normalizeRoutePath(current)) {
      void navigate(getCurrentLocation(), {replace: true});
      initialSynced.current = true;
      return;
    }
    const exists = tabs.some(t => t.key === current);
    const menuEntry = leafNodes.some(route => route.path === normalizeRoutePath(current) && !route.disabled);
    const shellEntry = extraTabs.some(tab => tab.path === requested);
    if (!exists && !shellEntry && !menuEntry && !isWorkflowEntryLocation(getCurrentLocation(), workflowTargets)) {
      const target = tabs[0]?.key || DASHBOARD_PATH;
      if (target && target !== current) void navigate(target, {replace: true});
    }
    initialSynced.current = true;
  }, [tabs, getCurrentPath, getCurrentLocation, workflowTargets, leafNodes, extraTabs, location.pathname, navigate, routesReady]);

  // 菜单变化时，用最新映射更新已有标签文字，并保持 dashboard 固定首位
  useEffect(() => {
    setTabs(prev => {
      const next = normalizeTabs(prev.map(t => ({...t, label: getTabLabel(t.key)})));
      persistTabs(next);
      return next;
    });
  }, [getTabLabel, normalizeTabs, persistTabs]);

  // 路由变化时，自动把当前路由加入页签，并持久化
  useEffect(() => {
    if (!routesReady) return;
    const path = getCurrentPath();
    if (!path) return;
    const currentLocation = getCurrentLocation();

    setTabs(prev => {
      // 首次加载且当前路径不在 tabs 中：不新增，等待上面的初始跳转
      if (!initialSynced.current && !prev.some(t => t.key === path)) {
        return prev;
      }
      const exists = prev.some(t => t.key === path);
      const next = exists
        ? prev.map(tab => tab.key === path ? {...tab, location: currentLocation} : tab)
        : [...prev, {
            key: path,
            location: currentLocation,
            label: getTabLabel(path),
            closable: path !== DASHBOARD_PATH,
          }];
      const normalized = normalizeTabs(next);
      persistTabs(normalized);
      return normalized;
    });
  }, [getCurrentLocation, getCurrentPath, getTabLabel, normalizeTabs, persistTabs, routesReady]);

  const activeKey = getCurrentPath();
  const activeMenuChain = useMemo(
    () => findRouteChainByPath(routeData, normalizeRoutePath(activeKey)),
    [activeKey, routeData],
  );

  // Keep the bar predictable: the first nine tabs stay stable and the tenth
  // slot follows the active tab when it comes from the overflow menu.
  const {visibleTabs, overflowTabs} = useMemo(() => {
    if (tabs.length <= MAX_VISIBLE_TABS) {
      return {visibleTabs: tabs, overflowTabs: [] as NavigationTab[]};
    }
    const activeIndex = tabs.findIndex(tab => tab.key === activeKey);
    const nextVisible = activeIndex >= MAX_VISIBLE_TABS
      ? [...tabs.slice(0, MAX_VISIBLE_TABS - 1), tabs[activeIndex]]
      : tabs.slice(0, MAX_VISIBLE_TABS);
    const visibleKeys = new Set(nextVisible.map(tab => tab.key));
    return {
      visibleTabs: nextVisible,
      overflowTabs: tabs.filter(tab => !visibleKeys.has(tab.key)),
    };
  }, [activeKey, tabs]);

  // 面包屑 items：放在 Header Logo 后面，只显示菜单路径链（无首页图标）
  const breadcrumbItems = useMemo(() => {
    if (!activeMenuChain || activeMenuChain.length === 0) return [];
    return activeMenuChain.map(menu => ({
      title: t(menu.title || '', menu.label || menu.title || ''),
    }));
  }, [activeMenuChain, t]);

  // Tab 拖拽排序
  const tabDndSensor = useSensor(PointerSensor, {activationConstraint: {distance: 8}});
  const handleTabDragEnd = useCallback(({active, over}: DragEndEvent) => {
    if (!over || active.id === over.id) return;
    setTabs(prev => {
      const oldIdx = prev.findIndex(t => t.key === String(active.id));
      const newIdx = prev.findIndex(t => t.key === String(over.id));
      if (oldIdx < 0 || newIdx < 0) return prev;
      // dashboard 固定在首位，不允许拖到其前面
      if (newIdx === 0) return prev;
      const next = arrayMove(prev, oldIdx, newIdx);
      persistTabs(next);
      return next;
    });
  }, [persistTabs]);

  const renderTabBar = useCallback<NonNullable<TabsProps['renderTabBar']>>(
    (tabBarProps, DefaultTabBar) => (
      <DndContext sensors={[tabDndSensor]} onDragEnd={handleTabDragEnd} collisionDetection={closestCenter}>
        <SortableContext items={visibleTabs.map(t => t.key)} strategy={horizontalListSortingStrategy}>
          <DefaultTabBar {...tabBarProps}>
            {(node) => (
              <DraggableTabNode {...(node.props as DraggableTabNodeProps)} key={node.key ?? undefined} />
            )}
          </DefaultTabBar>
        </SortableContext>
      </DndContext>
    ),
    [tabDndSensor, handleTabDragEnd, visibleTabs]
  );
  const selectedMenuKeys = useMemo(() => {
    const current = activeMenuChain[activeMenuChain.length - 1];
    const key = getRouteKey(current);
    return key ? [key] : [];
  }, [activeMenuChain]);

  // 侧边菜单 items（must be declared before onMenuOpenChange which references it）
  const sideMenuItems = useMemo(
    () => buildSideNavigation(navigatePath, routeData, remoteRegistryKey).items,
    [navigatePath, remoteRegistryKey, routeData],
  );

  // Menu open keys: fully user-controlled after initial sync from active route
  const [openMenuKeys, setOpenMenuKeys] = useState<string[]>([]);
  const lastSyncedMenu = useRef<string>('');

  // When active route changes (tab switch, navigation), sync open keys to match new route
  useEffect(() => {
    const chainKeys = activeMenuChain.slice(0, -1).map(menu => getRouteKey(menu)).filter((k): k is string => !!k);
    const identity = menuSyncIdentity(activeKey, chainKeys);
    if (identity !== lastSyncedMenu.current) {
      lastSyncedMenu.current = identity;
      setOpenMenuKeys(chainKeys);
    }
  }, [activeKey, activeMenuChain]);

  const onMenuOpenChange = useCallback((keys: string[]) => {
    // Accordion: when a new top-level key is opened, close other top-level keys
    const topLevelKeys = (sideMenuItems ?? []).map((item) => item?.key).filter((k): k is string => !!k);
    const prevTopLevel = openMenuKeys.filter(k => topLevelKeys.includes(k));
    const newTopLevel = keys.filter(k => topLevelKeys.includes(k) && !prevTopLevel.includes(k));
    if (newTopLevel.length > 0) {
      const keepTopLevel = newTopLevel[newTopLevel.length - 1];
      setOpenMenuKeys(keys.filter(k => !topLevelKeys.includes(k) || k === keepTopLevel));
    } else {
      setOpenMenuKeys(keys);
    }
  }, [sideMenuItems, openMenuKeys]);

  const onTabChange = useCallback((key: string) => {
    if (key) {
      const tab = tabs.find(item => item.key === key);
      void navigate(tab?.location || key);
    }
  }, [navigate, tabs]);

  const onTabEdit = useCallback((targetKey: React.MouseEvent | React.KeyboardEvent | string, action: 'add' | 'remove') => {
    if (action !== 'remove' || typeof targetKey !== 'string') return;
    void (async () => {
      if (!await confirmDiscard([targetKey])) return;
      // 基于当前 tabs 计算下一状态与应跳转的 fallbackKey，避免在 setState 回调内直接 navigate
      const prevTabs = tabs;
      const idx = prevTabs.findIndex(t => t.key === targetKey);
      if (idx === -1) return;
      const nextTabs = prevTabs.filter(t => t.key !== targetKey);
      const fallbackKey = targetKey === activeKey
        ? (nextTabs[idx - 1]?.key || nextTabs[idx]?.key || nextTabs[0]?.key || DASHBOARD_PATH)
        : undefined;
      const normalized = normalizeTabs(nextTabs);
      setTabs(normalized);
      persistTabs(normalized);
      if (fallbackKey) {
        // 延后到提交后再跳转，避免在渲染其他组件时更新 HashRouter
        window.setTimeout(() => void navigate(nextTabs.find(tab => tab.key === fallbackKey)?.location || fallbackKey), 0);
      }
    })();
  }, [tabs, activeKey, navigate, normalizeTabs, persistTabs, confirmDiscard]);

  // 右键菜单：刷新、批量关闭和清除缓存

  const onContextMenuClick = useCallback(async ({key}: { key: string }) => {
    if (!await confirmDiscard(closeTargets(tabs, getCurrentPath(), key))) return;
    if (key === 'refresh') {
      const path = getCurrentPath();
      try {
        // 异步派发，避免同步事件引起的链式更新
        window.setTimeout(() => {
          try {
            window.dispatchEvent(new CustomEvent('sp-refresh-route', {detail: {path}}));
          } catch {
            // Route refresh broadcast is advisory.
          }
        }, 0);
      } catch {
        // Scheduling refresh is best-effort.
      }
      return;
    }
    if (key === 'closeLeft' || key === 'closeRight') {
      setTabs(prev => {
        const current = getCurrentPath();
        const idx = prev.findIndex(t => t.key === current);
        if (idx === -1) return prev;
        const filtered = prev.filter((t, i) => {
          if (t.key === current) return true; // always keep current active
          if (t.closable === false) return true; // respect non-closable (dashboard)
          return key === 'closeLeft' ? i >= idx : i <= idx;
        });
        const normalized = normalizeTabs(filtered);
        persistTabs(normalized);
        return normalized;
      });
      return;
    }
    if (key === 'closeOthers') {
      setTabs(prev => {
        const current = getCurrentPath();
        const filtered = prev.filter(tab => tab.key === current || tab.closable === false);
        const normalized = normalizeTabs(filtered);
        persistTabs(normalized);
        return normalized;
      });
      return;
    }
    if (key === 'clear' || key === 'closeAll') {
      try {
        localStorage.removeItem(STORAGE_KEY);
      } catch (e) {
        console.warn('[nav] Failed to clear tab storage:', e);
      }
      const onlyDashboard = [getDashboardTab()];
      setTabs(onlyDashboard);
      persistTabs(onlyDashboard);
      // 延后跳转，避免在当前渲染过程中触发 HashRouter 同步更新
      window.setTimeout(() => navigate(DASHBOARD_PATH), 0);
    }
  }, [getCurrentPath, normalizeTabs, persistTabs, getDashboardTab, navigate, confirmDiscard, tabs]);

  const contextMenu = useMemo<MenuProps>(() => ({
    items: [
      {key: 'refresh', label: t('nav.refresh', '刷新当前页'), icon: <ReloadOutlined/>},
      {key: 'closeLeft', label: t('nav.closeLeft', '关闭左侧全部'), icon: <VerticalLeftOutlined/>},
      {key: 'closeRight', label: t('nav.closeRight', '关闭右侧全部'), icon: <VerticalRightOutlined/>},
      {key: 'closeOthers', label: t('nav.closeOthers', '关闭其他'), icon: <CloseOutlined/>},
      {type: 'divider' as const},
      {key: 'clear', label: t('nav.clear', '清除缓存'), icon: <DeleteOutlined/>},
      {key: 'closeAll', label: t('nav.closeAll', '关闭全部'), icon: <CloseCircleOutlined/>},
    ],
    onClick: info => {
      void onContextMenuClick(info);
    },
  }), [onContextMenuClick, t]);

  const overflowTabMenu = useMemo<MenuProps>(() => ({
    items: overflowTabs.map(tab => ({
      key: tab.key,
      label: (
        <span className="nb-tabs-overflow-menu-label">
          <span className="nb-tabs-overflow-menu-title">{tab.label}</span>
          {tab.closable !== false ? (
            <Button
              type="text"
              size="small"
              className="nb-tabs-overflow-close"
              icon={<CloseOutlined />}
              title={t('nav.closeTab', '关闭页签')}
              aria-label={t('nav.closeTab', '关闭页签')}
              onPointerDown={event => event.stopPropagation()}
              onClick={event => {
                event.stopPropagation();
                onTabEdit(tab.key, 'remove');
              }}
            />
          ) : null}
        </span>
      ),
    })),
    onClick: ({key}) => onTabChange(String(key)),
  }), [onTabChange, onTabEdit, overflowTabs, t]);

  const overflowTabTrigger = overflowTabs.length > 0 ? (
    <Dropdown
      menu={overflowTabMenu}
      trigger={['hover', 'click']}
      mouseEnterDelay={0.12}
      mouseLeaveDelay={0.25}
      overlayClassName="nb-tabs-overflow-dropdown"
    >
      <Button
        type="text"
        className="nb-tabs-overflow-trigger"
        icon={<MoreOutlined />}
        aria-label={t('nav.moreTabs', '还有 {count} 个页签', {count: overflowTabs.length})}
        title={t('nav.moreTabs', '还有 {count} 个页签', {count: overflowTabs.length})}
      >
        <span className="nb-tabs-overflow-count">{overflowTabs.length}</span>
      </Button>
    </Dropdown>
  ) : null;

  const searchableTabs = useMemo(() => tabs.map(tab => ({
    path: tab.key,
    label: (pathLabelMap.get(normalizeRoutePath(tab.key)) ?? storedLabelMap.get(tab.key) ?? normalizeRoutePath(tab.key))
      + (pageViewSelection(tab.key).state !== 'none' ? ` · ${t('nav.detailView', '详情')}` : ''),
    icon: pathIconNameMap.get(normalizeRoutePath(tab.key)) ?? storedIconMap.get(tab.key),
  })), [pathIconNameMap, pathLabelMap, storedIconMap, storedLabelMap, tabs, t]);

  const onSearchNavigate = useCallback((path: string) => {
    const openedTab = tabs.find(tab => tab.key === pageTabIdentity(path));
    void navigate(openedTab?.location || path);
  }, [navigate, tabs]);

  // 顶部菜单 items 缓存（右：工具+头像）
  const topRightItems = useMemo(() => [
    ...(workspaceStyle ? [] : [toolsSwitcherGroupItem()]),
    aboutMeItem(navigatePath, {
      enabled: tenantMenuEnabled,
      editable: currentTenantProfile?.profileEditable === true,
      resourceManageable: currentTenantProfile?.resourceManageable === true,
      packageManageable: currentTenantProfile?.packageManageable === true,
    }),
  ], [currentTenantProfile?.profileEditable, currentTenantProfile?.resourceManageable, currentTenantProfile?.packageManageable, navigatePath, tenantMenuEnabled, workspaceStyle]);

  const search = <div className="nb-header-search"><HeaderSearchBar onOpen={() => setSearchOpen(true)}/></div>;
  const navigationLabel = t('menu.search.hint.navigate', '导航');
  const sideMenu = sideMenuItems?.length ? (
    <Menu mode="inline" theme={resolvedMode} className="nb-sider-menu"
      items={sideMenuItems} selectedKeys={selectedMenuKeys}
      openKeys={collapsed && !drawerNavigation ? undefined : openMenuKeys}
      onOpenChange={keys => onMenuOpenChange(keys as string[])}
      onClick={drawerNavigation ? () => setCollapsed(true) : undefined}/>
  ) : <div style={{padding: collapsed && !drawerNavigation ? 8 : 16}}>
    <Skeleton active paragraph={{rows: 6}} title={false}/>
  </div>;

  return (
    <NavigationGuardContext.Provider value={confirmWorkspaceChange}>
    <Layout className={`nb-root ${resolvedMode === 'dark' ? 'theme-dark' : 'theme-light'}`} style={{ minHeight: '100vh' }}>
      <Header className="nb-header">
        <div className="nb-brand-tools" style={workspaceStyle && !narrow ? {width: collapsed ? undefined : siderWidth} : undefined}>
          {workspaceStyle && <Button type="text" className="nb-menu-toggle" aria-label={navigationLabel}
            title={navigationLabel} aria-expanded={!collapsed} onClick={() => setCollapsed(!collapsed)}
            icon={createIcon('MenuOutlined')}/>}
          <HeaderLogo navigate={navigate}/>
        </div>
        {workspaceStyle && search}
        <div className="nb-header-context">
          <TenantSwitcherTop/>
          <RoleSwitcherTop/>
        </div>
        {!workspaceStyle && breadcrumbItems.length > 0 && <div className="nb-header-breadcrumb">
          <Breadcrumb items={breadcrumbItems}/>
        </div>}
        {!workspaceStyle && search}
        {workspaceStyle && <WorkspaceTools/>}
        <Menu
          mode="horizontal"
          disabledOverflow={workspaceStyle}
          items={topRightItems}
          className="nb-top-menu nb-top-menu-right"
        />
      </Header>
      <Layout style={{ flex: 1, minHeight: 0, overflow: 'hidden' }}>
        {drawerNavigation ? <Drawer placement="left" title={navigationLabel} open={!collapsed}
          onClose={() => setCollapsed(true)} size="min(284px, 86vw)" rootClassName="nb-navigation-drawer">
          {sideMenu}
        </Drawer> : <Sider width={collapsed ? 80 : siderWidth} trigger={null} collapsible collapsed={collapsed} style={{ display: 'flex', flexDirection: 'column', overflow: 'hidden', position: 'relative' }}>
          {sideMenu}
          {!workspaceStyle && <Button
            type="text"
            icon={collapsed ? <MenuUnfoldOutlined/> : <MenuFoldOutlined/>}
            onClick={() => setCollapsed(!collapsed)}
            className="nb-sider-toggle"
            style={collapsed ? {justifyContent: 'center', padding: '0'} : undefined}
          >
            {!collapsed && <span>{t('nav.collapse', '收起')}</span>}
          </Button>}
          {!collapsed && (
            <div className="nb-sider-resize-handle" onMouseDown={onResizeHandleMouseDown} />
          )}
        </Sider>}
        <Layout className="nb-inner-layout">
          <Content className="nb-content-wrapper">
            <Dropdown trigger={["contextMenu"]} menu={contextMenu}>
              <div className="nb-tabs-bar">
                <Tabs
                  hideAdd
                  type="editable-card"
                  size="small"
                  items={visibleTabs}
                  activeKey={activeKey}
                  onChange={onTabChange}
                  onEdit={onTabEdit}
                  tabBarGutter={6}
                  tabBarExtraContent={overflowTabTrigger}
                  renderTabBar={renderTabBar}
                />
              </div>
            </Dropdown>
            <div className="nb-inner-content">
              {children ? (
                <TabPanels key={children.key} tabs={tabs} activeKey={activeKey} availablePaths={availablePaths} onGuardChange={onGuardChange}>
                  {children as React.ReactElement<{location?: string}>}
                </TabPanels>
              ) : null}
            </div>
          </Content>
          <Footer className="nb-footer">
            Simplepoint ©{CURRENT_YEAR} Created by Ymsl UED
          </Footer>
        </Layout>
      </Layout>
      <MenuSearchModal
        open={searchOpen}
        onClose={() => setSearchOpen(false)}
        menus={routeData}
        openTabs={searchableTabs}
        onNavigate={onSearchNavigate}
        t={t}
      />
      {updateAvailable && <Alert
        style={{position: 'fixed', right: 24, bottom: 24, zIndex: 1100, maxWidth: 'calc(100vw - 48px)'}}
        type="info" showIcon closable title={t('nav.updateAvailable', '有新版本可用')}
        description={t('nav.updateHint', '可以继续使用当前页面，完成编辑后再刷新更新。')}
        action={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{key: 'update', sort: 0,
          text: t('nav.updateNow', '刷新更新'), onClick: () => {
          void confirmWorkspaceChange().then(confirmed => {
            if (confirmed) window.location.reload();
          });
        }}]}/>}
      />}
    </Layout>
    </NavigationGuardContext.Provider>
  );
};

export default NavigateBar;
