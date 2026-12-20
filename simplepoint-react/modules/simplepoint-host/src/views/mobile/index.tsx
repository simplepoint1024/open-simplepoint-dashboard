import {useCurrentTenants} from '@/fetches/tenants';
import {useUserInfo} from '@/fetches/user';
import {useI18n} from '@/layouts/i18n/useI18n';
import GlobalCommandPalette from '@/layouts/navigation-bar/GlobalCommandPalette';
import {getRoleId} from '@/store/role';
import type {RouteInfo} from '@/store/routes';
import {getTenantId} from '@/store/tenant';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {
  AimOutlined,
  AuditOutlined,
  DesktopOutlined,
  FileTextOutlined,
  HomeOutlined,
  RobotOutlined,
  SearchOutlined,
} from '@simplepoint/shared/types/icon';
import {optimizedImageUrl} from '@simplepoint/shared/utils/imageUrl';
import {userDisplayName} from '@simplepoint/shared/utils/userIdentity';
import React, {useCallback, useEffect, useMemo, useRef, useState} from 'react';
import {useNavigate, useParams} from 'react-router';
import {MobileAiTab} from './MobileAiTab';
import {MobileApprovalsTab} from './MobileApprovalsTab';
import {MobileAttendanceTab} from './MobileAttendanceTab';
import {MobileContentTab} from './MobileContentTab';
import {MobileHomeTab} from './MobileHomeTab';
import {
  type MobileApprovalTask,
  type MobileContentItem,
  type MobileTabKey,
  type MobileTodayAttendance,
  fetchMobileApprovals,
  fetchMobileContentFeed,
  fetchTodayAttendance,
  isEnglishLocale,
  onKeyActivate,
} from './api';
import './mobile.css';

export interface MobileWorkbenchProps {
  routes: RouteInfo[];
  leafRoutes: RouteInfo[];
}

const VALID_TABS: ReadonlySet<string> = new Set(['home', 'approvals', 'attendance', 'content', 'ai']);

function resolveActiveTab(rawTab?: string): MobileTabKey {
  if (!rawTab) return 'home';
  const normalized = rawTab.trim().toLowerCase();
  return VALID_TABS.has(normalized) ? (normalized as MobileTabKey) : 'home';
}

function tenantTypeName(type: string | undefined, isEn: boolean): string {
  switch (type) {
    case 'SYSTEM':
      return isEn ? 'System' : '系统';
    case 'PLATFORM':
      return isEn ? 'Platform' : '平台';
    case 'PERSONAL':
      return isEn ? 'Personal' : '个人';
    default:
      return isEn ? 'Organization' : '企业组织';
  }
}

