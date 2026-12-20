import {platformComponentBehaviors} from '../FormComponents/modelRegistry';
import {designerPreviews} from './extensions';
import {createElement, useEffect, useRef, type ComponentProps} from 'react';
import {Tooltip} from 'antd';
import {createIcon} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import HelpTip from '../HelpTip';
import {componentIcon} from './presentation';
import {useDraggable, useDroppable} from '@dnd-kit/core';
import type {FormComponentDefinition as Node} from '../FormRuntime/contracts.ts';
import TableActions from '../Table/Actions';
import type {ComponentDescriptor, DesignDocument} from './contracts.ts';
import {canvasNodeBadges, type CanvasLogicBadge} from './propertyInspectorModel.ts';

export type NodeActions = Pick<ComponentProps<typeof TableActions>, 'buttons' | 'onButtonEvents'>;
export type DragSource =
  {source: 'palette'; type: string; version: string; fieldId?: string} | {source: 'node'; componentId: string};
export type DropTarget = {parentId: string; index: number};

export function PaletteItem({
  item,
  label,
  disabled,
  fieldId,
  onAdd,
}: {
  item: ComponentDescriptor;
  label: string;
  disabled: boolean;
  fieldId?: string;
  onAdd: () => void;
}) {
  const {attributes, listeners, setNodeRef, isDragging} = useDraggable({
    id: `palette:${item.type}@${item.version}:${fieldId ?? ''}`,
    disabled,
    data: {source: 'palette', type: item.type, version: item.version, fieldId} satisfies DragSource,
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
      className={`sp-form-palette-item${isDragging ? ' is-dragging' : ''}${disabled ? ' is-disabled' : ''}`}
      data-palette-type={item.type}
    >
      {/* Specialized draggable palette card: whole tile supports press-drag to canvas and click-to-insert. */}
      <button
        ref={setNodeRef}
        type="button"
        className="sp-form-palette-tile"
        disabled={disabled}
        aria-label={label}
        {...attributes}
        {...listeners}
        onClick={() => {
          if (draggedRef.current) {
            draggedRef.current = false;
            return;
          }
          if (!disabled) onAdd();
        }}
      >
        <span className="sp-form-palette-icon" aria-hidden="true">
          {createIcon(componentIcon(item.type))}
        </span>
        <span className="sp-form-palette-label" title={label}>
          {label}
        </span>
      </button>
    </div>
  );
}

function DropSlot({
  parentId,
  index,
  disabled,
  append = false,
  emptyLabel,
}: DropTarget & {
  disabled: boolean;
  append?: boolean;
  emptyLabel?: string;
}) {
  const {setNodeRef, isOver} = useDroppable({
    id: `slot:${parentId}:${index}`,
    disabled,
    data: {parentId, index} satisfies DropTarget,
  });
  return (
    <div
      ref={setNodeRef}
      data-drop-parent={parentId}
      data-drop-index={index}
      className={`sp-form-drop-slot${append ? ' is-append' : ''}${isOver ? ' is-over' : ''}`}
    >
      {append && emptyLabel && <span>{emptyLabel}</span>}
    </div>
  );
}

function CanvasLogicBadges({badges}: {badges: CanvasLogicBadge[]}) {
  const {t} = useI18n();
  if (!badges.length) return null;
  const dynamicLabels: Record<string, string> = {
    CURRENT_USER: t('app.designer.dynamicCurrentUser', '当前登录用户'),
    CURRENT_DEPT: t('app.designer.dynamicCurrentDept', '当前所属部门'),
    TODAY: t('app.designer.dynamicToday', '当前日期'),
    NOW: t('app.designer.dynamicNow', '当前日期时间'),
  };
  const lockLabels: Record<string, string> = {
    CREATE_ONLY: t('app.designer.writeCreateOnly', '仅新建时填写'),
    UNTIL_SUBMITTED: t('app.designer.writeUntilSubmitted', '提交审批后锁定'),
    SYSTEM_LOCKED: t('app.designer.accessModeSystemLocked', '系统自动填充（禁止手工修改）'),
    UI_READ_ONLY: t('app.designer.readOnly', '仅界面只读'),
  };
  return (
    <span
      className="sp-form-canvas-badges"
      onClick={(event) => event.stopPropagation()}
      onPointerDown={(event) => event.stopPropagation()}
    >
      {badges.map((badge) => {
        if (badge.kind === 'formula') {
          return (
            <Tooltip key="formula" title={t('app.designer.badgeFormula', '公式自动计算字段')}>
              <span className="sp-form-logic-badge is-formula" data-badge="formula">
                fx
              </span>
            </Tooltip>
          );
        }
        if (badge.kind === 'serial') {
          return (
            <Tooltip key="serial" title={t('app.designer.badgeSerial', '自动生成流水号')}>
              <span className="sp-form-logic-badge is-serial" data-badge="serial">
                #
              </span>
            </Tooltip>
          );
        }
        if (badge.kind === 'relation') {
          const title = badge.configured
            ? badge.mappingsCount > 0
              ? t('app.designer.badgeRelationMapped', '已配置关联并带出 {count} 个字段', {count: badge.mappingsCount})
              : t('app.designer.badgeRelationConfigured', '已配置关联记录')
            : t('app.designer.badgeRelationPending', '关联记录尚未配置目标表单');
          return (
            <Tooltip key="relation" title={title}>
              <span
                className={`sp-form-logic-badge ${badge.configured ? 'is-relation' : 'is-warning'}`}
                data-badge="relation"
              >
                {createIcon('LinkOutlined')}
                {badge.mappingsCount > 0 ? <span>+{badge.mappingsCount}</span> : null}
              </span>
            </Tooltip>
          );
        }
        if (badge.kind === 'rules') {
          return (
            <Tooltip
              key="rules"
              title={t('app.designer.badgeRules', '关联 {count} 条显隐/必填交互规则', {count: badge.count})}
            >
              <span className="sp-form-logic-badge is-rules" data-badge="rules">
                {createIcon('ThunderboltOutlined')}
                <span>{badge.count}</span>
              </span>
            </Tooltip>
          );
        }
        if (badge.kind === 'dynamic') {
          return (
            <Tooltip
              key="dynamic"
              title={t('app.designer.badgeDynamic', '新建时自动填充：{source}', {
                source: dynamicLabels[badge.dynamicDefault] ?? badge.dynamicDefault,
              })}
            >
              <span className="sp-form-logic-badge is-dynamic" data-badge="dynamic">
                {createIcon('StarOutlined')}
              </span>
            </Tooltip>
          );
        }
        return (
          <Tooltip key="lock" title={lockLabels[badge.mode] ?? badge.mode}>
            <span className="sp-form-logic-badge is-lock" data-badge="lock">
              {createIcon('LockOutlined')}
            </span>
          </Tooltip>
        );
      })}
    </span>
  );
}

export default function CanvasNode({
  node,
  document,
  components,
  selectedId,
  disabled,
  labels,
  emptyLabel,
  onSelect,
  actions,
  root = false,
}: {
  node: Node;
  document: DesignDocument;
  components: readonly ComponentDescriptor[];
  selectedId: string;
  disabled: boolean;
  labels: Record<string, string>;
  emptyLabel: string;
  onSelect: (id: string) => void;
  actions: (id: string) => NodeActions;
  root?: boolean;
}) {
  const behavior = platformComponentBehaviors.get(node),
    cells = behavior?.cells?.(node);
  const preview = designerPreviews.get(`${node.componentType}@${node.componentVersion}`);
  const draggableNode = !root && !behavior?.structural && !disabled;
  const {setNodeRef, attributes, listeners, isDragging} = useDraggable({
    id: `node:${node.componentId}`,
    disabled: !draggableNode,
    data: {source: 'node', componentId: node.componentId} satisfies DragSource,
  });
  const descriptor = components.find(
    (item) => item.type === node.componentType && item.version === node.componentVersion,
  );
  const field = document.fields.find((field) => field.fieldId === node.fieldId);
  const label = node.label || field?.label || labels[node.componentType] || node.componentType;
  const nodeActions = actions(node.componentId);
  const badges = root ? [] : canvasNodeBadges(document, node);
  return (
    <TableActions
      {...nodeActions}
      selectedKeys={[]}
      selectedRows={[]}
      menu={{
        trigger: 'contextMenu',
        target: (
          <section
            ref={setNodeRef}
            data-design-node={node.componentId}
            data-component-type={node.componentType}
            className={`sp-form-canvas-node${root ? ' is-root' : ''}${descriptor?.container ? ' is-container' : ' is-control'}${selectedId === node.componentId ? ' is-selected' : ''}${isDragging ? ' is-dragging' : ''}`}
            onContextMenu={(event) => {
              event.stopPropagation();
              onSelect(node.componentId);
            }}
            tabIndex={0}
            aria-label={label}
            onClick={(event) => {
              event.stopPropagation();
              onSelect(node.componentId);
            }}
            onFocus={(event) => {
              if (event.target === event.currentTarget) onSelect(node.componentId);
            }}
            onKeyDown={(event) => {
              if (event.target === event.currentTarget && (event.key === 'Enter' || event.key === ' ')) {
                event.preventDefault();
                onSelect(node.componentId);
              }
            }}
          >
            <div
              className={`sp-form-canvas-title${draggableNode ? ' is-draggable' : ''}`}
              {...(draggableNode ? attributes : undefined)}
              {...(draggableNode ? listeners : undefined)}
            >
              {!root && !behavior?.structural && (
                <span className="sp-form-drag-handle" aria-hidden="true" aria-disabled={disabled}>
                  ⠿
                </span>
              )}
              <span className="sp-form-component-icon">{createIcon(componentIcon(node.componentType))}</span>
              <span className="sp-form-control-label" title={label}>
                {label}
                {field?.submitRequired && <em> *</em>}
              </span>
              {node.description && <HelpTip>{node.description}</HelpTip>}
              {!descriptor?.container && !preview && (
                <div
                  className={`sp-form-canvas-placeholder${node.componentType.startsWith('action.') ? ' is-action' : ''}`}
                >
                  <span>
                    {node.placeholder ||
                      (node.componentType.startsWith('action.') || node.componentType === 'display.text' ? label : '')}
                  </span>
                  {['field.select', 'field.date', 'field.time', 'field.datetime'].includes(node.componentType) &&
                    createIcon(componentIcon(node.componentType))}
                  {node.componentType === 'field.switch' && <span className="sp-form-switch-preview" />}
                </div>
              )}
              <CanvasLogicBadges badges={badges} />
              <span
                className="sp-form-node-menu"
                onClick={(event) => event.stopPropagation()}
                onPointerDown={(event) => event.stopPropagation()}
                onKeyDown={(event) => event.stopPropagation()}
              >
                <TableActions {...nodeActions} selectedKeys={[]} selectedRows={[]} menu={{trigger: 'click', label}} />
              </span>
            </div>
            {preview && createElement(preview, {node, document})}
            {descriptor?.container ? (
              <div
                className={cells?.managed ? 'sp-form-canvas-matrix' : 'sp-form-canvas-children'}
                style={cells?.managed ? {gridTemplateColumns: `repeat(${cells?.columns}, minmax(0, 1fr))`} : undefined}
              >
                {node.children.map((child, index) => (
                  <div
                    key={child.componentId}
                    className="sp-form-canvas-cell"
                    style={{
                      gridColumn: cells?.managed ? undefined : `span ${Math.max(1, Math.min(24, child.columnSpan))}`,
                    }}
                  >
                    {!cells?.managed && <DropSlot parentId={node.componentId} index={index} disabled={disabled} />}
                    <CanvasNode
                      node={child}
                      document={document}
                      components={components}
                      selectedId={selectedId}
                      disabled={disabled}
                      labels={labels}
                      emptyLabel={emptyLabel}
                      onSelect={onSelect}
                      actions={actions}
                    />
                  </div>
                ))}
                {!cells?.managed && (
                  <DropSlot
                    parentId={node.componentId}
                    index={node.children.length}
                    disabled={disabled}
                    append
                    emptyLabel={node.children.length ? undefined : emptyLabel}
                  />
                )}
              </div>
            ) : null}
          </section>
        ),
      }}
    />
  );
}
