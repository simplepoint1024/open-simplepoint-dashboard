import {useDraggable} from '@dnd-kit/core';
import {useSortable} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Tag, Tooltip} from 'antd';
import {useEffect, useRef, type PointerEvent as ReactPointerEvent} from 'react';
import TableActions from '../Table/Actions';
import {CHART_TYPE_LABELS, KIND_LABELS, type WidgetPreset} from './registry';
import {
  isTemporalField,
  type AnalyticsFieldOption,
  type AnalyticsTargetPage,
  type WidgetResult,
  type WidgetSpec,
} from './types';
import AnalyticsWidgetCard from './WidgetCard';

export type DragPayload =
  | {source: 'preset'; preset: WidgetPreset}
  | {source: 'page'; target: AnalyticsTargetPage}
  | {source: 'field'; target: AnalyticsTargetPage; field: AnalyticsFieldOption}
  | {source: 'widget'; widgetId: string};

function useDragClickGuard(isDragging: boolean) {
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
  return () => {
    if (!draggedRef.current) return false;
    draggedRef.current = false;
    return true;
  };
}

export function DraggablePresetItem({
  preset,
  disabled,
  onAdd,
}: {
  preset: WidgetPreset;
  disabled: boolean;
  onAdd: () => void;
}) {
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `preset:${preset.key}`,
    disabled,
    data: {source: 'preset', preset} satisfies DragPayload,
  });
  const consumeDrag = useDragClickGuard(isDragging);
  return (
    <Tooltip title={preset.description} placement="right" mouseEnterDelay={0.5}>
      <div className={`sp-dashboard-palette-item${isDragging ? ' is-dragging' : ''}`}>
        {/* Specialized draggable palette card: whole tile supports press-drag to canvas and click-to-insert. */}
        <button
          ref={setNodeRef}
          type="button"
          className="sp-dashboard-palette-tile"
          disabled={disabled}
          aria-label={preset.label}
          {...attributes}
          {...listeners}
          onClick={() => {
            if (consumeDrag()) return;
            if (!disabled) onAdd();
          }}
        >
          <span className="sp-dashboard-palette-icon" aria-hidden="true">
            {createIcon(preset.icon)}
          </span>
          <span className="sp-dashboard-palette-label" title={preset.label}>
            {preset.shortLabel}
          </span>
        </button>
      </div>
    </Tooltip>
  );
}

export function DraggablePageHeader({
  target,
  disabled,
  onAdd,
}: {
  target: AnalyticsTargetPage;
  disabled: boolean;
  onAdd: () => void;
}) {
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `page:${target.applicationId}:${target.pageId}`,
    disabled,
    data: {source: 'page', target} satisfies DragPayload,
  });
  return (
    <div className={`sp-data-page-head${isDragging ? ' is-dragging' : ''}`} onClick={(e) => e.stopPropagation()}>
      <span
        ref={setNodeRef}
        className={`sp-data-page-drag${disabled ? ' is-disabled' : ''}`}
        {...attributes}
        {...listeners}
        aria-label={target.pageName}
      >
        <span className="sp-dashboard-drag-handle" aria-hidden="true">
          ⠿
        </span>
        <span className="sp-data-page-name" title={`${target.applicationName} / ${target.pageName}`}>
          <strong>{target.pageName}</strong>
          <small>{target.applicationName}</small>
        </span>
      </span>
      <span onPointerDown={(e) => e.stopPropagation()}>
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {key: 'add', sort: 0, text: '', icon: 'PlusOutlined', argumentMinSize: 0, argumentMaxSize: 0, disabled},
          ]}
          onButtonEvents={{add: onAdd}}
        />
      </span>
    </div>
  );
}

export function DraggableFieldItem({
  target,
  field,
  disabled,
  onAdd,
}: {
  target: AnalyticsTargetPage;
  field: AnalyticsFieldOption;
  disabled: boolean;
  onAdd: () => void;
}) {
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `field:${target.pageId}:${field.fieldId}`,
    disabled,
    data: {source: 'field', target, field} satisfies DragPayload,
  });
  const consumeDrag = useDragClickGuard(isDragging);
  const tagText = isTemporalField(field) ? '时间' : field.numeric ? '数值' : '维度';
  const tagColor = isTemporalField(field) ? 'purple' : field.numeric ? 'blue' : 'green';
  return (
    <div
      ref={setNodeRef}
      {...attributes}
      {...listeners}
      aria-label={field.label}
      className={`sp-data-field-item${isDragging ? ' is-dragging' : ''}${disabled ? ' is-disabled' : ''}`}
      onClick={() => {
        if (consumeDrag()) return;
        if (!disabled) onAdd();
      }}
    >
      <span className="sp-dashboard-drag-handle" aria-hidden="true">
        ⠿
      </span>
      <span className="sp-data-field-label" title={`${field.label} (${field.fieldId})`}>
        {field.label}
      </span>
      <Tag color={tagColor} style={{marginInlineEnd: 0, fontSize: 11}}>
        {tagText}
      </Tag>
    </div>
  );
}

