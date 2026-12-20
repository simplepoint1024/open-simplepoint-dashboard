import {useDroppable} from '@dnd-kit/core';
import {SortableContext, rectSortingStrategy, useSortable} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Empty, Tag, Tooltip} from 'antd';
import {useCallback, useRef, useState, type PointerEvent as ReactPointerEvent} from 'react';
import TableActions from '../Table/Actions';
import {resolvePortalText, type PortalDiagnostic} from './model';
import type {PortalDesignerDragPayload} from './PortalDesignerPalette';
import {PortalWidgetHost} from './registry';
import type {PortalWidgetContext, PortalWidgetDefinition, PortalWidgetInstance} from './types';

export interface PortalDesignerCanvasProps {
  widgets: readonly PortalWidgetInstance[];
  catalogMap: ReadonlyMap<string, PortalWidgetDefinition>;
  blockingErrors: readonly PortalDiagnostic[];
  selectedId: string;
  designContext: PortalWidgetContext;
  disabled: boolean;
  t: (key: string, fallback?: string) => string;
  onSelectWidget: (instanceId: string) => void;
  onToggleLock: (widget: PortalWidgetInstance) => void;
  onDuplicateWidget: (instanceId: string) => void;
  onRemoveWidget: (instanceId: string) => void;
  onResizeCommit: (instanceId: string, span: number) => void;
}

export function PortalDesignerCanvas({
  widgets,
  catalogMap,
  blockingErrors,
  selectedId,
  designContext,
  disabled,
  t,
  onSelectWidget,
  onToggleLock,
  onDuplicateWidget,
  onRemoveWidget,
  onResizeCommit,
}: PortalDesignerCanvasProps) {
  const canvasGridRef = useRef<HTMLDivElement>(null);
  const [resizing, setResizing] = useState<{instanceId: string; span: number} | null>(null);

  const {setNodeRef: setDropzoneRef, isOver: isOverCanvas} = useDroppable({
    id: 'portal-canvas-dropzone',
    disabled,
  });

  const handleResizeStart = useCallback(
    (widget: PortalWidgetInstance, event: ReactPointerEvent<HTMLDivElement>) => {
      if (disabled) return;
      event.preventDefault();
      event.stopPropagation();
      const gridEl = canvasGridRef.current;
      if (!gridEl) return;
      const gridWidth = gridEl.getBoundingClientRect().width;
      if (gridWidth <= 0) return;
      const startX = event.clientX;
      const startSpan = widget.layout.span ?? 12;
      const colWidth = gridWidth / 24;
      let latestSpan = startSpan;
      onSelectWidget(widget.instanceId);
      setResizing({instanceId: widget.instanceId, span: startSpan});

      const onMove = (moveEvent: PointerEvent) => {
        const deltaCols = Math.round((moveEvent.clientX - startX) / colWidth);
        latestSpan = Math.max(4, Math.min(24, startSpan + deltaCols));
        setResizing({instanceId: widget.instanceId, span: latestSpan});
      };
      const onUp = () => {
        window.removeEventListener('pointermove', onMove);
        window.removeEventListener('pointerup', onUp);
        setResizing(null);
        if (latestSpan !== startSpan) {
          onResizeCommit(widget.instanceId, latestSpan);
        }
      };
      window.addEventListener('pointermove', onMove);
      window.addEventListener('pointerup', onUp);
    },
    [disabled, onSelectWidget, onResizeCommit],
  );

  return (
    <main className="sp-portal-designer-center">
      <div ref={setDropzoneRef} className={`sp-portal-canvas-scroll${isOverCanvas ? ' is-over' : ''}`}>
        {widgets.length === 0 ? (
          <Empty
            style={{marginTop: 72}}
            description={t('portal.designer.canvasEmpty', '从左侧拖拽或点击组件添加到门户画布')}
          />
        ) : (
          <SortableContext items={widgets.map((w) => w.instanceId)} strategy={rectSortingStrategy}>
            <div ref={canvasGridRef} className="sp-portal-grid">
              {widgets.map((widget) => {
                const span = resizing && resizing.instanceId === widget.instanceId ? resizing.span : widget.layout.span;
                const hasError = blockingErrors.some((d) => d.widgetId === widget.instanceId);
                const def = catalogMap.get(widget.widgetType);
                return (
                  <SortableDesignerTile
                    key={widget.instanceId}
                    widget={widget}
                    definition={def}
                    span={span}
                    selected={selectedId === widget.instanceId}
                    hasError={hasError}
                    context={designContext}
                    disabled={disabled}
                    onSelect={() => onSelectWidget(widget.instanceId)}
                    onToggleLock={() => onToggleLock(widget)}
                    onDuplicate={() => onDuplicateWidget(widget.instanceId)}
                    onRemove={() => onRemoveWidget(widget.instanceId)}
                    onResizeStart={(e) => handleResizeStart(widget, e)}
                  />
                );
              })}
            </div>
          </SortableContext>
        )}
      </div>
    </main>
  );
}

