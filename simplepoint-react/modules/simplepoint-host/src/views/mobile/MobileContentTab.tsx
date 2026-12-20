import {useI18n} from '@/layouts/i18n/useI18n';
import SafeMarkdown from '@simplepoint/components/Portal/SafeMarkdown';
import ResourceDrawer from '@simplepoint/components/ResourceDrawer';
import StatusTag from '@simplepoint/components/StatusTag';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {CheckCircleOutlined, FileTextOutlined, NotificationOutlined} from '@simplepoint/shared/types/icon';
import {Alert, App as AntdApp, Empty, Input, Spin, Tag} from 'antd';
import React, {useCallback, useMemo, useRef, useState} from 'react';
import {
  type MobileContentItem,
  acknowledgeMobileContent,
  fetchMobileContentDetail,
  isEnglishLocale,
  onKeyActivate,
} from './api';

export interface MobileContentTabProps {
  items: MobileContentItem[];
  loading: boolean;
  error?: string | null;
  onRefresh: () => void;
  onAskAiAbout: (prompt: string) => void;
  onNavigate?: (path: string) => void;
}

type ContentFilter = 'all' | 'announcement' | 'policy' | 'unacked';

export const MobileContentTab: React.FC<MobileContentTabProps> = ({
  items,
  loading,
  error,
  onRefresh,
  onAskAiAbout,
  onNavigate,
}) => {
  const {locale} = useI18n();
  const {message} = AntdApp.useApp();
  const isEn = isEnglishLocale(locale);
  const pick = (zh: string, en: string) => (isEn ? en : zh);

  const [filter, setFilter] = useState<ContentFilter>('all');
  const [activeItem, setActiveItem] = useState<MobileContentItem | null>(null);
  const [detailLoading, setDetailLoading] = useState(false);
  const [ackRemark, setAckRemark] = useState('');
  const [acking, setAcking] = useState(false);
  const detailAbortRef = useRef<AbortController | null>(null);
  const ackLockRef = useRef(false);

  const filteredItems = useMemo(() => {
    switch (filter) {
      case 'announcement':
        return items.filter(item => item.kind === 'announcement');
      case 'policy':
        return items.filter(item => item.kind === 'policy');
      case 'unacked':
        return items.filter(item => item.requireAck && !item.currentUserAcknowledged);
      default:
        return items;
    }
  }, [filter, items]);

  const openReader = useCallback((item: MobileContentItem) => {
    detailAbortRef.current?.abort();
    const controller = new AbortController();
    detailAbortRef.current = controller;
    setActiveItem(item);
    setAckRemark('');
    setDetailLoading(true);
    void fetchMobileContentDetail(item.kind, item.id, controller.signal)
      .then(full => {
        if (controller.signal.aborted || !full) return;
        setActiveItem(full);
      })
      .catch(() => {
        // Keep feed summary/markdown fallback when detail endpoint cannot be fetched.
      })
      .finally(() => {
        if (!controller.signal.aborted) setDetailLoading(false);
      });
  }, []);

  const closeReader = useCallback(() => {
    if (acking) return;
    detailAbortRef.current?.abort();
    detailAbortRef.current = null;
    setActiveItem(null);
    setAckRemark('');
  }, [acking]);

  const handleAcknowledge = useCallback(async () => {
    if (!activeItem || ackLockRef.current) return;
    ackLockRef.current = true;
    setAcking(true);
    try {
      const updated = await acknowledgeMobileContent(activeItem.kind, activeItem.id, ackRemark);
      setActiveItem(
        updated ?? {
          ...activeItem,
          currentUserAcknowledged: true,
          currentUserAcknowledgedAt: new Date().toISOString(),
        },
      );
      setAckRemark('');
      message.success(pick('已确认已阅并签收', 'Acknowledged successfully'));
      onRefresh();
    } catch (err) {
      message.error(resolveApiErrorMessage(err, pick('签收失败，请重试', 'Acknowledgement failed')));
    } finally {
      ackLockRef.current = false;
      setAcking(false);
    }
  }, [ackRemark, activeItem, isEn, message, onRefresh]);

  const filters: Array<{key: ContentFilter; label: string}> = [
    {key: 'all', label: pick('全部', 'All')},
    {key: 'announcement', label: pick('通知公告', 'Announcements')},
    {key: 'policy', label: pick('规章制度', 'Policies')},
    {key: 'unacked', label: pick('待签收', 'Needs Ack')},
  ];

  return (
    <div>
      <div className="sp-m-section-head">
        <span className="sp-m-section-title">
          {pick('制度与公告', 'Policies & Notices')} ({filteredItems.length})
        </span>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'refreshContent',
              sort: 0,
              type: 'text',
              size: 'small',
              icon: 'ReloadOutlined',
              text: pick('刷新', 'Refresh'),
              loading,
              disabled: loading,
              onClick: onRefresh,
            },
          ]}
        />
      </div>

      <div className="sp-m-filter-row" role="tablist" aria-label={pick('内容筛选', 'Content Filter')}>
        {filters.map(item => (
          <div
            key={item.key}
            role="tab"
            tabIndex={0}
            aria-selected={filter === item.key}
            className={`sp-m-filter-pill${filter === item.key ? ' sp-m-filter-pill-active' : ''}`}
            onClick={() => setFilter(item.key)}
            onKeyDown={onKeyActivate(() => setFilter(item.key))}
          >
            {item.label}
          </div>
        ))}
      </div>

      {error ? <Alert type="error" showIcon title={error} style={{marginBottom: 12}} /> : null}

      {loading && items.length === 0 ? (
        <div className="sp-m-center-state">
          <Spin />
        </div>
      ) : filteredItems.length === 0 ? (
        <div className="sp-m-card sp-m-center-state">
          <Empty description={pick('暂无匹配的制度或公告', 'No matching announcements or policies')} />
        </div>
      ) : (
        <div className="sp-m-list">
          {filteredItems.map(item => (
            <div
              key={`${item.kind}:${item.id}`}
              role="button"
              tabIndex={0}
              className="sp-m-item-card"
              onClick={() => openReader(item)}
              onKeyDown={onKeyActivate(() => openReader(item))}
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
                    {item.kind === 'policy' ? item.versionLabel || pick('制度', 'Policy') : pick('公告', 'Notice')}
                  </Tag>
                )}
              </div>
              {item.summary ? <div className="sp-m-item-summary">{item.summary}</div> : null}
              <div className="sp-m-item-meta">
                {item.pinned ? (
                  <Tag color="red" variant="filled" style={{marginInlineEnd: 0}}>
                    {pick('置顶', 'Pinned')}
                  </Tag>
                ) : null}
                {item.code ? <span>{item.code}</span> : null}
                {item.issuingDepartmentName ? <span>{item.issuingDepartmentName}</span> : null}
                {item.publishAt || item.createdAt ? (
                  <span>{formatDateTime(item.publishAt ?? item.createdAt, locale)}</span>
                ) : null}
              </div>
            </div>
          ))}
        </div>
      )}

      <ResourceDrawer
        open={Boolean(activeItem)}
        placement="right"
        defaultWidth={520}
        locked={acking}
        title={activeItem?.title ?? pick('正文阅读', 'Reader')}
        onClose={closeReader}
        footer={
          activeItem ? (
            <div className="sp-m-reader-footer">
              {activeItem.requireAck && !activeItem.currentUserAcknowledged ? (
                <Input
                  maxLength={200}
                  disabled={acking}
                  value={ackRemark}
                  onChange={event => setAckRemark(event.target.value)}
                  placeholder={pick('签收备注（选填）...', 'Acknowledgement note (optional)...')}
                />
              ) : null}
              <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8}}>
                {activeItem.currentUserAcknowledged ? (
                  <span style={{display: 'inline-flex', alignItems: 'center', gap: 6, fontSize: 12.5, color: '#059669'}}>
                    <CheckCircleOutlined />
                    {pick('已确认签收', 'Acknowledged')}
                    {activeItem.currentUserAcknowledgedAt
                      ? ` · ${formatDateTime(activeItem.currentUserAcknowledgedAt, locale)}`
                      : ''}
                  </span>
                ) : activeItem.requireAck ? (
                  <TableActions
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'acknowledge',
                        sort: 0,
                        type: 'primary',
                        icon: 'CheckCircleOutlined',
                        text: pick('确认已阅 / 签收', 'Acknowledge'),
                        loading: acking,
                        disabled: acking,
                        onClick: () => void handleAcknowledge(),
                      },
                    ]}
                  />
                ) : (
                  <span style={{fontSize: 12, opacity: 0.65}}>{pick('无需强制签收', 'Read-only notice')}</span>
                )}
                <TableActions
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'askAiContent',
                      sort: 0,
                      type: 'default',
                      icon: 'RobotOutlined',
                      text: pick('问 AI 解读', 'Ask AI'),
                      disabled: acking,
                      onClick: () => {
                        const title = activeItem.title;
                        closeReader();
                        onAskAiAbout(
                          isEn
                            ? `Please summarize the key points and compliance obligations of "${title}".`
                            : `请帮我解读《${title}》的核心要点和需要注意的合规要求。`,
                        );
                      },
                    },
                  ]}
                />
              </div>
            </div>
          ) : null
        }
      >
        {activeItem ? (
          <div>
            <div className="sp-m-reader-meta">
              <Tag color={activeItem.kind === 'policy' ? 'green' : 'blue'} variant="filled" style={{marginInlineEnd: 0}}>
                {activeItem.kind === 'policy' ? pick('规章制度', 'Policy') : pick('通知公告', 'Announcement')}
              </Tag>
              {activeItem.code ? <span>{activeItem.code}</span> : null}
              {activeItem.versionLabel ? <span>{activeItem.versionLabel}</span> : null}
              {activeItem.issuingDepartmentName ? <span>{activeItem.issuingDepartmentName}</span> : null}
              {activeItem.publishedByName ? <span>{activeItem.publishedByName}</span> : null}
              {activeItem.publishAt ? <span>{formatDateTime(activeItem.publishAt, locale)}</span> : null}
            </div>
            {detailLoading && !activeItem.contentMarkdown ? (
              <div className="sp-m-center-state">
                <Spin />
              </div>
            ) : (
              <SafeMarkdown
                content={activeItem.contentMarkdown || activeItem.summary || pick('暂无正文内容', 'No content available')}
                onNavigate={onNavigate}
              />
            )}
          </div>
        ) : null}
      </ResourceDrawer>
    </div>
  );
};

export default MobileContentTab;