export function SortableWidgetTile({
  widget,
  span,
  selected,
  previewMode,
  hasError,
  resizing,
  result,
  loading,
  disabled,
  onSelect,
  onQuickSpan,
  onDuplicate,
  onRemove,
  onResizeStart,
}: {
  widget: WidgetSpec;
  span: number;
  selected: boolean;
  previewMode: boolean;
  hasError: boolean;
  resizing: boolean;
  result?: WidgetResult;
  loading: boolean;
  disabled: boolean;
  onSelect: () => void;
  onQuickSpan: (span: number) => void;
  onDuplicate: () => void;
  onRemove: () => void;
  onResizeStart: (event: ReactPointerEvent<HTMLDivElement>) => void;
}) {
  const {attributes, listeners, setNodeRef, transform, transition, isDragging} = useSortable({
    id: widget.widgetId,
    disabled: previewMode || disabled,
    data: {source: 'widget', widgetId: widget.widgetId} satisfies DragPayload,
  });

  const style = {
    gridColumn: `span ${Math.max(4, Math.min(24, span))}`,
    transform: CSS.Transform.toString(transform),
    transition,
  };

  if (previewMode) {
    return (
      <div style={style} className="sp-dashboard-tile is-preview">
        <AnalyticsWidgetCard widget={result} spec={widget} loading={loading} designMode />
      </div>
    );
  }

  const nextWidthSpan = span < 8 ? 8 : span < 12 ? 12 : span < 16 ? 16 : span < 24 ? 24 : 6;
  const tileActions = {
    buttons: [
      {
        key: 'span',
        sort: 0,
        text: `${span}/24`,
        icon: 'ColumnWidthOutlined',
        argumentMinSize: 1,
        argumentMaxSize: 1,
        disabled,
      },
      {key: 'copy', sort: 1, text: '复制', icon: 'CopyOutlined', argumentMinSize: 1, argumentMaxSize: 1, disabled},
      {
        key: 'delete',
        sort: 2,
        text: '删除',
        icon: 'DeleteOutlined',
        danger: true,
        argumentMinSize: 1,
        argumentMaxSize: 1,
        disabled,
      },
    ],
    onButtonEvents: {
      span: () => onQuickSpan(nextWidthSpan),
      copy: onDuplicate,
      delete: onRemove,
    },
  };

  return (
    <div
      ref={setNodeRef}
      style={style}
      data-widget-tile={widget.widgetId}
      className={`sp-dashboard-tile${selected ? ' is-selected' : ''}${isDragging ? ' is-dragging' : ''}${hasError ? ' has-error' : ''}`}
      onClick={(e) => {
        e.stopPropagation();
        onSelect();
      }}
    >
      <div
        className={`sp-dashboard-tile-bar${!disabled ? ' is-draggable' : ''}`}
        {...(!disabled ? attributes : undefined)}
        {...(!disabled ? listeners : undefined)}
        aria-label={`拖动 ${widget.title}`}
      >
        <span className="sp-dashboard-drag-handle" aria-hidden="true">
          ⠿
        </span>
        <Tag color={hasError ? 'red' : 'blue'} style={{marginInlineEnd: 0, fontSize: 11}}>
          {widget.chartType ? CHART_TYPE_LABELS[widget.chartType] : KIND_LABELS[widget.kind]}
        </Tag>
        <span className="sp-dashboard-tile-span-badge">{span} 列</span>
        <div
          className="sp-dashboard-tile-actions"
          onClick={(e) => e.stopPropagation()}
          onPointerDown={(e) => e.stopPropagation()}
        >
          <TableActions appearance="row" selectedKeys={[widget.widgetId]} selectedRows={[widget]} {...tileActions} />
        </div>
      </div>

      <div className="sp-dashboard-tile-content">
        <AnalyticsWidgetCard widget={result} spec={widget} loading={loading} designMode />
      </div>

      {/* Interactive right-edge horizontal resize handle snapping across 24 grid columns. */}
      <div
        className={`sp-dashboard-resize-handle${resizing ? ' is-active' : ''}`}
        title="左右拖动调整栅格宽度 (4~24 列)"
        onPointerDown={onResizeStart}
      />
      {resizing && <div className="sp-dashboard-resize-pill">{span} / 24 列</div>}
    </div>
  );
}
