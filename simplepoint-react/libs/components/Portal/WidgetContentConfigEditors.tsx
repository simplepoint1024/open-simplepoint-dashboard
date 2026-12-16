import {App, Input, InputNumber, Select, Space, Tag} from 'antd';
import TableActions from '../Table/Actions';
import {uploadPortalStorageFile} from './api';
import type {PortalBannerSlide, PortalFeaturedDocItem, PortalWidgetInstance} from './types';
import {TONE_OPTIONS, parseQuickPromptsInput} from './widgetConfigUtils.ts';

export type FileUploadTrigger = (accept: string, handler: (file: File) => Promise<void>) => void;

export function AiAssistantConfigEditor({
  widget,
  disabled,
  updateConfig,
}: {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}) {
  const prompts = Array.isArray(widget.config?.quickPrompts) ? (widget.config.quickPrompts as string[]) : [];
  return (
    <div className="sp-portal-prop-section">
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
  const slides = Array.isArray(widget.config?.slides) ? (widget.config.slides as PortalBannerSlide[]) : [];

  return (
    <div className="sp-portal-prop-section">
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
              placeholder="徽章（如 公告）"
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
              placeholder="封面图地址（可点击右侧上传）"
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
            text: '添加轮播横幅',
            disabled: disabled || slides.length >= 10,
            onClick: () =>
              updateConfig({
                slides: [
                  ...slides,
                  {
                    slideId: `slide_${Date.now()}`,
                    title: '企业重要宣导横幅',
                    subtitle: '支持上传对象存储图片与配置站内/HTTPS跳转',
                    badge: '焦点',
                    tone: 'PRIMARY',
                    linkUrl: '/dashboard',
                  },
                ],
              }),
          },
        ]}
      />
    </div>
  );
}

export function FeaturedDocsConfigEditor({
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
  const items = Array.isArray(widget.config?.items) ? (widget.config.items as PortalFeaturedDocItem[]) : [];

  return (
    <div className="sp-portal-prop-section">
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
              placeholder="制度/模板名称"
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
              placeholder="分类（如 财务制度）"
              value={doc.category ?? ''}
              onChange={e => {
                const next = [...items];
                next[idx] = {...doc, category: e.target.value};
                updateConfig({items: next});
              }}
            />
            {doc.objectId && <Tag color="green">已上传</Tag>}
          </div>
          {!doc.objectId && (
            <Input
              size="small"
              disabled={disabled}
              placeholder="或填写安全文档链接（/ 或 https://...）"
              value={doc.url ?? ''}
              onChange={e => {
                const next = [...items];
                next[idx] = {...doc, url: e.target.value};
                updateConfig({items: next});
              }}
            />
          )}
        </div>
      ))}
      <Space size={8} wrap>
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'uploadDoc',
              sort: 0,
              type: 'primary',
              icon: 'UploadOutlined',
              text: '上传制度文件',
              loading: uploadingKey === 'doc_new',
              disabled: disabled || items.length >= 20,
              onClick: () =>
                triggerFileUpload('*/*', async file => {
                  setUploadingKey('doc_new');
                  try {
                    const uploaded = await uploadPortalStorageFile(file);
                    updateConfig({
                      items: [
                        ...items,
                        {
                          docId: `doc_${Date.now()}`,
                          objectId: uploaded.id,
                          title: uploaded.originalFileName || file.name,
                          fileName: uploaded.originalFileName || file.name,
                          fileSize: uploaded.contentLength ?? file.size,
                          category: '企业制度',
                        },
                      ],
                    });
                    message.success('文件已上传至对象存储');
                  } catch {
                    message.error('文件上传失败');
                  } finally {
                    setUploadingKey(null);
                  }
                }),
            },
            {
              key: 'addDocLink',
              sort: 1,
              icon: 'PlusOutlined',
              text: '添加文档链接',
              disabled: disabled || items.length >= 20,
              onClick: () =>
                updateConfig({
                  items: [
                    ...items,
                    {
                      docId: `doc_${Date.now()}`,
                      title: '标准报销与合同模板',
                      category: '常用模板',
                      url: '/dashboard',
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