function SortableDesignerTile({
  widget,
  definition,
  span,
  selected,
  hasError,
  context,
  disabled,
  onSelect,
  onToggleLock,
  onDuplicate,
  onRemove,
  onResizeStart,
}: {
  widget: PortalWidgetInstance;
  definition?: PortalWidgetDefinition;
  span: number;
  selected: boolean;
  hasError: boolean;
  context: PortalWidgetContext;
  disabled: boolean;
  onSelect: () => void;
  onToggleLock: () => void;
  onDuplicate: () => void;
  onRemove: () => void;
  onResizeStart: (event: ReactPointerEvent<HTMLDivElement>) => void;
}) {
  const {attributes, listeners, setNodeRef, transform, transition} = useSortable({
    id: widget.instanceId,
    disabled,
    data: {source: 'widget', instanceId: widget.instanceId} satisfies PortalDesignerDragPayload,
  });

  const style = {
    gridColumn: `span ${span}`,
    minHeight: widget.layout.minHeight ?? undefined,
    transform: CSS.Transform.toString(transform),
    transition,
  };

  return (
    <div
      ref={setNodeRef}
      style={style}
      className={`sp-portal-designer-tile${selected ? ' is-selected' : ''}${hasError ? ' has-error' : ''}`}
      onClick={onSelect}
    >
      <div className="sp-portal-designer-tile-bar">
        <span className="sp-portal-item-drag" {...attributes} {...listeners}>
          {createIcon('HolderOutlined')}
          <span>{resolvePortalText(widget.titleLocalization, widget.title, context.locale)}</span>
          <Tag style={{marginInlineEnd: 0}}>{span}/24</Tag>
          {widget.locked && (
            <Tooltip title="已锁定：员工不可隐藏或缩放">
              <Tag color="gold" icon={createIcon('LockOutlined')} style={{marginInlineEnd: 0}}>
                锁定
              </Tag>
            </Tooltip>
          )}
          {!widget.mobile.visible && <Tag>仅桌面</Tag>}
        </span>

        <span
          className="sp-portal-tile-actions"
          onClick={(e) => e.stopPropagation()}
          onPointerDown={(e) => e.stopPropagation()}
        >
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'lock',
                sort: 0,
                icon: widget.locked ? 'LockOutlined' : 'UnlockOutlined',
                iconOnly: true,
                title: widget.locked ? '取消锁定' : '锁定区块',
                disabled,
                onClick: onToggleLock,
              },
              ...(definition?.allowMultiple !== false
                ? [
                    {
                      key: 'dup',
                      sort: 1,
                      icon: 'CopyOutlined',
                      iconOnly: true,
                      title: '复制区块',
                      disabled,
                      onClick: onDuplicate,
                    },
                  ]
                : []),
              {
                key: 'del',
                sort: 2,
                icon: 'DeleteOutlined',
                iconOnly: true,
                danger: true,
                title: '移除区块',
                disabled,
                onClick: onRemove,
              },
            ]}
          />
        </span>
      </div>

      <div className="sp-portal-designer-tile-content">
        <PortalWidgetHost instance={widget} definition={definition} context={context} />
      </div>

      <div className="sp-portal-resize-handle" title="拖拽调整宽度" onPointerDown={onResizeStart} />
    </div>
  );
}
