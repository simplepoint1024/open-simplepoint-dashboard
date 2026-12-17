import {
  DndContext,
  KeyboardSensor,
  PointerSensor,
  closestCenter,
  useSensor,
  useSensors,
  type DragEndEvent,
} from '@dnd-kit/core';
import {
  SortableContext,
  arrayMove,
  sortableKeyboardCoordinates,
  useSortable,
  verticalListSortingStrategy,
} from '@dnd-kit/sortable';
import {CSS} from '@dnd-kit/utilities';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {HolderOutlined} from '@simplepoint/shared/types/icon';
import {Divider, Input, Segmented, Select, Space, Switch, Tag, Typography, theme} from 'antd';
import type {KeyboardEvent} from 'react';
import TableActions from '../../Table/Actions';
import {nextDesignerId, type FormComponentConfig, type FormSubFieldConfig, type FormSubFieldType} from '../types';
import {FieldRow} from './FieldRow';

const SUBFIELD_TYPE_OPTIONS: Array<{value: FormSubFieldType; label: string}> = [
  {value: 'STRING', label: '文本 (STRING)'},
  {value: 'DECIMAL', label: '小数/金额 (DECIMAL)'},
  {value: 'INTEGER', label: '整数 (INTEGER)'},
  {value: 'DATE', label: '日期 (DATE)'},
  {value: 'CHOICE', label: '选项 (CHOICE)'},
  {value: 'ATTACHMENT', label: '附件 (ATTACHMENT)'},
];

function SortableSubFieldCard({
  field,
  index,
  total,
  disabled,
  onChange,
  onMove,
  onRemove,
}: {
  field: FormSubFieldConfig;
  index: number;
  total: number;
  disabled?: boolean;
  onChange: (next: FormSubFieldConfig) => void;
  onMove: (from: number, to: number) => void;
  onRemove: () => void;
}) {
  const {t} = useI18n();
  const {token} = theme.useToken();
  const {attributes, listeners, setNodeRef, setActivatorNodeRef, transform, transition, isDragging} = useSortable({
    id: field.id,
    disabled,
  });

  const handleHeaderKeyDown = (event: KeyboardEvent<HTMLDivElement>) => {
    if (disabled) return;
    if (event.key === 'ArrowUp' && index > 0) {
      event.preventDefault();
      onMove(index, index - 1);
    } else if (event.key === 'ArrowDown' && index < total - 1) {
      event.preventDefault();
      onMove(index, index + 1);
    }
  };

  return (
    <div
      ref={setNodeRef}
      data-testid={`subfield-item-${field.id}`}
      style={{
        transform: CSS.Transform.toString(transform),
        transition,
        position: 'relative',
        zIndex: isDragging ? 2 : undefined,
        border: `1px solid ${isDragging ? token.colorPrimary : token.colorBorderSecondary}`,
        borderRadius: token.borderRadius,
        background: token.colorBgContainer,
        padding: 10,
      }}
    >
      <div
        tabIndex={0}
        onKeyDown={handleHeaderKeyDown}
        aria-label={`子字段 ${field.label || field.key}，方向键可调整顺序`}
        style={{
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 6,
          marginBottom: 8,
          outline: 'none',
        }}
      >
        <Space size={6}>
          <span
            ref={setActivatorNodeRef}
            {...attributes}
            {...listeners}
            aria-label={`${t('plugins.designer.dragSubField', '拖拽调整子字段顺序')} ${field.label || field.key}`}
            style={{
              cursor: disabled ? 'not-allowed' : 'grab',
              touchAction: 'none',
              color: token.colorTextTertiary,
              display: 'inline-flex',
              padding: 2,
            }}
          >
            <HolderOutlined />
          </span>
          <Tag style={{marginInlineEnd: 0}}>#{index + 1}</Tag>
          <Typography.Text code style={{fontSize: 11}}>
            {field.key || 'field_key'}
          </Typography.Text>
        </Space>

        <TableActions
          appearance="row"
          selectedKeys={[field.id]}
          selectedRows={[field]}
          buttons={[
            {
              key: 'up',
              sort: 1,
              icon: 'ArrowUpOutlined',
              text: t('plugins.designer.moveUp', '上移'),
              disabled: disabled || index === 0,
              onClick: () => onMove(index, index - 1),
            },
            {
              key: 'down',
              sort: 2,
              icon: 'ArrowDownOutlined',
              text: t('plugins.designer.moveDown', '下移'),
              disabled: disabled || index === total - 1,
              onClick: () => onMove(index, index + 1),
            },
            {
              key: 'delete',
              sort: 3,
              danger: true,
              icon: 'DeleteOutlined',
              text: t('plugins.designer.remove', '删除'),
              disabled,
              onClick: onRemove,
            },
          ]}
        />
      </div>

      <Space orientation="vertical" size={8} style={{width: '100%'}}>
        <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8}}>
          <Input
            size="small"
            disabled={disabled}
            prefix={
              <Typography.Text type="secondary" style={{fontSize: 11}}>
                Key
              </Typography.Text>
            }
            value={field.key}
            placeholder="例如 amount"
            onChange={(e) => onChange({...field, key: e.target.value})}
          />
          <Select<FormSubFieldType>
            size="small"
            disabled={disabled}
            value={field.fieldType}
            options={SUBFIELD_TYPE_OPTIONS}
            onChange={(value) => onChange({...field, fieldType: value})}
          />
        </div>

        <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8}}>
          <Input
            size="small"
            disabled={disabled}
            placeholder="中文标题"
            value={field.label}
            onChange={(e) => onChange({...field, label: e.target.value})}
          />
          <Input
            size="small"
            disabled={disabled}
            placeholder="English Label (可选)"
            value={field.labelEn ?? ''}
            onChange={(e) => onChange({...field, labelEn: e.target.value})}
          />
        </div>

        <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8}}>
          <Input
            size="small"
            disabled={disabled}
            placeholder="默认值（可选）"
            value={field.defaultValue ?? ''}
            onChange={(e) => onChange({...field, defaultValue: e.target.value})}
          />
          <Input
            size="small"
            disabled={disabled}
            placeholder="自动回填目标字段"
            value={field.autoFillTarget ?? ''}
            onChange={(e) => onChange({...field, autoFillTarget: e.target.value})}
          />
        </div>

        {field.fieldType === 'CHOICE' ? (
          <Input
            size="small"
            disabled={disabled}
            placeholder="选项值（英文逗号分隔，如 差旅,住宿,餐饮）"
            value={(field.choices ?? []).join(', ')}
            onChange={(e) =>
              onChange({
                ...field,
                choices: e.target.value
                  .split(/[,，]/)
                  .map((item) => item.trim())
                  .filter(Boolean),
              })
            }
          />
        ) : null}

        <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            必填字段
          </Typography.Text>
          <Switch
            size="small"
            disabled={disabled}
            checked={Boolean(field.required)}
            onChange={(checked) => onChange({...field, required: checked})}
          />
        </div>
      </Space>
    </div>
  );
}

