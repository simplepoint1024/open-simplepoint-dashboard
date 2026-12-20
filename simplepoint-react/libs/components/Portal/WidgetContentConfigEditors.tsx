import {get} from '@simplepoint/shared/api/methods';
import {Alert, App, Input, InputNumber, Select, Space, Switch, Tag} from 'antd';
import {useEffect, useState} from 'react';
import {fetchAssistantAgents} from '../AiCopilot/api';
import type {AgentView} from '../AiCopilot/types';
import TableActions from '../Table/Actions';
import {uploadPortalStorageFile} from './api';
import type {PortalBannerSlide, PortalFeaturedDocItem, PortalWidgetInstance} from './types';
import {TONE_OPTIONS, parseQuickPromptsInput} from './widgetConfigUtils.ts';

export type FileUploadTrigger = (accept: string, handler: (file: File) => Promise<void>) => void;

interface StorageObjectOption {
  id: string;
  originalFileName?: string;
  fileName?: string;
  contentLength?: number;
  directory?: string;
}

function usePublishedPortalAgents(surface?: string) {
  const [agents, setAgents] = useState<AgentView[]>([]);
  useEffect(() => {
    const ctrl = new AbortController();
    fetchAssistantAgents(surface, ctrl.signal)
      .then(list => {
        if (!ctrl.signal.aborted) setAgents(list ?? []);
      })
      .catch(() => {});
    return () => ctrl.abort();
  }, [surface]);
  return agents;
}

export function AiAssistantConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const agents = usePublishedPortalAgents();
  const prompts = Array.isArray(widget.config?.quickPrompts) ? (widget.config.quickPrompts as string[]) : [];
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">关联默认智能体（引用 AI 编排中心已发布智能体）</span>
        <Select
          size="small"
          allowClear
          showSearch
          optionFilterProp="label"
          disabled={disabled}
          placeholder="默认使用全局智能助手"
          value={typeof widget.config?.agentCode === 'string' && widget.config.agentCode ? widget.config.agentCode : undefined}
          options={agents.map(a => ({value: a.code, label: `${a.name} (${a.code})`}))}
          onChange={val => updateConfig({agentCode: val ?? ''})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">输入框引导语</span>
        <Input
          size="small"
          disabled={disabled}
          value={String(widget.config?.placeholder ?? '')}
          onChange={e => updateConfig({placeholder: e.target.value})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">快捷提问芯片（每行一条，最多 8 条）</span>
        <Input.TextArea
          rows={4}
          disabled={disabled}
          value={prompts.join('\n')}
          onChange={e => updateConfig({quickPrompts: parseQuickPromptsInput(e.target.value, 8)})}
        />
      </div>
    </div>
  );
}

