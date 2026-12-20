import {get} from '@simplepoint/shared/api/methods';
import {formatDateTime} from '@simplepoint/shared/format/temporal';
import {Empty, Skeleton, Space, Tag, Typography} from 'antd';
import {useEffect, useState} from 'react';
import StatusTag from '../StatusTag';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import {registerPortalWidget} from './registry';
import type {PortalWidgetRendererProps} from './types';

interface PortalAnnouncementItem {
  id: string;
  title: string;
  category: string;
  priority: string;
  pinned: boolean;
  requireAck: boolean;
  currentUserAcknowledged: boolean;
  publishAt?: string | null;
  createdAt: string;
}

interface PortalPolicyItem {
  id: string;
  documentNumber: string;
  title: string;
  category: string;
  versionLabel: string;
  requireAck: boolean;
  currentUserAcknowledged: boolean;
  effectiveDate?: string | null;
}

interface PortalNewsItem {
  id: string;
  title: string;
  channel: string;
  summary?: string | null;
  coverImageUrl?: string | null;
  headline: boolean;
  viewCount: number;
  likeCount: number;
  publishAt?: string | null;
  createdAt: string;
}

/** Declarative Portal widget for Enterprise Announcements (`content.announcements`). */
export function ContentAnnouncementsPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const limit = Math.max(1, Math.min(15, Number(instance.config?.limit ?? 6) || 6));
  const category = String(instance.config?.category ?? 'ALL');
  const unackedOnly = Boolean(instance.config?.unackedOnly);
  const [items, setItems] = useState<PortalAnnouncementItem[]>([]);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (context.designMode) return;
    const ctrl = new AbortController();
    setLoading(true);
    get<PortalAnnouncementItem[]>(
      '/common/content/portal-feed/announcements',
      {category, limit, unackedOnly},
      {signal: ctrl.signal, notifyOnError: false},
    )
      .then(res => {
        if (!ctrl.signal.aborted && Array.isArray(res)) setItems(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!ctrl.signal.aborted) setLoading(false);
      });
    return () => ctrl.abort();
  }, [category, context.designMode, context.tenantId, limit, unackedOnly]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="NotificationOutlined"
      title={title}
      extraButtons={[
        {
          key: 'more',
          sort: 1,
          icon: 'RightOutlined',
          text: context.t('content.portal.viewAll', '查看全部'),
          onClick: () => !context.designMode && context.navigate('/content/announcements'),
        },
      ]}
    >
      {loading ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : items.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('content.portal.announcementsEmpty', '暂无已发布的通知公告')} />
      ) : (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {items.map(item => (
            <div
              key={item.id}
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 8,
                padding: '6px 0',
                borderBottom: '1px solid var(--ant-color-border-secondary)',
                cursor: 'pointer',
              }}
              onClick={() => !context.designMode && context.navigate(`/content/announcements?id=${encodeURIComponent(item.id)}`)}
            >
              <Space size={6} style={{minWidth: 0, flex: 1}}>
                {item.pinned ? <Tag color="gold" style={{margin: 0}}>置顶</Tag> : null}
                {item.priority === 'URGENT' ? <StatusTag label="紧急" tone="error" /> : null}
                <Typography.Text ellipsis style={{flex: 1}}>
                  {item.title}
                </Typography.Text>
              </Space>
              <Space size={6}>
                {item.requireAck && !item.currentUserAcknowledged ? (
                  <StatusTag label={context.t('content.portal.pendingAck', '待签收')} tone="warning" />
                ) : null}
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {formatDateTime(item.publishAt ?? item.createdAt, context.locale)}
                </Typography.Text>
              </Space>
            </div>
          ))}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}