export default function FormComponentInspector({
  config,
  disabled,
  onChange,
}: {
  config: FormComponentConfig;
  disabled?: boolean;
  onChange: (next: FormComponentConfig) => void;
}) {
  const {t} = useI18n();
  const sensors = useSensors(
    useSensor(PointerSensor, {activationConstraint: {distance: 5}}),
    useSensor(KeyboardSensor, {coordinateGetter: sortableKeyboardCoordinates}),
  );

  const handleMoveSubField = (from: number, to: number) => {
    if (disabled || from < 0 || to < 0 || from >= config.subFields.length || to >= config.subFields.length) {
      return;
    }
    onChange({...config, subFields: arrayMove(config.subFields, from, to)});
  };

  const handleDragEnd = ({active, over}: DragEndEvent) => {
    if (disabled || !over || active.id === over.id) return;
    const from = config.subFields.findIndex((item) => item.id === active.id);
    const to = config.subFields.findIndex((item) => item.id === over.id);
    if (from >= 0 && to >= 0) {
      handleMoveSubField(from, to);
    }
  };

  const handleAddSubField = () => {
    const seq = config.subFields.length + 1;
    onChange({
      ...config,
      subFields: [
        ...config.subFields,
        {
          id: nextDesignerId('sf'),
          key: `field_${seq}`,
          label: `子字段 ${seq}`,
          labelEn: `Field ${seq}`,
          fieldType: 'STRING',
          required: false,
        },
      ],
    });
  };

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <FieldRow label={t('plugins.designer.form.layoutColumns', '子字段排列列数')}>
        <Segmented
          block
          disabled={disabled}
          value={config.layoutColumns}
          onChange={(val) => onChange({...config, layoutColumns: val as 1 | 2})}
          options={[
            {label: '单列布局 (1 列)', value: 1},
            {label: '双列网格 (2 列)', value: 2},
          ]}
        />
      </FieldRow>

      <FieldRow
        label={t('plugins.designer.form.fallbackTemplate', '卸载只读降级展示模板')}
        hint="使用 {{key}} 引用子字段，例如 {{title}} · ¥{{amount}}"
      >
        <Input
          disabled={disabled}
          value={config.fallbackDisplayTemplate}
          placeholder="{{title}} · ¥{{amount}}"
          onChange={(e) => onChange({...config, fallbackDisplayTemplate: e.target.value})}
        />
      </FieldRow>

      <Divider style={{margin: '4px 0'}} />

      <div style={{display: 'flex', alignItems: 'center', justifyContent: 'space-between'}}>
        <Typography.Text strong style={{fontSize: 13}}>
          {t('plugins.designer.form.subFields', '组合子字段')} ({config.subFields.length})
        </Typography.Text>
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'addSubField',
              sort: 1,
              icon: 'PlusOutlined',
              text: t('plugins.designer.form.addSubField', '添加子字段'),
              disabled,
              onClick: handleAddSubField,
            },
          ]}
        />
      </div>

      <DndContext sensors={sensors} collisionDetection={closestCenter} onDragEnd={handleDragEnd}>
        <SortableContext
          items={config.subFields.map((item) => item.id)}
          strategy={verticalListSortingStrategy}
          disabled={disabled}
        >
          <Space orientation="vertical" size={8} style={{width: '100%'}}>
            {config.subFields.map((field, index) => (
              <SortableSubFieldCard
                key={field.id}
                field={field}
                index={index}
                total={config.subFields.length}
                disabled={disabled}
                onChange={(updated) =>
                  onChange({
                    ...config,
                    subFields: config.subFields.map((item) => (item.id === field.id ? updated : item)),
                  })
                }
                onMove={handleMoveSubField}
                onRemove={() =>
                  onChange({
                    ...config,
                    subFields: config.subFields.filter((item) => item.id !== field.id),
                  })
                }
              />
            ))}
          </Space>
        </SortableContext>
      </DndContext>
    </Space>
  );
}
