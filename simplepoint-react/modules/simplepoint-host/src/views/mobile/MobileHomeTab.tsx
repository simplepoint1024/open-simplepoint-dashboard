import {useI18n} from '@/layouts/i18n/useI18n';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {formatDateTime, formatTemporal} from '@simplepoint/shared/format/temporal';
import {
  AimOutlined,
  AuditOutlined,
  ContactsOutlined,
  DesktopOutlined,
  FileTextOutlined,
  NotificationOutlined,
  RightOutlined,
  RobotOutlined,
  SearchOutlined,
  UserOutlined,
} from '@simplepoint/shared/types/icon';
import {optimizedImageUrl} from '@simplepoint/shared/utils/imageUrl';
import {Avatar, Tag} from 'antd';
import React from 'react';
import {
  type MobileApprovalTask,
  type MobileContentItem,
  type MobileTabKey,
  type MobileTodayAttendance,
  isEnglishLocale,
  onKeyActivate,
} from './api';

export interface MobileHomeTabProps {
  displayName: string;
  avatarUrl?: string;
  workspaceName: string;
  workspaceTypeLabel: string;
  pendingCount: number;
  unackedContentCount: number;
  todayAttendance: MobileTodayAttendance | null;
  recentApprovals: MobileApprovalTask[];
  recentContent: MobileContentItem[];
  hasContactsRoute: boolean;
  onSelectTab: (tab: MobileTabKey) => void;
  onOpenSearch: () => void;
  onOpenDesktop: (path?: string) => void;
}

function getGreeting(isEn: boolean): string {
  const hour = new Date().getHours();
  if (hour < 6) return isEn ? 'Early morning' : '凌晨好';
  if (hour < 12) return isEn ? 'Good morning' : '上午好';
  if (hour < 18) return isEn ? 'Good afternoon' : '下午好';
  return isEn ? 'Good evening' : '晚上好';
}

function summarizeTodayPunch(today: MobileTodayAttendance | null, isEn: boolean): string {
  if (!today) return isEn ? 'Not set' : '未配置';
  if (today.checkIn && today.checkOut) return isEn ? 'Completed' : '已完成';
  if (today.checkIn) {
    const t = formatTemporal(today.checkIn.punchedAt, {kind: 'datetime'});
    const hhmm = t.slice(-8, -3);
    return hhmm && /^\d{2}:\d{2}$/.test(hhmm) ? `${isEn ? 'In' : '已签'} ${hhmm}` : isEn ? 'Checked in' : '已签到';
  }
  if (today.dayType === 'WEEKEND' || today.dayType === 'HOLIDAY' || today.dayType === 'REST_DAY') {
    return isEn ? 'Rest day' : '休息日';
  }
  return isEn ? 'Pending' : '未打卡';
}