export function AiAgentChatConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const agents = usePublishedPortalAgents('PORTAL');
  const prompts = Array.isArray(widget.config?.quickPrompts) ? (widget.config.quickPrompts as string[]) : [];
  return (
    <div className="sp-portal-prop-section">
      <Alert
        type="info"
        showIcon
        title="直接引用「AI 编排中心 -> 智能体管理」中已发布的智能体，自动遵循其模型、工具与权限边界。"
      />
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">绑定智能体</span>
        <Select
          size="small"
          showSearch
          optionFilterProp="label"
          disabled={disabled}
          value={String(widget.config?.agentCode ?? 'global-copilot')}
          options={
            agents.length > 0
              ? agents.map(a => ({value: a.code, label: `${a.name} (${a.code})`}))
              : [{value: String(widget.config?.agentCode ?? 'global-copilot'), label: String(widget.config?.agentCode ?? 'global-copilot')}]
          }
          onChange={val => updateConfig({agentCode: val})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">允许用户切换模型与思考强度</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showControls !== false}
          onChange={showControls => updateConfig({showControls})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">输入框引导语</span>
        <Input
          size="small"
          disabled={disabled}
          value={String(widget.config?.placeholder ?? '')}
          onChange={e => updateConfig({placeholder: e.target.value})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">推荐提问（每行一条，最多 6 条）</span>
        <Input.TextArea
          rows={4}
          disabled={disabled}
          value={prompts.join('\n')}
          onChange={e => updateConfig({quickPrompts: parseQuickPromptsInput(e.target.value, 6)})}
        />
      </div>
    </div>
  );
}

export function ContentAnnouncementsConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  return (
    <div className="sp-portal-prop-section">
      <Alert
        type="info"
        showIcon
        title="实时引用「企业内容中心 -> 通知公告」已发布记录，支持置顶高亮与员工在线签收。"
      />
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">按公告分类筛选</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.category ?? 'ALL')}
          onChange={category => updateConfig({category})}
          options={[
            {value: 'ALL', label: '全部分类'},
            {value: 'GENERAL', label: '综合通知'},
            {value: 'URGENT', label: '紧急通知'},
            {value: 'HR', label: '人事通知'},
            {value: 'FINANCE', label: '财务通知'},
            {value: 'IT', label: 'IT 运维'},
            {value: 'ADMIN', label: '行政通知'},
          ]}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">展示条数 (1 - 15)</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={15}
          value={Number(widget.config?.limit ?? 6)}
          onChange={v => updateConfig({limit: typeof v === 'number' ? v : 6})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">仅展示待我签收公告</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={Boolean(widget.config?.unackedOnly)}
          onChange={unackedOnly => updateConfig({unackedOnly})}
        />
      </div>
    </div>
  );
}

export function ContentPoliciesConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  return (
    <div className="sp-portal-prop-section">
      <Alert
        type="info"
        showIcon
        title="实时引用「企业内容中心 -> 规章制度」现行有效制度，自动关联版本与 AI 知识库，无需在门户重复上传。"
      />
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">按制度领域筛选</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.category ?? 'ALL')}
          onChange={category => updateConfig({category})}
          options={[
            {value: 'ALL', label: '全部制度领域'},
            {value: 'HR', label: '人事行政'},
            {value: 'FINANCE', label: '财务管理'},
            {value: 'IT_SECURITY', label: '信息安全'},
            {value: 'COMPLIANCE', label: '法务合规'},
            {value: 'ADMIN', label: '综合行政'},
            {value: 'OPERATIONS', label: '运营管理'},
          ]}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">展示条数 (1 - 15)</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={15}
          value={Number(widget.config?.limit ?? 6)}
          onChange={v => updateConfig({limit: typeof v === 'number' ? v : 6})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">仅展示待我签收制度</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={Boolean(widget.config?.unackedOnly)}
          onChange={unackedOnly => updateConfig({unackedOnly})}
        />
      </div>
    </div>
  );
}

export function ContentNewsFeedConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  return (
    <div className="sp-portal-prop-section">
      <Alert
        type="info"
        showIcon
        title="实时引用「企业内容中心 -> 新闻动态」已发布图文资讯，支持互动点赞与详情查阅。"
      />
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">按新闻栏目筛选</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.channel ?? 'ALL')}
          onChange={channel => updateConfig({channel})}
          options={[
            {value: 'ALL', label: '全部栏目'},
            {value: 'COMPANY', label: '公司要闻'},
            {value: 'PRODUCT', label: '产品动态'},
            {value: 'CULTURE', label: '团队文化'},
            {value: 'HONOR', label: '荣誉喜报'},
            {value: 'EVENT', label: '活动纪实'},
            {value: 'INDUSTRY', label: '行业资讯'},
          ]}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">展示条数 (1 - 12)</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={12}
          value={Number(widget.config?.limit ?? 5)}
          onChange={v => updateConfig({limit: typeof v === 'number' ? v : 5})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">仅展示头条新闻</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={Boolean(widget.config?.headlineOnly)}
          onChange={headlineOnly => updateConfig({headlineOnly})}
        />
      </div>
    </div>
  );
}

export function BannerCarouselConfigEditor({
  widget,
  disabled,
  uploadingKey,
  setUploadingKey,
  triggerFileUpload,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  uploadingKey: string | null;
  setUploadingKey: (key: string | null) => void;
  triggerFileUpload: FileUploadTrigger;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const {message} = App.useApp();
  const sourceMode = String(widget.config?.sourceMode ?? 'CONTENT_NEWS');
  const slides = Array.isArray(widget.config?.slides) ? (widget.config.slides as PortalBannerSlide[]) : [];

  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">轮播数据来源</span>
        <Select
          size="small"
          disabled={disabled}
          value={sourceMode}
          onChange={v => updateConfig({sourceMode: v})}
          options={[
            {value: 'CONTENT_NEWS', label: '自动引用「新闻动态」轮播推荐'},
            {value: 'CONTENT_MIXED', label: '引用「新闻动态 + 置顶通知公告」混排'},
            {value: 'STATIC', label: '仅使用手动静态幻灯片'},
          ]}
        />
      </div>
      {sourceMode !== 'STATIC' ? (
        <div className="sp-portal-prop-field">
          <span className="sp-portal-prop-label">自动拉取最大条数 (1 - 10)</span>
          <InputNumber
            size="small"
            style={{width: '100%'}}
            disabled={disabled}
            min={1}
            max={10}
            value={Number(widget.config?.maxDynamicItems ?? 5)}
            onChange={v => updateConfig({maxDynamicItems: typeof v === 'number' ? v : 5})}
          />
        </div>
      ) : null}
      <div className="sp-portal-prop-row">
        <InputNumber
          size="small"
          style={{flex: 1}}
          disabled={disabled}
          min={0}
          max={60}
          addonBefore="轮播秒"
          value={Number(widget.config?.autoplaySeconds ?? 6)}
          onChange={v => updateConfig({autoplaySeconds: typeof v === 'number' ? v : 6})}
        />
        <InputNumber
          size="small"
          style={{flex: 1}}
          disabled={disabled}
          min={120}
          max={480}
          addonBefore="高度"
          value={Number(widget.config?.height ?? 200)}
          onChange={v => updateConfig({height: typeof v === 'number' ? v : 200})}
        />
      </div>

      {sourceMode === 'CONTENT_NEWS' ? (
        <Alert
          type="info"
          showIcon
          title="轮播内容由「企业内容中心 -> 新闻动态」中勾选“推送至门户轮播横幅”的文章自动驱动。"
        />
      ) : (
        <>
          {slides.map((slide, idx) => (
            <div
              key={slide.slideId ?? idx}
              style={{
                padding: 8,
                borderRadius: 6,
                border: '1px solid var(--ant-color-border-secondary)',
                display: 'flex',
                flexDirection: 'column',
                gap: 6,
              }}
            >
              <Input
                size="small"
                disabled={disabled}
                placeholder="横幅主标题"
                value={slide.title}
                onChange={e => {
                  const next = [...slides];
                  next[idx] = {...slide, title: e.target.value};
                  updateConfig({slides: next});
                }}
              />
              <Input
                size="small"
                disabled={disabled}
                placeholder="副标题说明"
                value={slide.subtitle ?? ''}
                onChange={e => {
                  const next = [...slides];
                  next[idx] = {...slide, subtitle: e.target.value};
                  updateConfig({slides: next});
                }}
              />
              <div className="sp-portal-prop-row">
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="徽章（如 焦点）"
                  value={slide.badge ?? ''}
                  onChange={e => {
                    const next = [...slides];
                    next[idx] = {...slide, badge: e.target.value};
                    updateConfig({slides: next});
                  }}
                />
                <Select
                  size="small"
                  disabled={disabled}
                  style={{width: 96}}
                  value={slide.tone || 'PRIMARY'}
                  options={[...TONE_OPTIONS]}
                  onChange={tone => {
                    const next = [...slides];
                    next[idx] = {...slide, tone};
                    updateConfig({slides: next});
                  }}
                />
              </div>
              <Input
                size="small"
                disabled={disabled}
                placeholder="点击跳转链接（/路由 或 https://...）"
                value={slide.linkUrl ?? ''}
                onChange={e => {
                  const next = [...slides];
                  next[idx] = {...slide, linkUrl: e.target.value};
                  updateConfig({slides: next});
                }}
              />
              <div className="sp-portal-prop-row">
                <Input
                  size="small"
                  disabled={disabled}
                  placeholder="封面图地址"
                  value={slide.imageUrl ?? ''}
                  onChange={e => {
                    const next = [...slides];
                    next[idx] = {...slide, imageUrl: e.target.value};
                    updateConfig({slides: next});
                  }}
                />
                <TableActions
                  appearance="row"
                  selectedKeys={[]}
                  selectedRows={[]}
                  buttons={[
                    {
                      key: 'uploadImg',
                      sort: 0,
                      icon: 'UploadOutlined',
                      iconOnly: true,
                      loading: uploadingKey === `slide_${idx}`,
                      disabled,
                      title: '上传封面图片',
                      onClick: () =>
                        triggerFileUpload('image/*', async file => {
                          setUploadingKey(`slide_${idx}`);
                          try {
                            const uploaded = await uploadPortalStorageFile(file);
                            const next = [...slides];
                            next[idx] = {
                              ...slide,
                              imageUrl: `/common/object-storage/images/${encodeURIComponent(uploaded.id)}`,
                            };
                            updateConfig({slides: next});
                            message.success('封面图片已上传');
                          } catch {
                            message.error('封面图片上传失败');
                          } finally {
                            setUploadingKey(null);
                          }
                        }),
                    },
                    {
                      key: 'rmSlide',
                      sort: 1,
                      icon: 'DeleteOutlined',
                      iconOnly: true,
                      danger: true,
                      disabled,
                      onClick: () => updateConfig({slides: slides.filter((_, i) => i !== idx)}),
                    },
                  ]}
                />
              </div>
            </div>
          ))}
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'addSlide',
                sort: 0,
                icon: 'PlusOutlined',
                text: '添加补充幻灯片',
                disabled: disabled || slides.length >= 10,
                onClick: () =>
                  updateConfig({
                    slides: [
                      ...slides,
                      {
                        slideId: `slide_${Date.now()}`,
                        title: '企业重要宣导横幅',
                        subtitle: '支持配置站内路由或 HTTPS 跳转',
                        badge: '焦点',
                        tone: 'PRIMARY',
                        linkUrl: '/content/news',
                      },
                    ],
                  }),
              },
            ]}
          />
        </>
      )}
    </div>
  );
}

