import {get, post} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {useAvailablePaths} from '@simplepoint/shared/page/hooks';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Alert, App, Avatar, Carousel, Empty, Input, Skeleton, Space, Tag, Typography} from 'antd';
import {useCallback, useEffect, useMemo, useState} from 'react';
import StatusTag, {type StatusTone} from '../StatusTag';
import TableActions from '../Table/Actions';
import {openGlobalAiCopilot} from '../AiCopilot/pageContext';
import PortalWidgetFrame from './PortalWidgetFrame';
import {resolvePortalText} from './model';
import type {
  PortalBannerSlide,
  PortalFeaturedDocItem,
  PortalWidgetRendererProps,
} from './types';

function isSafeLink(url?: string | null): boolean {
  if (!url) return false;
  const trimmed = url.trim();
  if (!trimmed || trimmed.length > 500) return false;
  if (trimmed.startsWith('/') && !trimmed.startsWith('//')) return true;
  const lower = trimmed.toLowerCase();
  return lower.startsWith('https://') || lower.startsWith('http://');
}

function isSlideActiveNow(slide: PortalBannerSlide): boolean {
  const now = Date.now();
  if (slide.effectiveFrom) {
    const start = Date.parse(slide.effectiveFrom);
    if (Number.isFinite(start) && now < start) return false;
  }
  if (slide.effectiveTo) {
    const end = Date.parse(slide.effectiveTo);
    if (Number.isFinite(end) && now > end) return false;
  }
  return true;
}

/**
 * 5. AI Assistant Entry (`ai.assistant-entry`)
 * Prompt bar + role-curated chips + knowledge base summary linking straight into `/ai`.
 */
export function AiAssistantEntryWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const placeholder =
    String(instance.config?.placeholder ?? '').trim() ||
    context.t('portal.widget.aiPlaceholder', '向企业 AI 助理提问制度规范、经营指标或业务协助...');
  const agentCode = String(instance.config?.agentCode ?? 'global-copilot').trim() || 'global-copilot';
  const knowledgeBaseId = String(instance.config?.knowledgeBaseId ?? '').trim();
  const quickPrompts = Array.isArray(instance.config?.quickPrompts)
    ? (instance.config.quickPrompts as string[]).map(p => String(p ?? '').trim()).filter(Boolean).slice(0, 8)
    : [];

  const [prompt, setPrompt] = useState('');
  const [knowledgeBases, setKnowledgeBases] = useState<Array<{id: string; name: string}>>([]);

  const canReadKnowledgeBases = useMemo(
    () => context.routes.some(route => route.path === '/ai/workbench/knowledge-bases'),
    [context.routes],
  );

  useEffect(() => {
    if (context.designMode || !canReadKnowledgeBases) {
      setKnowledgeBases([]);
      return;
    }
    const controller = new AbortController();
    get<{content?: Array<{id: string; name: string}>}>('/ai/workbench/knowledge-bases', {page: 0, size: 6}, {
      signal: controller.signal,
      notifyOnError: false,
    })
      .then(res => {
        if (!controller.signal.aborted && Array.isArray(res?.content)) {
          setKnowledgeBases(res.content);
        }
      })
      .catch(() => {
        // Optional module: silently degrade if user lacks AI KB view permission.
      });
    return () => controller.abort();
  }, [canReadKnowledgeBases, context.designMode, context.tenantId]);

  const launchAi = (question?: string, kbId?: string) => {
    if (context.designMode) return;
    const q = (question ?? prompt).trim();
    const targetKb = kbId || knowledgeBaseId || undefined;
    openGlobalAiCopilot({
      agentCode,
      prompt: q || undefined,
      knowledgeBaseId: targetKb,
      autoSend: Boolean(q),
    });
    if (!question && q) {
      setPrompt('');
    }
  };

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="RobotOutlined"
      title={title}
      extraButtons={[
        {
          key: 'openAi',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('portal.widget.openAiWorkbench', '进入 AI 工作台'),
          onClick: () => launchAi(),
        },
      ]}
    >
      <Space orientation="vertical" size={10} style={{width: '100%'}}>
        <div className="sp-portal-ai-input-row">
          <Input
            value={prompt}
            disabled={context.designMode}
            placeholder={placeholder}
            prefix={createIcon('BulbOutlined')}
            onChange={e => setPrompt(e.target.value)}
            onPressEnter={() => launchAi()}
          />
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'ask',
                sort: 0,
                type: 'primary',
                icon: 'SendOutlined',
                text: context.t('portal.widget.aiAsk', '提问'),
                disabled: context.designMode,
                onClick: () => launchAi(),
              },
            ]}
          />
        </div>

        {quickPrompts.length > 0 && (
          <div className="sp-portal-ai-chips">
            {quickPrompts.map((item, idx) => (
              <Tag
                key={idx}
                color="blue"
                style={{cursor: context.designMode ? 'default' : 'pointer', margin: 0}}
                onClick={() => !context.designMode && launchAi(item)}
              >
                {item}
              </Tag>
            ))}
          </div>
        )}

        {knowledgeBases.length > 0 && (
          <div className="sp-portal-ai-kb-bar">
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              {context.t('portal.widget.aiKnowledgeBases', '可用知识库')}:
            </Typography.Text>
            <Space size={4} wrap>
              {knowledgeBases.slice(0, 4).map(kb => (
                <Tag
                  key={kb.id}
                  style={{cursor: 'pointer', margin: 0}}
                  onClick={() => launchAi('', kb.id)}
                >
                  {kb.name}
                </Tag>
              ))}
            </Space>
          </div>
        )}
      </Space>
    </PortalWidgetFrame>
  );
}