export const MobileHomeTab: React.FC<MobileHomeTabProps> = ({
  displayName,
  avatarUrl,
  workspaceName,
  workspaceTypeLabel,
  pendingCount,
  unackedContentCount,
  todayAttendance,
  recentApprovals,
  recentContent,
  hasContactsRoute,
  onSelectTab,
  onOpenSearch,
  onOpenDesktop,
}) => {
  const {locale} = useI18n();
  const isEn = isEnglishLocale(locale);
  const pick = (zh: string, en: string) => (isEn ? en : zh);
  const picture = optimizedImageUrl(avatarUrl, 128);
  const punchSummary = summarizeTodayPunch(todayAttendance, isEn);

  const quickActions: Array<{
    key: string;
    label: string;
    tone: string;
    icon: React.ReactNode;
    onClick: () => void;
  }> = [
    {
      key: 'approvals',
      label: pick('审批待办', 'Approvals'),
      tone: 'tone-blue',
      icon: <AuditOutlined />,
      onClick: () => onSelectTab('approvals'),
    },
    {
      key: 'attendance',
      label: pick('定位打卡', 'Check-In'),
      tone: 'tone-green',
      icon: <AimOutlined />,
      onClick: () => onSelectTab('attendance'),
    },
    {
      key: 'content',
      label: pick('制度公告', 'Notices'),
      tone: 'tone-amber',
      icon: <FileTextOutlined />,
      onClick: () => onSelectTab('content'),
    },
    {
      key: 'ai',
      label: pick('AI 助手', 'AI Copilot'),
      tone: 'tone-violet',
      icon: <RobotOutlined />,
      onClick: () => onSelectTab('ai'),
    },
    {
      key: 'search',
      label: pick('全局搜索', 'Search'),
      tone: 'tone-cyan',
      icon: <SearchOutlined />,
      onClick: onOpenSearch,
    },
    ...(hasContactsRoute
      ? [
          {
            key: 'contacts',
            label: pick('通讯录', 'Directory'),
            tone: 'tone-blue',
            icon: <ContactsOutlined />,
            onClick: () => onOpenDesktop('/contacts/directory'),
          },
        ]
      : []),
    {
      key: 'desktop',
      label: pick('桌面工作台', 'Desktop'),
      tone: 'tone-slate',
      icon: <DesktopOutlined />,
      onClick: () => onOpenDesktop('/dashboard'),
    },
  ];

  return (
    <div>
      <div className="sp-m-hero">
        <div className="sp-m-hero-top">
          <Avatar
            size={48}
            src={picture}
            alt={displayName}
            icon={!picture ? <UserOutlined /> : undefined}
            style={{border: '2px solid rgba(255,255,255,0.45)', flexShrink: 0}}
          />
          <div className="sp-m-hero-info">
            <div className="sp-m-hero-greeting">
              {getGreeting(isEn)}，{displayName}
            </div>
            <div className="sp-m-hero-meta">
              <span className="sp-m-workspace-chip">
                {workspaceTypeLabel} · {workspaceName}
              </span>
            </div>
          </div>
        </div>

        <div className="sp-m-stats-row">
          <div
            role="button"
            tabIndex={0}
            className="sp-m-stat-pill"
            onClick={() => onSelectTab('approvals')}
            onKeyDown={onKeyActivate(() => onSelectTab('approvals'))}
          >
            <div className="sp-m-stat-value">{pendingCount}</div>
            <div className="sp-m-stat-label">{pick('待我审批', 'Approvals')}</div>
          </div>
          <div
            role="button"
            tabIndex={0}
            className="sp-m-stat-pill"
            onClick={() => onSelectTab('content')}
            onKeyDown={onKeyActivate(() => onSelectTab('content'))}
          >
            <div className="sp-m-stat-value">{unackedContentCount}</div>
            <div className="sp-m-stat-label">{pick('待签收公告', 'Unread')}</div>
          </div>
          <div
            role="button"
            tabIndex={0}
            className="sp-m-stat-pill"
            onClick={() => onSelectTab('attendance')}
            onKeyDown={onKeyActivate(() => onSelectTab('attendance'))}
          >
            <div className="sp-m-stat-value">{punchSummary}</div>
            <div className="sp-m-stat-label">{pick('今日打卡', 'Attendance')}</div>
          </div>
        </div>
      </div>

      <div className="sp-m-card">
        <div className="sp-m-card-header">
          <span className="sp-m-card-title">{pick('快捷入口', 'Quick Actions')}</span>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'switchDesktop',
                sort: 0,
                type: 'link',
                size: 'small',
                icon: 'DesktopOutlined',
                text: pick('返回桌面版', 'Desktop Mode'),
                onClick: () => onOpenDesktop('/dashboard'),
              },
            ]}
          />
        </div>
        <div className="sp-m-action-grid">
          {quickActions.map(action => (
            <div
              key={action.key}
              role="button"
              tabIndex={0}
              className="sp-m-action-tile"
              onClick={action.onClick}
              onKeyDown={onKeyActivate(action.onClick)}
            >
              <span className={`sp-m-action-icon ${action.tone}`}>{action.icon}</span>
              <span className="sp-m-action-label">{action.label}</span>
            </div>
          ))}
        </div>
      </div>

      <div className="sp-m-card">
        <div className="sp-m-card-header">
          <span className="sp-m-card-title">{pick('待办审批速览', 'Pending Approvals')}</span>
          <span
            role="button"
            tabIndex={0}
            className="sp-m-card-link"
            onClick={() => onSelectTab('approvals')}
            onKeyDown={onKeyActivate(() => onSelectTab('approvals'))}
          >
            {pick('查看全部', 'View all')} <RightOutlined style={{fontSize: 10}} />
          </span>
        </div>
        {recentApprovals.length === 0 ? (
          <div style={{fontSize: 12.5, opacity: 0.6, padding: '6px 0'}}>
            {pick('当前暂无待办审批事项', 'No pending approvals right now')}
          </div>
        ) : (
          <div className="sp-m-list">
            {recentApprovals.slice(0, 3).map(task => (
              <div
                key={task.id}
                role="button"
                tabIndex={0}
                className="sp-m-item-card"
                style={{padding: '10px 12px'}}
                onClick={() => onSelectTab('approvals')}
                onKeyDown={onKeyActivate(() => onSelectTab('approvals'))}
              >
                <div className="sp-m-item-head">
                  <span className="sp-m-item-title">{task.title}</span>
                  <StatusTag label={pick('待处理', 'Pending')} tone="processing" />
                </div>
                <div className="sp-m-item-meta">
                  {task.definitionName ? <span>{task.definitionName}</span> : null}
                  {task.starterName ? <span>{task.starterName}</span> : null}
                  {task.createdAt ? <span>{formatDateTime(task.createdAt, locale)}</span> : null}
                </div>
              </div>
            ))}
          </div>
        )}
      </div>

      <div className="sp-m-card">
        <div className="sp-m-card-header">
          <span className="sp-m-card-title">{pick('最新制度与公告', 'Latest Notices & Policies')}</span>
          <span
            role="button"
            tabIndex={0}
            className="sp-m-card-link"
            onClick={() => onSelectTab('content')}
            onKeyDown={onKeyActivate(() => onSelectTab('content'))}
          >
            {pick('查看全部', 'View all')} <RightOutlined style={{fontSize: 10}} />
          </span>
        </div>
        {recentContent.length === 0 ? (
          <div style={{fontSize: 12.5, opacity: 0.6, padding: '6px 0'}}>
            {pick('暂无最新制度与公告', 'No announcements or policies yet')}
          </div>
        ) : (
          <div className="sp-m-list">
            {recentContent.slice(0, 3).map(item => (
              <div
                key={`${item.kind}:${item.id}`}
                role="button"
                tabIndex={0}
                className="sp-m-item-card"
                style={{padding: '10px 12px'}}
                onClick={() => onSelectTab('content')}
                onKeyDown={onKeyActivate(() => onSelectTab('content'))}
              >
                <div className="sp-m-item-head">
                  <span className="sp-m-item-title">
                    {item.kind === 'announcement' ? (
                      <NotificationOutlined style={{marginRight: 6, color: '#2563eb'}} />
                    ) : (
                      <FileTextOutlined style={{marginRight: 6, color: '#059669'}} />
                    )}
                    {item.title}
                  </span>
                  {item.requireAck ? (
                    <StatusTag
                      label={item.currentUserAcknowledged ? pick('已签收', 'Acked') : pick('待签收', 'Needs Ack')}
                      tone={item.currentUserAcknowledged ? 'success' : 'warning'}
                    />
                  ) : (
                    <Tag variant="filled" style={{marginInlineEnd: 0}}>
                      {item.kind === 'policy' ? pick('制度', 'Policy') : pick('公告', 'Notice')}
                    </Tag>
                  )}
                </div>
                {item.summary ? <div className="sp-m-item-summary">{item.summary}</div> : null}
              </div>
            ))}
          </div>
        )}
      </div>
    </div>
  );
};

export default MobileHomeTab;