/**
 * Config editor for `storage.featured-docs`: references EXISTING files from Object Storage
 * (never uploads policy documents inside Portal Designer; policies belong in `content.policies`).
 */
export function FeaturedDocsConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const items = Array.isArray(widget.config?.items) ? (widget.config.items as PortalFeaturedDocItem[]) : [];
  const [storageFiles, setStorageFiles] = useState<StorageObjectOption[]>([]);
  const [loadingFiles, setLoadingFiles] = useState(false);

  useEffect(() => {
    const ctrl = new AbortController();
    setLoadingFiles(true);
    get<{content?: StorageObjectOption[]}>(
      '/common/object-storage/objects',
      {page: 0, size: 50, sort: 'createdAt,desc'},
      {signal: ctrl.signal, notifyOnError: false},
    )
      .then(res => {
        if (!ctrl.signal.aborted) setStorageFiles(res?.content ?? []);
      })
      .catch(() => {})
      .finally(() => {
        if (!ctrl.signal.aborted) setLoadingFiles(false);
      });
    return () => ctrl.abort();
  }, []);

  const handleSelectExistingObject = (objectId: string) => {
    const found = storageFiles.find(f => f.id === objectId);
    if (!found || items.length >= 20) return;
    if (items.some(it => it.objectId === objectId)) return;
    const displayName = found.originalFileName || found.fileName || objectId;
    updateConfig({
      items: [
        ...items,
        {
          docId: `doc_${Date.now()}`,
          objectId: found.id,
          title: displayName,
          fileName: displayName,
          fileSize: found.contentLength,
          category: '共享文件',
        },
      ],
    });
  };

  return (
    <div className="sp-portal-prop-section">
      <Alert
        type="info"
        showIcon
        title="公司规章制度请直接使用「规章制度速查」组件同步企业内容中心；本组件仅引用对象存储中已有共享文件或模板。"
      />

      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">从统一对象存储中挑选已有文件</span>
        <Select
          size="small"
          showSearch
          optionFilterProp="label"
          loading={loadingFiles}
          disabled={disabled || items.length >= 20}
          value={undefined}
          placeholder="搜索并选择对象存储中的文件..."
          options={storageFiles
            .filter(f => !items.some(it => it.objectId === f.id))
            .map(f => ({
              value: f.id,
              label: f.originalFileName || f.fileName || f.id,
            }))}
          onChange={handleSelectExistingObject}
        />
      </div>

      {items.map((doc, idx) => (
        <div
          key={doc.docId ?? idx}
          style={{
            padding: 8,
            borderRadius: 6,
            border: '1px solid var(--ant-color-border-secondary)',
            display: 'flex',
            flexDirection: 'column',
            gap: 6,
          }}
        >
          <div className="sp-portal-prop-row">
            <Input
              size="small"
              disabled={disabled}
              placeholder="展示名称"
              value={doc.title}
              onChange={e => {
                const next = [...items];
                next[idx] = {...doc, title: e.target.value};
                updateConfig({items: next});
              }}
            />
            <TableActions
              appearance="row"
              selectedKeys={[]}
              selectedRows={[]}
              buttons={[
                {
                  key: 'rmDoc',
                  sort: 0,
                  icon: 'DeleteOutlined',
                  iconOnly: true,
                  danger: true,
                  disabled,
                  onClick: () => updateConfig({items: items.filter((_, i) => i !== idx)}),
                },
              ]}
            />
          </div>
          <div className="sp-portal-prop-row">
            <Input
              size="small"
              disabled={disabled}
              placeholder="标签（如 常用模板）"
              value={doc.category ?? ''}
              onChange={e => {
                const next = [...items];
                next[idx] = {...doc, category: e.target.value};
                updateConfig({items: next});
              }}
            />
            {doc.objectId ? <Tag color="blue">引用对象存储</Tag> : null}
          </div>
          {!doc.objectId ? (
            <Input
              size="small"
              disabled={disabled}
              placeholder="站内路由（如 /content/policies）或安全 HTTPS 链接"
              value={doc.url ?? ''}
              onChange={e => {
                const next = [...items];
                next[idx] = {...doc, url: e.target.value};
                updateConfig({items: next});
              }}
            />
          ) : null}
        </div>
      ))}

      <Space size={8} wrap>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addDocLink',
              sort: 0,
              icon: 'LinkOutlined',
              text: '添加站内/安全文档链接',
              disabled: disabled || items.length >= 20,
              onClick: () =>
                updateConfig({
                  items: [
                    ...items,
                    {
                      docId: `doc_${Date.now()}`,
                      title: '常用业务模板链接',
                      category: '常用模板',
                      url: '/content/policies',
                    },
                  ],
                }),
            },
          ]}
        />
      </Space>
    </div>
  );
}