/** Declarative Portal widget for Enterprise Policies (`content.policies`). */
export function ContentPoliciesPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const limit = Math.max(1, Math.min(15, Number(instance.config?.limit ?? 6) || 6));
  const category = String(instance.config?.category ?? 'ALL');
  const unackedOnly = Boolean(instance.config?.unackedOnly);
  const [items, setItems] = useState<PortalPolicyItem[]>([]);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (context.designMode) return;
    const ctrl = new AbortController();
    setLoading(true);
    get<PortalPolicyItem[]>(
      '/common/content/portal-feed/policies',
      {category, limit, unackedOnly},
      {signal: ctrl.signal, notifyOnError: false},
    )
      .then(res => {
        if (!ctrl.signal.aborted && Array.isArray(res)) setItems(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!ctrl.signal.aborted) setLoading(false);
      });
    return () => ctrl.abort();
  }, [category, context.designMode, context.tenantId, limit, unackedOnly]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="BookOutlined"
      title={title}
      extraButtons={[
        {
          key: 'more',
          sort: 1,
          icon: 'RightOutlined',
          text: context.t('content.portal.viewAll', '查看全部'),
          onClick: () => !context.designMode && context.navigate('/content/policies'),
        },
      ]}
    >
      {loading ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : items.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('content.portal.policiesEmpty', '暂无现行有效的规章制度')} />
      ) : (
        <Space orientation="vertical" size={8} style={{width: '100%'}}>
          {items.map(item => (
            <div
              key={item.id}
              style={{
                display: 'flex',
                justifyContent: 'space-between',
                alignItems: 'center',
                gap: 8,
                padding: '6px 0',
                borderBottom: '1px solid var(--ant-color-border-secondary)',
                cursor: 'pointer',
              }}
              onClick={() => !context.designMode && context.navigate(`/content/policies?id=${encodeURIComponent(item.id)}`)}
            >
              <Space size={6} style={{minWidth: 0, flex: 1}}>
                <Tag color="purple" style={{margin: 0}}>{item.versionLabel}</Tag>
                <Typography.Text ellipsis style={{flex: 1}}>
                  {item.title}
                </Typography.Text>
              </Space>
              <Space size={6}>
                {item.requireAck && !item.currentUserAcknowledged ? (
                  <StatusTag label={context.t('content.portal.pendingAck', '待签收')} tone="warning" />
                ) : null}
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {item.effectiveDate || item.documentNumber}
                </Typography.Text>
              </Space>
            </div>
          ))}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}

/** Declarative Portal widget for Company News (`content.news-feed`). */
export function ContentNewsFeedPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const limit = Math.max(1, Math.min(12, Number(instance.config?.limit ?? 5) || 5));
  const channel = String(instance.config?.channel ?? 'ALL');
  const headlineOnly = Boolean(instance.config?.headlineOnly);
  const [items, setItems] = useState<PortalNewsItem[]>([]);
  const [loading, setLoading] = useState(false);

  useEffect(() => {
    if (context.designMode) return;
    const ctrl = new AbortController();
    setLoading(true);
    get<PortalNewsItem[]>(
      '/common/content/portal-feed/news',
      {channel, limit, headlineOnly},
      {signal: ctrl.signal, notifyOnError: false},
    )
      .then(res => {
        if (!ctrl.signal.aborted && Array.isArray(res)) setItems(res);
      })
      .catch(() => {})
      .finally(() => {
        if (!ctrl.signal.aborted) setLoading(false);
      });
    return () => ctrl.abort();
  }, [channel, context.designMode, context.tenantId, headlineOnly, limit]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="ReadOutlined"
      title={title}
      extraButtons={[
        {
          key: 'more',
          sort: 1,
          icon: 'RightOutlined',
          text: context.t('content.portal.viewAll', '查看全部'),
          onClick: () => !context.designMode && context.navigate('/content/news'),
        },
      ]}
    >
      {loading ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : items.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('content.portal.newsEmpty', '暂无企业新闻动态')} />
      ) : (
        <Space orientation="vertical" size={10} style={{width: '100%'}}>
          {items.map(item => (
            <div
              key={item.id}
              style={{
                display: 'flex',
                gap: 10,
                padding: '6px 0',
                borderBottom: '1px solid var(--ant-color-border-secondary)',
                cursor: 'pointer',
              }}
              onClick={() => !context.designMode && context.navigate(`/content/news?id=${encodeURIComponent(item.id)}`)}
            >
              {item.coverImageUrl ? (
                <img
                  src={item.coverImageUrl}
                  alt={item.title}
                  style={{width: 68, height: 48, objectFit: 'cover', borderRadius: 6, flexShrink: 0}}
                />
              ) : null}
              <div style={{minWidth: 0, flex: 1}}>
                <Space size={6}>
                  {item.headline ? <Tag color="purple" style={{margin: 0}}>头条</Tag> : null}
                  <Typography.Text strong ellipsis>
                    {item.title}
                  </Typography.Text>
                </Space>
                {item.summary ? (
                  <Typography.Paragraph type="secondary" ellipsis={{rows: 1}} style={{margin: '2px 0 0', fontSize: 12}}>
                    {item.summary}
                  </Typography.Paragraph>
                ) : null}
              </div>
              <Typography.Text type="secondary" style={{fontSize: 12, whiteSpace: 'nowrap'}}>
                {formatDateTime(item.publishAt ?? item.createdAt, context.locale)}
              </Typography.Text>
            </div>
          ))}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}

export function registerContentPortalWidgets() {
  registerPortalWidget('content.announcements', ContentAnnouncementsPortalWidget);
  registerPortalWidget('content.policies', ContentPoliciesPortalWidget);
  registerPortalWidget('content.news-feed', ContentNewsFeedPortalWidget);
}