/**
 * 6. Enterprise Banner Carousel (`content.banner-carousel`)
 * Displays uploaded object-storage cover images or rich gradient banners with schedule filtering.
 */
export function BannerCarouselPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const shellPaths = useAvailablePaths();
  const authorizedPaths = useMemo(() => {
    const merged = new Set<string>();
    for (const r of context.routes ?? []) {
      if (r?.path) merged.add(r.path);
    }
    if (shellPaths) {
      for (const p of shellPaths) merged.add(p);
    }
    return merged.size > 0 ? merged : null;
  }, [context.routes, shellPaths]);

  const canOpenSlideUrl = useCallback(
    (linkUrl?: string | null) => {
      if (!isSafeLink(linkUrl)) return false;
      const trimmed = linkUrl!.trim();
      if (!trimmed.startsWith('/') || !authorizedPaths) return true;
      const cleanPath = trimmed.split(/[?#]/)[0];
      if (cleanPath === '/' || cleanPath === '/home' || cleanPath === '/dashboard') return true;
      if (authorizedPaths.has(cleanPath)) return true;
      for (const allowed of authorizedPaths) {
        if (allowed.length > 1 && cleanPath.startsWith(`${allowed}/`)) return true;
      }
      return false;
    },
    [authorizedPaths],
  );

  const sourceMode = String(instance.config?.sourceMode ?? 'STATIC').toUpperCase();
  const maxDynamicItems = Math.max(1, Math.min(10, Number(instance.config?.maxDynamicItems ?? 5) || 5));
  const autoplaySeconds = Math.max(0, Number(instance.config?.autoplaySeconds ?? 6) || 0);
  const height = Math.max(120, Math.min(480, Number(instance.config?.height ?? 200) || 200));
  const [dynamicSlides, setDynamicSlides] = useState<PortalBannerSlide[]>([]);

  useEffect(() => {
    if (context.designMode || sourceMode === 'STATIC') {
      setDynamicSlides([]);
      return;
    }
    const ctrl = new AbortController();
    get<
      Array<{
        id: string;
        title: string;
        subtitle?: string | null;
        imageUrl?: string | null;
        linkUrl?: string | null;
        tone?: string | null;
      }>
    >(
      '/common/content/portal-feed/banners',
      {sourceMode, limit: maxDynamicItems},
      {signal: ctrl.signal, notifyOnError: false},
    )
      .then(res => {
        if (!ctrl.signal.aborted && Array.isArray(res)) {
          setDynamicSlides(
            res.map(item => ({
              slideId: item.id,
              title: item.title,
              subtitle: item.subtitle ?? undefined,
              imageUrl: item.imageUrl ?? undefined,
              linkUrl: item.linkUrl ?? undefined,
              tone: item.tone ?? 'PRIMARY',
            })),
          );
        }
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [context.designMode, context.tenantId, maxDynamicItems, sourceMode]);

  const rawSlides = Array.isArray(instance.config?.slides)
    ? (instance.config.slides as PortalBannerSlide[])
    : [];
  const slides = useMemo(() => {
    if (sourceMode !== 'STATIC' && dynamicSlides.length > 0) {
      return dynamicSlides;
    }
    return context.designMode ? rawSlides : rawSlides.filter(isSlideActiveNow);
  }, [rawSlides, dynamicSlides, sourceMode, context.designMode]);

  const gradientForTone = (tone?: string) => {
    switch (String(tone ?? 'PRIMARY').toUpperCase()) {
      case 'SUCCESS':
        return 'linear-gradient(135deg, #135200 0%, #389e0d 55%, #52c41a 100%)';
      case 'WARNING':
        return 'linear-gradient(135deg, #873800 0%, #d46b08 55%, #faad14 100%)';
      case 'PURPLE':
        return 'linear-gradient(135deg, #22075e 0%, #531dab 55%, #722ed1 100%)';
      default:
        return 'linear-gradient(135deg, #003a8c 0%, #0958d9 55%, #1677ff 100%)';
    }
  };

  const handleOpenSlide = (slide: PortalBannerSlide) => {
    if (context.designMode || !canOpenSlideUrl(slide.linkUrl)) return;
    const url = slide.linkUrl!.trim();
    if (url.startsWith('/')) {
      context.navigate(url);
    } else {
      window.open(url, '_blank', 'noopener,noreferrer');
    }
  };

  if (slides.length === 0) {
    return (
      <PortalWidgetFrame instance={instance} context={context} icon="PictureOutlined" title={title}>
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.bannerEmpty', '请在属性面板添加企业图文轮播幻灯片')}
        />
      </PortalWidgetFrame>
    );
  }

  return (
    <div className="sp-portal-banner-wrap">
      <Carousel autoplay={autoplaySeconds > 0 && !context.designMode} autoplaySpeed={Math.max(2000, autoplaySeconds * 1000)}>
        {slides.map((slide, idx) => {
          const sTitle = resolvePortalText(slide.titleLocalization, slide.title, context.locale);
          const sSub = resolvePortalText(slide.subtitleLocalization, slide.subtitle, context.locale);
          const hasImage = isSafeLink(slide.imageUrl);
          const clickable = !context.designMode && canOpenSlideUrl(slide.linkUrl);
          return (
            <div key={slide.slideId || idx}>
              <div
                className={`sp-portal-banner-slide ${clickable ? 'is-clickable' : ''}`}
                style={{
                  height,
                  background: hasImage
                    ? `linear-gradient(90deg, rgba(0,0,0,0.62) 0%, rgba(0,0,0,0.28) 65%, rgba(0,0,0,0.12) 100%), url("${slide.imageUrl}") center/cover no-repeat`
                    : gradientForTone(slide.tone),
                }}
                role={clickable ? 'button' : undefined}
                tabIndex={clickable ? 0 : undefined}
                onClick={() => clickable && handleOpenSlide(slide)}
                onKeyDown={e => {
                  if (clickable && (e.key === 'Enter' || e.key === ' ')) {
                    e.preventDefault();
                    handleOpenSlide(slide);
                  }
                }}
              >
                <div className="sp-portal-banner-overlay">
                  {slide.badge && <Tag color="gold" style={{width: 'fit-content'}}>{slide.badge}</Tag>}
                  <Typography.Title level={4} style={{color: '#fff', margin: '4px 0'}}>
                    {sTitle}
                  </Typography.Title>
                  {sSub && (
                    <Typography.Paragraph style={{color: 'rgba(255,255,255,0.88)', marginBottom: 0}} ellipsis={{rows: 2}}>
                      {sSub}
                    </Typography.Paragraph>
                  )}
                </div>
              </div>
            </div>
          );
        })}
      </Carousel>
    </div>
  );
}

/**
 * 7. My Schedule & Business Agenda (`personal.schedule-agenda`)
 * Aggregates personal todos, personal items, and work calendar with quick completion.
 */
export function ScheduleAgendaPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const {message} = App.useApp();
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const showTodos = instance.config?.showTodos !== false;
  const showItems = instance.config?.showItems !== false;

  interface AgendaItem {
    id: string;
    kind: 'TODO' | 'ITEM';
    title: string;
    status: string;
    dueAt?: string | null;
  }

  const [agenda, setAgenda] = useState<AgendaItem[]>([]);
  const [loading, setLoading] = useState(false);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      try {
        const tasks: Array<Promise<AgendaItem[]>> = [];
        if (showTodos) {
          tasks.push(
            get<{content?: Array<{id: string; title?: string; subject?: string; status?: string; dueAt?: string; deadline?: string}>}>(
              '/common/personal/todos',
              {page: 0, size: 8},
              {signal, notifyOnError: false},
            )
              .then(res =>
                (res?.content ?? []).map(t => ({
                  id: t.id,
                  kind: 'TODO' as const,
                  title: t.title || t.subject || t.id,
                  status: t.status || 'OPEN',
                  dueAt: t.dueAt || t.deadline || null,
                })),
              )
              .catch(() => []),
          );
        }
        if (showItems) {
          tasks.push(
            get<{content?: Array<{id: string; title?: string; subject?: string; status?: string; updatedAt?: string; dueAt?: string}>}>(
              '/common/personal/items',
              {page: 0, size: 6},
              {signal, notifyOnError: false},
            )
              .then(res =>
                (res?.content ?? []).map(it => ({
                  id: it.id,
                  kind: 'ITEM' as const,
                  title: it.title || it.subject || it.id,
                  status: it.status || 'ACTIVE',
                  dueAt: it.dueAt || it.updatedAt || null,
                })),
              )
              .catch(() => []),
          );
        }
        const results = (await Promise.all(tasks)).flat();
        if (!signal?.aborted) {
          setAgenda(results.slice(0, 10));
          setLastUpdatedAt(new Date().toISOString());
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context.designMode, showTodos, showItems],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  const completeTodo = async (todoId: string) => {
    try {
      await post(`/common/personal/todos/${encodeURIComponent(todoId)}/actions`, {action: 'COMPLETE'}, {notifyOnError: false});
      message.success(context.t('portal.widget.todoCompleted', '待办已完成'));
      void load();
    } catch (err) {
      message.error(resolveApiErrorMessage(err, context.t('portal.widget.todoActionFailed', '操作失败')));
    }
  };

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="ScheduleOutlined"
      title={title}
      badge={!context.designMode && agenda.length > 0 ? <Tag>{agenda.length}</Tag> : undefined}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.widget.agendaDesignHint', '运行时聚合展示本人近期待办、个人事项与工作日历排期')}
        </Typography.Text>
      ) : loading && agenda.length === 0 ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : agenda.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('portal.widget.agendaEmpty', '近期暂无待处理日程')} />
      ) : (
        <div className="sp-portal-list">
          {agenda.map(item => {
            const done = ['DONE', 'COMPLETED', 'CLOSED'].includes(item.status.toUpperCase());
            return (
              <div key={`${item.kind}:${item.id}`} className="sp-portal-list-row">
                <div className="sp-portal-list-main">
                  <div className="sp-portal-list-title">
                    <Tag color={item.kind === 'TODO' ? 'blue' : 'purple'} style={{margin: 0}}>
                      {item.kind === 'TODO' ? context.t('portal.widget.agendaTodo', '待办') : context.t('portal.widget.agendaItem', '事项')}
                    </Tag>
                    <span style={done ? {textDecoration: 'line-through', opacity: 0.65} : undefined}>{item.title}</span>
                  </div>
                  {item.dueAt && (
                    <div className="sp-portal-list-meta">
                      <span>{formatTemporal(item.dueAt, {locale: context.locale, kind: 'datetime'})}</span>
                    </div>
                  )}
                </div>
                <div className="sp-portal-list-actions">
                  {item.kind === 'TODO' && !done ? (
                    <TableActions
                      appearance="row"
                      selectedKeys={[]}
                      selectedRows={[]}
                      buttons={[
                        {
                          key: 'done',
                          sort: 0,
                          icon: 'CheckOutlined',
                          text: context.t('portal.widget.markDone', '完成'),
                          onClick: () => void completeTodo(item.id),
                        },
                      ]}
                    />
                  ) : (
                    <StatusTag label={item.status} tone={done ? 'success' : 'processing'} />
                  )}
                </div>
              </div>
            );
          })}
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/**
 * 8. Team & Quick Directory (`contacts.team-directory`)
 * Powered by `/common/contacts/members` and `/common/contacts/favorites` under server masking.
 */
export function TeamDirectoryPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const mode = String(instance.config?.mode ?? 'TEAM').toUpperCase();
  const limit = Math.max(1, Math.min(30, Number(instance.config?.limit ?? 10) || 10));
  const showSearch = instance.config?.showSearch !== false;

  interface ContactMemberRow {
    userId?: string;
    id?: string;
    displayName?: string;
    name?: string;
    nickname?: string;
    departmentName?: string;
    orgName?: string;
    title?: string;
    position?: string;
    email?: string;
    phone?: string;
    avatarUrl?: string;
  }

  const [keyword, setKeyword] = useState('');
  const [members, setMembers] = useState<ContactMemberRow[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (kw: string, signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      setError(null);
      try {
        if (mode === 'FAVORITES' && !kw.trim()) {
          const favs = await get<ContactMemberRow[]>('/common/contacts/favorites', undefined, {
            signal,
            notifyOnError: false,
          });
          if (!signal?.aborted) {
            setMembers(Array.isArray(favs) ? favs.slice(0, limit) : []);
            setLastUpdatedAt(new Date().toISOString());
          }
        } else {
          const page = await get<{content?: ContactMemberRow[]}>(
            '/common/contacts/members',
            {page: 0, size: limit, ...(kw.trim() ? {keyword: kw.trim()} : {})},
            {signal, notifyOnError: false},
          );
          if (!signal?.aborted) {
            setMembers(Array.isArray(page?.content) ? page.content.slice(0, limit) : []);
            setLastUpdatedAt(new Date().toISOString());
          }
        }
      } catch (err) {
        if (!signal?.aborted) {
          setError(resolveApiErrorMessage(err, context.t('portal.widget.directoryLoadFailed', '通讯录加载失败')));
          setMembers([]);
        }
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context, mode, limit],
  );

  useEffect(() => {
    const controller = new AbortController();
    const timer = window.setTimeout(() => void load(keyword, controller.signal), keyword ? 250 : 0);
    return () => {
      window.clearTimeout(timer);
      controller.abort();
    };
  }, [keyword, load, context.tenantId]);

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="TeamOutlined"
      title={title}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load(keyword)}
      extraButtons={[
        {
          key: 'openContacts',
          sort: 1,
          icon: 'ExportOutlined',
          text: context.t('portal.widget.openContacts', '通讯录'),
          onClick: () => context.navigate('/contacts/directory'),
        },
      ]}
    >
      {showSearch && !context.designMode && (
        <Input
          size="small"
          allowClear
          value={keyword}
          onChange={e => setKeyword(e.target.value)}
          prefix={createIcon('SearchOutlined')}
          placeholder={context.t('portal.widget.directorySearchPlaceholder', '按姓名、部门或岗位快速查找...')}
          style={{marginBottom: 10}}
        />
      )}
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.widget.directoryDesignHint', '运行时展示团队成员或常用联系人，遵循服务端脱敏策略')}
        </Typography.Text>
      ) : error ? (
        <Alert type="warning" showIcon title={error} />
      ) : loading && members.length === 0 ? (
        <Skeleton active paragraph={{rows: 3}} />
      ) : members.length === 0 ? (
        <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={context.t('portal.widget.directoryEmpty', '未找到匹配联系人')} />
      ) : (
        <div className="sp-portal-list">
          {members.map((m, idx) => {
            const name = m.displayName || m.name || m.nickname || '—';
            const sub = [m.departmentName || m.orgName, m.position || m.title].filter(Boolean).join(' · ');
            const contact = [m.phone, m.email].filter(Boolean).join(' / ');
            return (
              <div key={m.userId || m.id || idx} className="sp-portal-list-row">
                <Space size={10} align="center" style={{minWidth: 0, flex: 1}}>
                  <Avatar size={32} src={m.avatarUrl || undefined}>
                    {name.slice(0, 1)}
                  </Avatar>
                  <div className="sp-portal-list-main">
                    <div className="sp-portal-list-title">
                      <span>{name}</span>
                      {sub && <Typography.Text type="secondary" style={{fontSize: 12}}>{sub}</Typography.Text>}
                    </div>
                    {contact && (
                      <div className="sp-portal-list-meta">
                        <span>{contact}</span>
                      </div>
                    )}
                  </div>
                </Space>
              </div>
            );
          })}
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/**
 * 9. Enterprise Policies & Featured Docs (`storage.featured-docs`)
 * Renders uploaded object-storage policies/templates with direct preview/download.
 */
export function FeaturedDocsPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const items = Array.isArray(instance.config?.items)
    ? (instance.config.items as PortalFeaturedDocItem[]).filter(it => it?.objectId || isSafeLink(it?.url))
    : [];

  const formatSize = (bytes?: number) => {
    if (!bytes || bytes <= 0) return '';
    if (bytes < 1024) return `${bytes} B`;
    if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  };

  const openDoc = (doc: PortalFeaturedDocItem) => {
    if (context.designMode) return;
    const href = doc.objectId
      ? `/common/object-storage/objects/${encodeURIComponent(doc.objectId)}/content`
      : doc.url!;
    if (!isSafeLink(href)) return;
    window.open(href, '_blank', 'noopener,noreferrer');
  };

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="FileProtectOutlined"
      title={title}
      badge={items.length > 0 ? <Tag>{items.length}</Tag> : undefined}
    >
      {items.length === 0 ? (
        <Empty
          image={Empty.PRESENTED_IMAGE_SIMPLE}
          description={context.t('portal.widget.docsEmpty', '请在属性面板引用对象存储中的共享文件或模板')}
        />
      ) : (
        <div className="sp-portal-list">
          {items.map((doc, idx) => {
            const docTitle = resolvePortalText(doc.titleLocalization, doc.title, context.locale) || doc.fileName || `Doc ${idx + 1}`;
            return (
              <div key={doc.docId || doc.objectId || idx} className="sp-portal-list-row">
                <div className="sp-portal-list-main">
                  <div className="sp-portal-list-title">
                    {createIcon('FileTextOutlined')}
                    <span>{docTitle}</span>
                    {doc.category && <Tag style={{margin: 0}}>{doc.category}</Tag>}
                  </div>
                  {(doc.description || doc.fileName || doc.fileSize) && (
                    <div className="sp-portal-list-meta">
                      {doc.description && <span>{doc.description}</span>}
                      {doc.fileName && <span>{doc.fileName}</span>}
                      {doc.fileSize ? <span>{formatSize(doc.fileSize)}</span> : null}
                    </div>
                  )}
                </div>
                <div className="sp-portal-list-actions">
                  <TableActions
                    appearance="row"
                    selectedKeys={[]}
                    selectedRows={[]}
                    buttons={[
                      {
                        key: 'download',
                        sort: 0,
                        icon: 'DownloadOutlined',
                        text: context.t('portal.widget.downloadDoc', '查看/下载'),
                        disabled: context.designMode,
                        onClick: () => openDoc(doc),
                      },
                    ]}
                  />
                </div>
              </div>
            );
          })}
        </div>
      )}
    </PortalWidgetFrame>
  );
}

/**
 * 10. Platform Ops & Risk Overview (`ops.admin-health`)
 * Admin-only operational health overview across Scheduler, Auditing Error Logs, and Workflow.
 */
export function OpsAdminHealthWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const routePaths = useMemo(() => new Set(context.routes.map(route => route.path)), [context.routes]);
  const showScheduler = instance.config?.showScheduler !== false && routePaths.has('/scheduler/jobs');
  const showErrors =
    context.tenantId === '__system__' && instance.config?.showErrors !== false && routePaths.has('/monitoring/error-log');
  const showWorkflow =
    instance.config?.showWorkflow !== false &&
    (routePaths.has('/my/todos') || routePaths.has('/workflow/definitions') || routePaths.has('/workflow/instances'));

  interface OpsSnapshot {
    jobsTotal: number | null;
    errorsTotal: number | null;
    pendingWorkflows: number | null;
    recentErrors: Array<{id?: string; message?: string; path?: string; createdAt?: string}>;
  }

  const [snapshot, setSnapshot] = useState<OpsSnapshot | null>(null);
  const [loading, setLoading] = useState(false);
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(null);

  const load = useCallback(
    async (signal?: AbortSignal) => {
      if (context.designMode) return;
      setLoading(true);
      try {
        const [jobsRes, errRes, wfRes] = await Promise.allSettled([
          showScheduler
            ? get<{page?: {totalElements?: number}; totalElements?: number; content?: unknown[]}>('/scheduler/jobs', {page: 0, size: 5}, {signal, notifyOnError: false})
            : Promise.resolve(null),
          showErrors
            ? get<{page?: {totalElements?: number}; totalElements?: number; content?: Array<{id?: string; message?: string; path?: string; createdAt?: string}>}>('/auditing/logging/error-logs', {page: 0, size: 5}, {signal, notifyOnError: false})
            : Promise.resolve(null),
          showWorkflow
            ? get<{pendingCount?: number; pendingTasks?: number; runningInstances?: number}>('/workflow/overview', undefined, {signal, notifyOnError: false})
            : Promise.resolve(null),
        ]);
        if (signal?.aborted) return;
        const jobsData = jobsRes.status === 'fulfilled' ? jobsRes.value : null;
        const errData = errRes.status === 'fulfilled' ? errRes.value : null;
        const wfData = wfRes.status === 'fulfilled' ? wfRes.value : null;
        setSnapshot({
          jobsTotal: jobsData ? (jobsData.page?.totalElements ?? jobsData.totalElements ?? jobsData.content?.length ?? 0) : null,
          errorsTotal: errData ? (errData.page?.totalElements ?? errData.totalElements ?? errData.content?.length ?? 0) : null,
          pendingWorkflows: wfData ? (wfData.pendingCount ?? wfData.pendingTasks ?? wfData.runningInstances ?? 0) : null,
          recentErrors: errData?.content?.slice(0, 3) ?? [],
        });
        setLastUpdatedAt(new Date().toISOString());
      } finally {
        if (!signal?.aborted) setLoading(false);
      }
    },
    [context.designMode, showScheduler, showErrors, showWorkflow],
  );

  useEffect(() => {
    const controller = new AbortController();
    void load(controller.signal);
    return () => controller.abort();
  }, [load, context.tenantId]);

  const metricTiles: Array<{key: string; label: string; value: number | null; tone: StatusTone; route: string}> = [
    ...(showScheduler
      ? [{key: 'jobs', label: context.t('portal.widget.opsJobs', '调度任务'), value: snapshot?.jobsTotal ?? null, tone: 'processing' as StatusTone, route: '/scheduler/jobs'}]
      : []),
    ...(showErrors
      ? [{key: 'errors', label: context.t('portal.widget.opsErrors', '异常日志'), value: snapshot?.errorsTotal ?? null, tone: ((snapshot?.errorsTotal ?? 0) > 0 ? 'warning' : 'success') as StatusTone, route: '/monitoring/error-log'}]
      : []),
    ...(showWorkflow
      ? [{key: 'wf', label: context.t('portal.widget.opsWorkflow', '待办流程'), value: snapshot?.pendingWorkflows ?? null, tone: 'neutral' as StatusTone, route: '/my/todos'}]
      : []),
  ];

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="SafetyCertificateOutlined"
      title={title}
      loading={loading}
      lastUpdatedAt={lastUpdatedAt}
      onRefresh={() => void load()}
    >
      {context.designMode ? (
        <Typography.Text type="secondary">
          {context.t('portal.widget.opsDesignHint', '仅对具备门户管理权限的管理员可见，实时汇总调度任务、异常日志与流程积压')}
        </Typography.Text>
      ) : loading && !snapshot ? (
        <Skeleton active paragraph={{rows: 2}} />
      ) : (
        <Space orientation="vertical" size={10} style={{width: '100%'}}>
          <div className="sp-portal-ops-grid">
            {metricTiles.map(tile => (
              <div
                key={tile.key}
                className="sp-portal-ops-tile"
                role="button"
                tabIndex={0}
                onClick={() => context.navigate(tile.route)}
                onKeyDown={e => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    context.navigate(tile.route);
                  }
                }}
              >
                <Typography.Text type="secondary" style={{fontSize: 12}}>
                  {tile.label}
                </Typography.Text>
                <div className="sp-portal-ops-val">{tile.value == null ? '—' : tile.value}</div>
                <StatusTag
                  label={tile.value == null ? context.t('portal.widget.opsUnavailable', '未授权') : context.t('portal.widget.opsHealthy', '已接入')}
                  tone={tile.value == null ? 'neutral' : tile.tone}
                />
              </div>
            ))}
          </div>
          {snapshot && snapshot.recentErrors.length > 0 && (
            <div className="sp-portal-list">
              {snapshot.recentErrors.map((err, idx) => (
                <div key={err.id || idx} className="sp-portal-list-row">
                  <div className="sp-portal-list-main">
                    <div className="sp-portal-list-title">
                      <StatusTag label="ERR" tone="error" />
                      <span>{err.message || err.path || 'Error'}</span>
                    </div>
                    {err.createdAt && (
                      <div className="sp-portal-list-meta">
                        <span>{formatTemporal(err.createdAt, {locale: context.locale, kind: 'datetime'})}</span>
                      </div>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </Space>
      )}
    </PortalWidgetFrame>
  );
}

/**
 * 11. Allowlisted Trusted Embed (`extension.trusted-embed`)
 * Strictly enforces HTTPS + explicit admin host allowlist + restricted iframe sandbox.
 */
export function TrustedEmbedPortalWidget({instance, context}: PortalWidgetRendererProps) {
  const title = resolvePortalText(instance.titleLocalization, instance.title, context.locale);
  const url = String(instance.config?.url ?? '').trim();
  const allowedHosts = Array.isArray(instance.config?.allowedHosts)
    ? (instance.config.allowedHosts as string[]).map(h => String(h ?? '').trim().toLowerCase()).filter(Boolean)
    : [];
  const height = Math.max(180, Math.min(1200, Number(instance.config?.height ?? 360) || 360));
  const allowForms = Boolean(instance.config?.allowForms);
  const allowPopups = instance.config?.allowPopups !== false;

  const t = context.t;
  const validated = useMemo(() => {
    if (!url) return {ok: false as const, reason: t('portal.widget.embedEmpty', '请在属性面板配置受信任 HTTPS 地址与白名单域名')};
    try {
      const parsed = new URL(url);
      if (parsed.protocol !== 'https:') {
        return {ok: false as const, reason: t('portal.error.embedHttpsRequired', '仅允许 HTTPS 协议地址')};
      }
      const host = parsed.hostname.toLowerCase();
      const matched = allowedHosts.some(allowed => host === allowed || host.endsWith(`.${allowed}`));
      if (!matched) {
        return {ok: false as const, reason: t('portal.error.embedHostNotAllowed', '目标域名不在受信任白名单内')};
      }
      return {ok: true as const, href: parsed.toString(), host};
    } catch {
      return {ok: false as const, reason: t('portal.error.embedInvalidUrl', '嵌入地址格式无效')};
    }
  }, [url, allowedHosts, t]);

  const sandboxTokens = ['allow-scripts', 'allow-same-origin'];
  if (allowForms) sandboxTokens.push('allow-forms');
  if (allowPopups) sandboxTokens.push('allow-popups');

  return (
    <PortalWidgetFrame
      instance={instance}
      context={context}
      icon="GlobalOutlined"
      title={title}
      badge={validated.ok ? <Tag color="cyan">{validated.host}</Tag> : undefined}
      extraButtons={
        validated.ok
          ? [
              {
                key: 'openExternal',
                sort: 1,
                icon: 'ExportOutlined',
                text: context.t('portal.widget.openExternal', '新窗口打开'),
                onClick: () => window.open(validated.href, '_blank', 'noopener,noreferrer'),
              },
            ]
          : undefined
      }
    >
      {!validated.ok ? (
        <Alert type="warning" showIcon title={validated.reason} />
      ) : context.designMode ? (
        <Alert
          type="info"
          showIcon
          title={context.t('portal.widget.embedDesignHint', '受控白名单外部嵌入已就绪')}
          description={`${validated.href} (sandbox: ${sandboxTokens.join(' ')})`}
        />
      ) : (
        <iframe
          title={title}
          src={validated.href}
          sandbox={sandboxTokens.join(' ')}
          referrerPolicy="no-referrer"
          loading="lazy"
          style={{width: '100%', height, border: 'none', borderRadius: 6}}
        />
      )}
    </PortalWidgetFrame>
  );
}
