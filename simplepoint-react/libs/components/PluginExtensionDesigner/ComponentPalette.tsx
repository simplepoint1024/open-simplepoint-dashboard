import {useDraggable} from '@dnd-kit/core';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Tag, Tooltip, Typography, theme} from 'antd';
import {useEffect, useRef} from 'react';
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
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `palette:${template.id}`,
    disabled,
    data: {kind: 'palette', templateId: template.id},
  });
  const draggedRef = useRef(false);
  useEffect(() => {
    if (isDragging) {
      draggedRef.current = true;
      return;
    }
    if (!draggedRef.current) return;
    const timer = setTimeout(() => {
      draggedRef.current = false;
    }, 0);
    return () => clearTimeout(timer);
  }, [isDragging]);

  return (
    <div
      data-testid={`palette-template-${template.id}`}
      style={{
        display: 'flex',
        minWidth: 0,
        opacity: isDragging ? 0.45 : 1,
      }}
    >
      <Tooltip title={template.subtitle} placement="right" mouseEnterDelay={0.4}>
        <button
          ref={setNodeRef}
          type="button"
          disabled={disabled}
          aria-label={`${template.title} - ${t('plugins.designer.addToCanvas', '添加到画布')}`}
          {...attributes}
          {...listeners}
          onClick={() => {
            if (draggedRef.current) {
              draggedRef.current = false;
              return;
            }
            if (!disabled) {
              onAddTemplate(template.id);
            }
          }}
          style={{
            display: 'flex',
            flexDirection: 'column',
            alignItems: 'center',
            justifyContent: 'center',
            gap: 6,
            width: '100%',
            minWidth: 0,
            padding: '12px 8px',
            borderRadius: token.borderRadius,
            border: `1px solid ${isDragging ? token.colorPrimary : token.colorBorderSecondary}`,
            background: token.colorFillQuaternary,
            color: token.colorText,
            font: 'inherit',
            cursor: disabled ? 'not-allowed' : 'grab',
            touchAction: 'none',
            userSelect: 'none',
            opacity: disabled ? 0.55 : 1,
            transition: 'border-color 150ms ease, background-color 150ms ease',
          }}
        >
          <span
            aria-hidden="true"
            style={{
              width: 34,
              height: 34,
              borderRadius: token.borderRadius,
              background: token.colorPrimaryBg,
              border: `1px solid ${token.colorPrimaryBorder}`,
              color: token.colorPrimary,
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
              fontSize: 16,
              flexShrink: 0,
            }}
          >
            {createIcon(template.icon)}
          </span>
          <span
            title={template.title}
            style={{
              maxWidth: '100%',
              fontSize: 12,
              fontWeight: 500,
              lineHeight: 1.3,
              textAlign: 'center',
              overflow: 'hidden',
              textOverflow: 'ellipsis',
              whiteSpace: 'nowrap',
            }}
          >
            {template.title}
          </span>
          <Tag color={template.color} style={{marginInlineEnd: 0, fontSize: 10, lineHeight: '16px'}}>
            {template.badge}
          </Tag>
        </button>
      </Tooltip>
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
        <div
          style={{
            display: 'grid',
            gridTemplateColumns: 'repeat(2, minmax(0, 1fr))',
            gap: 8,
          }}
        >
          {PALETTE_TEMPLATES.map((template) => (
            <DraggablePaletteCard
              key={template.id}
              template={template}
              disabled={disabled}
              onAddTemplate={onAddTemplate}
            />
          ))}
        </div>
      </div>
    </div>
  );
}
