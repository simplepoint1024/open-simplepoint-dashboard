import {useDraggable} from '@dnd-kit/core';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Collapse, Tooltip} from 'antd';
import {useEffect, useRef} from 'react';
import {resolvePortalText} from './model';
import {MAX_PORTAL_WIDGETS, type PortalWidgetDefinition, type PortalWidgetInstance, type WidgetCategory} from './types';

export type PortalDesignerDragPayload =
  {source: 'catalog'; definition: PortalWidgetDefinition} | {source: 'widget'; instanceId: string};

const CATEGORY_ORDER: WidgetCategory[] = [
  'COLLABORATION',
  'ANALYTICS',
  'LOWCODE',
  'CONTENT',
  'GOVERNANCE',
  'INFRASTRUCTURE',
  'EXTENSION',
];

export interface PortalDesignerPaletteProps {
  catalog: readonly PortalWidgetDefinition[];
  widgets: readonly PortalWidgetInstance[];
  locale: string;
  saving: boolean;
  t: (key: string, fallback?: string) => string;
  onAddWidget: (definition: PortalWidgetDefinition) => void;
}

export function PortalDesignerPalette({catalog, widgets, locale, saving, t, onAddWidget}: PortalDesignerPaletteProps) {
  return (
    <aside className="sp-portal-designer-left" aria-label={t('portal.designer.palette', '组件物料库')}>
      <div className="sp-portal-palette-header">{t('portal.designer.palette', '组件物料库')}</div>
      <div className="sp-portal-palette-scroll">
        <Collapse
          ghost
          size="small"
          defaultActiveKey={CATEGORY_ORDER}
          items={CATEGORY_ORDER.filter((cat) => catalog.some((w) => w.category === cat)).map((category) => ({
            key: category,
            label:
              category === 'COLLABORATION'
                ? t('portal.category.COLLABORATION', '日常协作')
                : category === 'ANALYTICS'
                  ? t('portal.category.ANALYTICS', '驾驶舱与指标')
                  : category === 'LOWCODE'
                    ? t('portal.category.LOWCODE', '低代码业务')
                    : category === 'CONTENT'
                      ? t('portal.category.CONTENT', '公告与导航')
                      : category === 'GOVERNANCE'
                        ? t('portal.category.GOVERNANCE', '治理与运维')
                        : category === 'INFRASTRUCTURE'
                          ? t('portal.category.INFRASTRUCTURE', '基础设施与监控')
                          : category === 'EXTENSION'
                            ? t('portal.category.EXTENSION', '客制化扩展')
                            : category,
            children: (
              <div className="sp-portal-palette-list">
                {catalog
                  .filter((w) => w.category === category)
                  .map((def) => {
                    const disabledItem =
                      saving ||
                      widgets.length >= MAX_PORTAL_WIDGETS ||
                      (!def.allowMultiple && widgets.some((w) => w.widgetType === def.widgetType));
                    return (
                      <DraggableCatalogItem
                        key={def.widgetType}
                        definition={def}
                        locale={locale}
                        disabled={disabledItem}
                        onAdd={() => onAddWidget(def)}
                      />
                    );
                  })}
              </div>
            ),
          }))}
        />
      </div>
    </aside>
  );
}

export function PortalDesignerDragGhost({
  activeDrag,
  widgets,
  locale,
}: {
  activeDrag: PortalDesignerDragPayload;
  widgets: readonly PortalWidgetInstance[];
  locale: string;
}) {
  return (
    <div className="sp-portal-drag-ghost">
      {activeDrag.source === 'catalog' ? (
        <>
          {createIcon(activeDrag.definition.icon || 'AppstoreOutlined')}
          <span>{resolvePortalText(activeDrag.definition.titleLocalization, activeDrag.definition.title, locale)}</span>
        </>
      ) : (
        <>
          {createIcon('HolderOutlined')}
          <span>{widgets.find((w) => w.instanceId === activeDrag.instanceId)?.title ?? '移动区块'}</span>
        </>
      )}
    </div>
  );
}

function DraggableCatalogItem({
  definition,
  locale,
  disabled,
  onAdd,
}: {
  definition: PortalWidgetDefinition;
  locale: string;
  disabled: boolean;
  onAdd: () => void;
}) {
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `catalog::${definition.widgetType}`,
    disabled,
    data: {source: 'catalog', definition} satisfies PortalDesignerDragPayload,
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
  const title = resolvePortalText(definition.titleLocalization, definition.title, locale);
  const desc = resolvePortalText(definition.descriptionLocalization, definition.description, locale);

  return (
    <Tooltip title={desc || title} placement="right" mouseEnterDelay={0.45}>
      <button
        ref={setNodeRef}
        type="button"
        disabled={disabled}
        aria-label={title}
        {...attributes}
        {...listeners}
        className={`sp-portal-palette-card${disabled ? ' is-disabled' : ''}${isDragging ? ' is-dragging' : ''}`}
        onClick={() => {
          if (draggedRef.current) {
            draggedRef.current = false;
            return;
          }
          if (!disabled) onAdd();
        }}
      >
        <span className="sp-portal-app-icon" aria-hidden="true">
          {createIcon(definition.icon || 'AppstoreOutlined')}
        </span>
        <span className="sp-portal-palette-card-title" title={title}>
          {title}
        </span>
      </button>
    </Tooltip>
  );
}
