import {useDraggable} from '@dnd-kit/core';
import {CSS} from '@dnd-kit/utilities';
import TableActions from '../Table/Actions';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {HolderOutlined, createIcon} from '@simplepoint/shared/types/icon';
import {Card, Space, Tag, Typography, theme} from 'antd';
import {PALETTE_TEMPLATES, type PaletteTemplateDescriptor, type PaletteTemplateId} from './types';

export interface ComponentPaletteProps {
  disabled?: boolean;
  onAddTemplate: (templateId: PaletteTemplateId) => void;
}

function DraggablePaletteCard({
  template,
  disabled,
  onAddTemplate,
}: {
  template: PaletteTemplateDescriptor;
  disabled?: boolean;
  onAddTemplate: (templateId: PaletteTemplateId) => void;
}) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const {attributes, listeners, setNodeRef, setActivatorNodeRef, transform, isDragging} = useDraggable({
    id: `palette:${template.id}`,
    disabled,
    data: {kind: 'palette', templateId: template.id},
  });

  return (
    <div
      ref={setNodeRef}
      data-testid={`palette-template-${template.id}`}
      style={{
        transform: CSS.Translate.toString(transform),
        opacity: isDragging ? 0.55 : 1,
        transition: isDragging ? undefined : 'box-shadow 150ms ease, border-color 150ms ease',
      }}
    >
      <Card
        size="small"
        hoverable={!disabled}
        styles={{body: {padding: '10px 12px'}}}
        style={{
          borderColor: isDragging ? token.colorPrimary : token.colorBorderSecondary,
          cursor: disabled ? 'not-allowed' : 'pointer',
        }}
        onClick={() => {
          if (!disabled) {
            onAddTemplate(template.id);
          }
        }}
      >
        <div style={{display: 'flex', alignItems: 'flex-start', gap: 10}}>
          <span
            ref={setActivatorNodeRef}
            {...attributes}
            {...listeners}
            aria-label={`${t('plugins.designer.dragTemplate', '拖拽模板到画布')} ${template.title}`}
            onClick={(event) => event.stopPropagation()}
            style={{
              cursor: disabled ? 'not-allowed' : 'grab',
              touchAction: 'none',
              color: token.colorTextTertiary,
              padding: '2px 2px',
              display: 'inline-flex',
              alignItems: 'center',
              flexShrink: 0,
            }}
          >
            <HolderOutlined />
          </span>

          <div
            style={{
              width: 32,
              height: 32,
              borderRadius: token.borderRadius,
              background: token.colorPrimaryBg,
              border: `1px solid ${token.colorPrimaryBorder}`,
              color: token.colorPrimary,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              fontSize: 16,
              flexShrink: 0,
            }}
          >
            {createIcon(template.icon)}
          </div>

          <div style={{flex: 1, minWidth: 0}}>
            <Space size={6} wrap style={{marginBottom: 2}}>
              <Typography.Text strong style={{fontSize: 13}}>
                {template.title}
              </Typography.Text>
              <Tag color={template.color} style={{marginInlineEnd: 0, fontSize: 11}}>
                {template.badge}
              </Tag>
            </Space>
            <Typography.Paragraph type="secondary" style={{marginBottom: 6, fontSize: 12, lineHeight: 1.4}}>
              {template.subtitle}
            </Typography.Paragraph>
            <div onClick={(event) => event.stopPropagation()}>
              <TableActions
                appearance="row"
                selectedKeys={[]}
                selectedRows={[]}
                buttons={[
                  {
                    key: `add-${template.id}`,
                    sort: 1,
                    icon: 'PlusOutlined',
                    text: t('plugins.designer.addToCanvas', '添加到画布'),
                    disabled,
                    onClick: () => onAddTemplate(template.id),
                  },
                ]}
              />
            </div>
          </div>
        </div>
      </Card>
    </div>
  );
}

/** Left visual palette listing pre-built Tier 3 low-code extension templates. */
export default function ComponentPalette({disabled, onAddTemplate}: ComponentPaletteProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        display: 'flex',
        flexDirection: 'column',
        borderRight: `1px solid ${token.colorBorderSecondary}`,
        background: token.colorBgContainer,
      }}
    >
      <div
        style={{
          padding: '12px 14px',
          borderBottom: `1px solid ${token.colorBorderSecondary}`,
          flexShrink: 0,
        }}
      >
        <Typography.Text strong style={{fontSize: 14}}>
          {t('plugins.designer.paletteTitle', '扩展模板库')}
        </Typography.Text>
        <div>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {t('plugins.designer.paletteHint', '点击或拖拽模板卡片到中间画布')}
          </Typography.Text>
        </div>
      </div>

      <div style={{flex: 1, minHeight: 0, overflow: 'auto', padding: 12}}>
        <Space orientation="vertical" size={10} style={{width: '100%'}}>
          {PALETTE_TEMPLATES.map((template) => (
            <DraggablePaletteCard
              key={template.id}
              template={template}
              disabled={disabled}
              onAddTemplate={onAddTemplate}
            />
          ))}
        </Space>
      </div>
    </div>
  );
}