export const MobileWorkbench: React.FC<MobileWorkbenchProps> = ({routes, leafRoutes}) => {
  const {tab} = useParams<{tab?: string}>();
  const activeTab = resolveActiveTab(tab);
  const navigate = useNavigate();
  const {t, locale} = useI18n();
  const isEn = isEnglishLocale(locale);
  const pick = (zh: string, en: string) => (isEn ? en : zh);

  const {data: userInfo} = useUserInfo();
  const {data: currentTenants} = useCurrentTenants();
  const [tenantId, setTenantIdState] = useState<string | undefined>(() => getTenantId());
  const [roleId, setRoleIdState] = useState<string | undefined>(() => getRoleId(getTenantId()));

  useEffect(() => {
    const syncScope = () => {
      const nextTenant = getTenantId();
      setTenantIdState(nextTenant);
      setRoleIdState(getRoleId(nextTenant));
    };
    window.addEventListener('sp-set-tenant', syncScope);
    window.addEventListener('sp-set-role', syncScope);
    return () => {
      window.removeEventListener('sp-set-tenant', syncScope);
      window.removeEventListener('sp-set-role', syncScope);
    };
  }, []);

  const scopeKey = `${tenantId ?? 'none'}:${roleId ?? 'all'}`;
  const activeTenant = useMemo(
    () => currentTenants?.find(item => item.tenantId === tenantId),
    [currentTenants, tenantId],
  );
  const workspaceName = activeTenant?.tenantName || pick('默认工作空间', 'Workspace');
  const workspaceTypeLabel = tenantTypeName(activeTenant?.tenantType, isEn);
  const displayName = userDisplayName(userInfo) || pick('同事', 'Colleague');
  const logoSrc = optimizedImageUrl(activeTenant?.tenantLogo, 128) || '/svg.svg';

  // Live data states for Approvals, Attendance, Content
  const [approvals, setApprovals] = useState<MobileApprovalTask[]>([]);
  const [approvalsLoading, setApprovalsLoading] = useState(false);
  const [approvalsError, setApprovalsError] = useState<string | null>(null);
  const [approvalsForbidden, setApprovalsForbidden] = useState(false);

  const [todayAttendance, setTodayAttendance] = useState<MobileTodayAttendance | null>(null);
  const [attendanceLoading, setAttendanceLoading] = useState(false);
  const [attendanceError, setAttendanceError] = useState<string | null>(null);

  const [contentItems, setContentItems] = useState<MobileContentItem[]>([]);
  const [contentLoading, setContentLoading] = useState(false);
  const [contentError, setContentError] = useState<string | null>(null);

  const [searchOpen, setSearchOpen] = useState(false);
  const [aiPrompt, setAiPrompt] = useState<string | undefined>(undefined);
  const [aiPromptNonce, setAiPromptNonce] = useState(0);
  const [aiAutoSend, setAiAutoSend] = useState(false);

  const approvalsAbortRef = useRef<AbortController | null>(null);
  const attendanceAbortRef = useRef<AbortController | null>(null);
  const contentAbortRef = useRef<AbortController | null>(null);

  const loadApprovals = useCallback(() => {
    approvalsAbortRef.current?.abort();
    const controller = new AbortController();
    approvalsAbortRef.current = controller;
    setApprovalsLoading(true);
    setApprovalsError(null);
    void fetchMobileApprovals(20, controller.signal)
      .then(result => {
        if (controller.signal.aborted) return;
        setApprovals(result.items);
        setApprovalsForbidden(Boolean(result.forbidden));
      })
      .catch(err => {
        if (controller.signal.aborted) return;
        setApprovalsError(resolveApiErrorMessage(err, isEn ? 'Failed to load approvals' : '加载待办审批失败'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setApprovalsLoading(false);
      });
  }, [isEn]);

  const loadAttendance = useCallback(() => {
    attendanceAbortRef.current?.abort();
    const controller = new AbortController();
    attendanceAbortRef.current = controller;
    setAttendanceLoading(true);
    setAttendanceError(null);
    void fetchTodayAttendance(controller.signal)
      .then(result => {
        if (controller.signal.aborted) return;
        setTodayAttendance(result);
      })
      .catch(err => {
        if (controller.signal.aborted) return;
        setAttendanceError(resolveApiErrorMessage(err, isEn ? 'Failed to load attendance' : '加载考勤状态失败'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setAttendanceLoading(false);
      });
  }, [isEn]);

  const loadContent = useCallback(() => {
    contentAbortRef.current?.abort();
    const controller = new AbortController();
    contentAbortRef.current = controller;
    setContentLoading(true);
    setContentError(null);
    void fetchMobileContentFeed(20, controller.signal)
      .then(items => {
        if (controller.signal.aborted) return;
        setContentItems(items);
      })
      .catch(err => {
        if (controller.signal.aborted) return;
        setContentError(resolveApiErrorMessage(err, isEn ? 'Failed to load notices' : '加载制度公告失败'));
      })
      .finally(() => {
        if (!controller.signal.aborted) setContentLoading(false);
      });
  }, [isEn]);

  useEffect(() => {
    loadApprovals();
    loadAttendance();
    loadContent();
    return () => {
      approvalsAbortRef.current?.abort();
      attendanceAbortRef.current?.abort();
      contentAbortRef.current?.abort();
    };
  }, [loadApprovals, loadAttendance, loadContent, scopeKey]);

  useEffect(() => {
    const onKeydown = (event: KeyboardEvent) => {
      if (event.isComposing || event.keyCode === 229) return;
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
        event.preventDefault();
        setSearchOpen(prev => !prev);
      }
    };
    window.addEventListener('keydown', onKeydown);
    return () => window.removeEventListener('keydown', onKeydown);
  }, []);

  const selectTab = useCallback(
    (next: MobileTabKey) => {
      void navigate(next === 'home' ? '/m' : `/m/${next}`);
    },
    [navigate],
  );

  const openDesktop = useCallback(
    (path = '/dashboard') => {
      void navigate(path);
    },
    [navigate],
  );

  const askAi = useCallback(
    (prompt?: string) => {
      if (prompt) {
        setAiPrompt(prompt);
        setAiAutoSend(true);
        setAiPromptNonce(n => n + 1);
      }
      selectTab('ai');
    },
    [selectTab],
  );

  const unackedContentCount = useMemo(
    () => contentItems.filter(item => item.requireAck && !item.currentUserAcknowledged).length,
    [contentItems],
  );

  const hasContactsRoute = useMemo(
    () => leafRoutes.some(route => route.path === '/contacts/directory' && !route.disabled),
    [leafRoutes],
  );

  const navItems: Array<{
    key: MobileTabKey;
    label: string;
    icon: React.ReactNode;
    badge?: number;
  }> = [
    {key: 'home', label: pick('工作台', 'Home'), icon: <HomeOutlined />},
    {key: 'approvals', label: pick('审批', 'Approvals'), icon: <AuditOutlined />, badge: approvals.length},
    {key: 'attendance', label: pick('打卡', 'Punch'), icon: <AimOutlined />},
    {key: 'content', label: pick('制度公告', 'Notices'), icon: <FileTextOutlined />, badge: unackedContentCount},
    {key: 'ai', label: pick('AI 助手', 'AI'), icon: <RobotOutlined />},
  ];

  return (
    <div className="sp-m-viewport">
      <div className="sp-m-shell">
        <header className="sp-m-topbar">
          <div className="sp-m-topbar-brand">
            <img
              src={logoSrc}
              alt="SimplePoint"
              className="sp-m-topbar-logo"
              onError={event => {
                const img = event.currentTarget;
                const fallback = new URL('/svg.svg', window.location.origin).href;
                if (img.src !== fallback) img.src = fallback;
              }}
            />
            <div className="sp-m-topbar-titles">
              <span className="sp-m-topbar-title">{pick('SimplePoint 移动办公', 'SimplePoint Mobile')}</span>
              <span className="sp-m-topbar-workspace">{workspaceName}</span>
            </div>
          </div>

          <div className="sp-m-topbar-actions">
            <div
              role="button"
              tabIndex={0}
              className="sp-m-pill-action"
              aria-label={pick('全局搜索', 'Search')}
              onClick={() => setSearchOpen(true)}
              onKeyDown={onKeyActivate(() => setSearchOpen(true))}
            >
              <SearchOutlined />
              <span>{pick('搜索', 'Search')}</span>
            </div>
            <div
              role="button"
              tabIndex={0}
              className="sp-m-pill-action"
              aria-label={pick('切换到桌面版', 'Desktop')}
              onClick={() => openDesktop('/dashboard')}
              onKeyDown={onKeyActivate(() => openDesktop('/dashboard'))}
            >
              <DesktopOutlined />
              <span>{pick('桌面版', 'Desktop')}</span>
            </div>
          </div>
        </header>

        {activeTab === 'ai' ? (
          <MobileAiTab
            scopeKey={scopeKey}
            initialPrompt={aiPrompt}
            initialPromptNonce={aiPromptNonce}
            autoSendInitialPrompt={aiAutoSend}
            onNavigate={path => openDesktop(path)}
          />
        ) : (
          <main className="sp-m-body">
            {activeTab === 'home' ? (
              <MobileHomeTab
                displayName={displayName}
                avatarUrl={userInfo?.picture ?? undefined}
                workspaceName={workspaceName}
                workspaceTypeLabel={workspaceTypeLabel}
                pendingCount={approvals.length}
                unackedContentCount={unackedContentCount}
                todayAttendance={todayAttendance}
                recentApprovals={approvals}
                recentContent={contentItems}
                hasContactsRoute={hasContactsRoute}
                onSelectTab={selectTab}
                onOpenSearch={() => setSearchOpen(true)}
                onOpenDesktop={openDesktop}
              />
            ) : null}

            {activeTab === 'approvals' ? (
              <MobileApprovalsTab
                tasks={approvals}
                loading={approvalsLoading}
                error={approvalsError}
                forbidden={approvalsForbidden}
                onRefresh={loadApprovals}
                onOpenDesktopTask={taskId => openDesktop(`/my/todos?task=${encodeURIComponent(taskId)}`)}
              />
            ) : null}

            {activeTab === 'attendance' ? (
              <MobileAttendanceTab
                today={todayAttendance}
                loading={attendanceLoading}
                error={attendanceError}
                onRefresh={loadAttendance}
              />
            ) : null}

            {activeTab === 'content' ? (
              <MobileContentTab
                items={contentItems}
                loading={contentLoading}
                error={contentError}
                onRefresh={loadContent}
                onAskAiAbout={askAi}
                onNavigate={path => openDesktop(path)}
              />
            ) : null}
          </main>
        )}

        <nav className="sp-m-bottom-nav" aria-label={pick('移动工作台导航', 'Mobile Navigation')}>
          {navItems.map(item => {
            const active = activeTab === item.key;
            return (
              <div
                key={item.key}
                role="button"
                tabIndex={0}
                aria-current={active ? 'page' : undefined}
                className={`sp-m-nav-item${active ? ' sp-m-nav-item-active' : ''}`}
                onClick={() => selectTab(item.key)}
                onKeyDown={onKeyActivate(() => selectTab(item.key))}
              >
                <span className="sp-m-nav-icon">
                  {item.icon}
                  {item.badge && item.badge > 0 ? (
                    <span className="sp-m-nav-badge">{item.badge > 99 ? '99+' : item.badge}</span>
                  ) : null}
                </span>
                <span className="sp-m-nav-label">{item.label}</span>
              </div>
            );
          })}
        </nav>

        <GlobalCommandPalette
          open={searchOpen}
          onClose={() => setSearchOpen(false)}
          menus={routes}
          openTabs={[]}
          onNavigate={path => openDesktop(path)}
          onAskAi={askAi}
          t={t}
        />
      </div>
    </div>
  );
};

export default MobileWorkbench;
