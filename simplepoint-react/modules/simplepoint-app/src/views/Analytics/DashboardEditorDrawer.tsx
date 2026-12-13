import DataTable, {type ColumnsType} from '@simplepoint/components/DataTable';
import SForm from '@simplepoint/components/SForm/Lazy';
import type {SFormHandle} from '@simplepoint/components/SForm';
import TableActions from '@simplepoint/components/Table/Actions';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import type {RJSFSchema} from '@rjsf/utils';
import {Alert, Divider, Drawer, Modal, Space, Tag, Typography} from 'antd';
import {useEffect, useMemo, useRef, useState} from 'react';
import type {
  Aggregation,
  AnalyticsTargetPage,
  DashboardView,
  RecordFilter,
  SaveDashboardCommand,
  Tone,
  WidgetKind,
  WidgetSpec,
} from './analyticsApi';

interface DashboardEditorDrawerProps {
  open: boolean;
  editing?: DashboardView;
  targets: AnalyticsTargetPage[];
  saving: boolean;
  onClose: () => void;
  onSave: (command: SaveDashboardCommand) => Promise<void>;
}

interface DashboardMetaValues {
  code?: string;
  name?: string;
  description?: string;
  sortOrder?: number;
}

interface WidgetFormValues {
  widgetId?: string;
  title?: string;
  kind?: WidgetKind;
  targetKey?: string;
  aggregation?: Aggregation;
  metricFieldId?: string;
  groupByFieldId?: string;
  displayFieldIds?: string[];
  sortFieldId?: string;
  sortDirection?: 'ASC' | 'DESC';
  limit?: number;
  unit?: string;
  tone?: Tone;
  span?: number;
}

const KIND_LABELS: Record<WidgetKind, string> = {
  KPI: '核心指标卡',
  BREAKDOWN: '维度分布图',
  ALERT_LIST: '明细预警表',
};

const AGG_LABELS: Record<Aggregation, string> = {
  COUNT: '记录计数 (COUNT)',
  SUM: '求和 (SUM)',
  AVG: '平均值 (AVG)',
  MIN: '最小值 (MIN)',
  MAX: '最大值 (MAX)',
};

const TONE_LABELS: Record<Tone, string> = {
  DEFAULT: '默认',
  PRIMARY: '主题蓝',
  SUCCESS: '正常绿',
  WARNING: '预警橙',
  DANGER: '风险红',
};

function targetKeyOf(applicationId: string, pageId: string): string {
  return `${applicationId}::${pageId}`;
}

export default function DashboardEditorDrawer({
  open,
  editing,
  targets,
  saving,
  onClose,
  onSave,
}: DashboardEditorDrawerProps) {
  const metaForm = useRef<SFormHandle>(null);
  const widgetForm = useRef<SFormHandle>(null);
  const [meta, setMeta] = useState<DashboardMetaValues>({});
  const [widgets, setWidgets] = useState<WidgetSpec[]>([]);
  const [error, setError] = useState('');

  const [widgetModalOpen, setWidgetModalOpen] = useState(false);
  const [editingWidgetIndex, setEditingWidgetIndex] = useState<number | null>(null);
  const [widgetDraft, setWidgetDraft] = useState<WidgetFormValues>({});
  const [preservedFilter, setPreservedFilter] = useState<RecordFilter | null | undefined>(undefined);
  const [widgetError, setWidgetError] = useState('');

  useEffect(() => {
    if (!open) return;
    setError('');
    if (editing) {
      setMeta({
        code: editing.code,
        name: editing.name,
        description: editing.description ?? '',
        sortOrder: editing.sortOrder,
      });
      setWidgets(editing.definition.widgets);
    } else {
      setMeta({
        code: `cockpit_${Date.now().toString(36)}`,
        name: '',
        description: '',
        sortOrder: 0,
      });
      setWidgets([]);
    }
  }, [open, editing]);

  const targetByKey = useMemo(() => {
    const map = new Map<string, AnalyticsTargetPage>();
    for (const target of targets) {
      map.set(targetKeyOf(target.applicationId, target.pageId), target);
    }
    return map;
  }, [targets]);

  const selectedTarget = widgetDraft.targetKey ? targetByKey.get(widgetDraft.targetKey) : undefined;

  const metaSchema: RJSFSchema = useMemo(() => ({
    type: 'object',
    required: ['code', 'name'],
    properties: {
      code: {
        type: 'string',
        title: '驾驶舱编码',
        description: '租户内唯一，仅允许字母、数字、下划线或连字符',
        maxLength: 64,
      },
      name: {
        type: 'string',
        title: '驾驶舱名称',
        maxLength: 120,
      },
      description: {
        type: 'string',
        title: '说明',
        maxLength: 500,
      },
      sortOrder: {
        type: 'integer',
        title: '排序号',
        default: 0,
      },
    },
  }), []);

  const widgetSchema: RJSFSchema = useMemo(() => {
    const kind: WidgetKind = widgetDraft.kind ?? 'KPI';
    const aggregation: Aggregation = widgetDraft.aggregation ?? 'COUNT';
    const targetOptions = targets.map(t => ({
      const: targetKeyOf(t.applicationId, t.pageId),
      title: `${t.applicationName} / ${t.pageName}`,
    }));
    const fields = selectedTarget?.fields ?? [];
    const numericOptions = fields.filter(f => f.numeric).map(f => ({const: f.fieldId, title: `${f.label} (${f.fieldId})`}));
    const groupOptions = fields.filter(f => f.groupable).map(f => ({const: f.fieldId, title: `${f.label} (${f.fieldId})`}));
    const allFieldOptions = fields.map(f => ({const: f.fieldId, title: `${f.label} (${f.fieldId})`}));

    const properties: Record<string, RJSFSchema> = {
      widgetId: {type: 'string', title: '组件编码', maxLength: 64},
      title: {type: 'string', title: '组件标题', maxLength: 120},
      kind: {
        type: 'string',
        title: '展示类型',
        oneOf: (Object.keys(KIND_LABELS) as WidgetKind[]).map(k => ({const: k, title: KIND_LABELS[k]})),
      },
      targetKey: {
        type: 'string',
        title: '业务数据来源（跨应用已发布页面）',
        oneOf: targetOptions,
      },
    };
    const required = ['widgetId', 'title', 'kind', 'targetKey'];

    if (kind === 'KPI' || kind === 'BREAKDOWN') {
      properties.aggregation = {
        type: 'string',
        title: '聚合口径',
        oneOf: (Object.keys(AGG_LABELS) as Aggregation[]).map(a => ({const: a, title: AGG_LABELS[a]})),
      };
      if (aggregation !== 'COUNT') {
        properties.metricFieldId = {
          type: 'string',
          title: '统计数值字段',
          oneOf: numericOptions,
        };
        required.push('metricFieldId');
      }
      properties.unit = {type: 'string', title: '单位后缀（如：元、件、单）', maxLength: 24};
    }

    if (kind === 'BREAKDOWN') {
      properties.groupByFieldId = {
        type: 'string',
        title: '分组维度字段',
        oneOf: groupOptions,
      };
      required.push('groupByFieldId');
      properties.limit = {type: 'integer', title: '最多展示分组数 (1~30)', minimum: 1, maximum: 30, default: 12};
    }

    if (kind === 'ALERT_LIST') {
      properties.displayFieldIds = {
        type: 'array',
        title: '展示列字段（最多 10 列）',
        uniqueItems: true,
        items: {type: 'string', oneOf: allFieldOptions},
      };
      properties.sortFieldId = {
        type: 'string',
        title: '排序字段（可选）',
        oneOf: allFieldOptions,
      };
      properties.sortDirection = {
        type: 'string',
        title: '排序方向',
        oneOf: [{const: 'DESC', title: '降序'}, {const: 'ASC', title: '升序'}],
      };
      properties.limit = {type: 'integer', title: '最大展示条数 (1~20)', minimum: 1, maximum: 20, default: 10};
    }

    properties.tone = {
      type: 'string',
      title: '语义色调',
      oneOf: (Object.keys(TONE_LABELS) as Tone[]).map(k => ({const: k, title: TONE_LABELS[k]})),
    };
    properties.span = {
      type: 'integer',
      title: '栅格宽度 (24 列)',
      oneOf: [
        {const: 6, title: '1/4 宽 (6 列，适合 KPI)'},
        {const: 8, title: '1/3 宽 (8 列)'},
        {const: 12, title: '半宽 (12 列，适合分布图)'},
        {const: 24, title: '整行 (24 列，适合预警台账)'},
      ],
    };

    return {type: 'object', required, properties};
  }, [targets, selectedTarget, widgetDraft.kind, widgetDraft.aggregation]);

  const openAddWidget = () => {
    const first = targets[0];
    setWidgetError('');
    setEditingWidgetIndex(null);
    setPreservedFilter(null);
    setWidgetDraft({
      widgetId: `w_${widgets.length + 1}_${Date.now().toString(36).slice(-4)}`,
      title: '',
      kind: 'KPI',
      targetKey: first ? targetKeyOf(first.applicationId, first.pageId) : undefined,
      aggregation: 'COUNT',
      tone: 'PRIMARY',
      span: 6,
      limit: 10,
      sortDirection: 'DESC',
    });
    setWidgetModalOpen(true);
  };

  const openEditWidget = (index: number) => {
    const item = widgets[index];
    if (!item) return;
    setWidgetError('');
    setEditingWidgetIndex(index);
    setPreservedFilter(item.filter ?? null);
    setWidgetDraft({
      widgetId: item.widgetId,
      title: item.title,
      kind: item.kind,
      targetKey: targetKeyOf(item.applicationId, item.pageId),
      aggregation: item.aggregation ?? 'COUNT',
      metricFieldId: item.metricFieldId ?? undefined,
      groupByFieldId: item.groupByFieldId ?? undefined,
      displayFieldIds: item.displayFieldIds ?? [],
      sortFieldId: item.sortFieldId ?? undefined,
      sortDirection: item.sortDirection ?? 'DESC',
      limit: item.limit ?? (item.kind === 'ALERT_LIST' ? 10 : 12),
      unit: item.unit ?? undefined,
      tone: item.tone ?? 'DEFAULT',
      span: item.span ?? (item.kind === 'KPI' ? 6 : item.kind === 'BREAKDOWN' ? 12 : 24),
    });
    setWidgetModalOpen(true);
  };

  const commitWidget = (values: WidgetFormValues) => {
    const target = values.targetKey ? targetByKey.get(values.targetKey) : undefined;
    if (!target) {
      setWidgetError('请选择有效的跨应用数据来源页面');
      return;
    }
    const kind: WidgetKind = values.kind ?? 'KPI';
    const aggregation: Aggregation = values.aggregation ?? 'COUNT';
    if ((kind === 'KPI' || kind === 'BREAKDOWN') && aggregation !== 'COUNT' && !values.metricFieldId) {
      setWidgetError('非计数聚合必须选择统计数值字段');
      return;
    }
    if (kind === 'BREAKDOWN' && !values.groupByFieldId) {
      setWidgetError('维度分布图必须选择分组维度字段');
      return;
    }
    const widgetId = (values.widgetId ?? '').trim();
    const duplicate = widgets.some((w, idx) => w.widgetId === widgetId && idx !== editingWidgetIndex);
    if (duplicate) {
      setWidgetError(`组件编码 ${widgetId} 重复，请修改`);
      return;
    }
    const spec: WidgetSpec = {
      widgetId,
      title: (values.title ?? '').trim(),
      kind,
      applicationId: target.applicationId,
      pageId: target.pageId,
      aggregation,
      metricFieldId: aggregation === 'COUNT' ? null : (values.metricFieldId ?? null),
      groupByFieldId: kind === 'BREAKDOWN' ? (values.groupByFieldId ?? null) : null,
      displayFieldIds: kind === 'ALERT_LIST' ? (values.displayFieldIds ?? []) : [],
      filter: preservedFilter ?? null,
      sortFieldId: kind === 'ALERT_LIST' ? (values.sortFieldId ?? null) : null,
      sortDirection: kind === 'ALERT_LIST' ? (values.sortDirection ?? 'DESC') : null,
      limit: values.limit ?? (kind === 'ALERT_LIST' ? 10 : 12),
      unit: values.unit?.trim() || null,
      tone: values.tone ?? 'DEFAULT',
      span: values.span ?? (kind === 'KPI' ? 6 : kind === 'BREAKDOWN' ? 12 : 24),
    };
    setWidgets(prev =>
      editingWidgetIndex == null
        ? [...prev, spec]
        : prev.map((existing, idx) => (idx === editingWidgetIndex ? spec : existing)),
    );
    setWidgetModalOpen(false);
  };

  const moveWidget = (index: number, delta: number) => {
    const nextIndex = index + delta;
    if (nextIndex < 0 || nextIndex >= widgets.length) return;
    setWidgets(prev => {
      const copy = [...prev];
      const [moved] = copy.splice(index, 1);
      copy.splice(nextIndex, 0, moved);
      return copy;
    });
  };

  const removeWidget = (index: number) => {
    setWidgets(prev => prev.filter((_, idx) => idx !== index));
  };

  const handleSubmit = async (values: DashboardMetaValues) => {
    if (widgets.length === 0) {
      setError('请至少添加一个统计组件后再保存驾驶舱');
      return;
    }
    setError('');
    try {
      await onSave({
        code: (values.code ?? '').trim(),
        name: (values.name ?? '').trim(),
        description: values.description?.trim() || null,
        sortOrder: Number.isFinite(Number(values.sortOrder)) ? Number(values.sortOrder) : 0,
        definition: {widgets},
      });
    } catch (cause) {
      setError(resolveApiErrorMessage(cause, '保存分析驾驶舱失败'));
    }
  };

  const widgetColumns: ColumnsType<WidgetSpec> = useMemo(() => [
    {title: '组件标题', dataIndex: 'title', key: 'title', width: 180},
    {
      title: '类型',
      dataIndex: 'kind',
      key: 'kind',
      width: 110,
      render: (kind: WidgetKind) => <Tag color="blue">{KIND_LABELS[kind] ?? kind}</Tag>,
    },
    {
      title: '数据来源',
      key: 'source',
      ellipsis: true,
      render: (_, record) => {
        const target = targetByKey.get(targetKeyOf(record.applicationId, record.pageId));
        return target ? `${target.applicationName} / ${target.pageName}` : record.pageId;
      },
    },
    {
      title: '口径 / 维度',
      key: 'metric',
      width: 180,
      render: (_, record) => {
        if (record.kind === 'ALERT_LIST') {
          return `展示 ${record.displayFieldIds?.length || '默认'} 列 / 前 ${record.limit ?? 10} 条`;
        }
        return `${record.aggregation ?? 'COUNT'}${record.metricFieldId ? `(${record.metricFieldId})` : ''}${record.groupByFieldId ? ` 按 ${record.groupByFieldId}` : ''}`;
      },
    },
    {
      title: '操作',
      key: 'actions',
      width: 240,
      render: (_, record, index) => (
        <TableActions<WidgetSpec>
          appearance="row"
          selectedKeys={[record.widgetId]}
          selectedRows={[record]}
          buttons={[
            {key: 'up', sort: 0, text: '上移', icon: 'ArrowUpOutlined', argumentMinSize: 1, argumentMaxSize: 1, disabled: index === 0},
            {key: 'down', sort: 1, text: '下移', icon: 'ArrowDownOutlined', argumentMinSize: 1, argumentMaxSize: 1, disabled: index === widgets.length - 1},
            {key: 'edit', sort: 2, text: '编辑', icon: 'EditOutlined', argumentMinSize: 1, argumentMaxSize: 1},
            {key: 'delete', sort: 3, text: '移除', danger: true, argumentMinSize: 1, argumentMaxSize: 1},
          ]}
          onButtonEvents={{
            up: () => moveWidget(index, -1),
            down: () => moveWidget(index, 1),
            edit: () => openEditWidget(index),
            delete: () => removeWidget(index),
          }}
        />
      ),
    },
  ], [targetByKey, widgets.length]);

  return (
    <>
      <Drawer
        title={editing ? `编辑驾驶舱：${editing.name}` : '新建经营分析驾驶舱'}
        open={open}
        width={820}
        destroyOnHidden={!open}
        closable={!saving}
        maskClosable={!saving}
        onClose={onClose}
        extra={
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {key: 'cancel', sort: 0, text: '取消', argumentMinSize: 0, argumentMaxSize: 0, disabled: saving},
              {key: 'save', sort: 1, text: '保存驾驶舱', type: 'primary', icon: 'SaveOutlined', argumentMinSize: 0, argumentMaxSize: 0, disabled: saving},
            ]}
            onButtonEvents={{
              cancel: onClose,
              save: () => metaForm.current?.submit(),
            }}
          />
        }
      >
        {error && <Alert showIcon type="error" title={error} style={{marginBottom: 16}}/>}
        <SForm
          ref={metaForm}
          hideSubmit
          disabled={saving}
          schema={metaSchema}
          formData={meta}
          onChange={event => setMeta((event.formData ?? {}) as DashboardMetaValues)}
          onSubmit={event => void handleSubmit((event.formData ?? {}) as DashboardMetaValues)}
        />
        <Divider/>
        <Space style={{width: '100%', justifyContent: 'space-between', marginBottom: 12}}>
          <Typography.Title level={5} style={{margin: 0}}>
            统计组件编排（{widgets.length} / 24）
          </Typography.Title>
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'addWidget',
                sort: 0,
                text: '新增组件',
                type: 'primary',
                icon: 'PlusOutlined',
                argumentMinSize: 0,
                argumentMaxSize: 0,
                disabled: saving || widgets.length >= 24 || targets.length === 0,
              },
            ]}
            onButtonEvents={{addWidget: openAddWidget}}
          />
        </Space>
        <DataTable<WidgetSpec>
          rowKey="widgetId"
          columns={widgetColumns}
          dataSource={widgets}
          settings={false}
          pagination={false}
          defaultOrder="provided"
          scroll={{x: 'max-content', y: 320}}
        />
      </Drawer>

      <Modal
        title={editingWidgetIndex == null ? '新增统计组件' : '编辑统计组件'}
        open={widgetModalOpen}
        width={640}
        destroyOnHidden={!widgetModalOpen}
        onOk={() => widgetForm.current?.submit()}
        onCancel={() => setWidgetModalOpen(false)}
        okText="确定"
        cancelText="取消"
      >
        {widgetError && <Alert showIcon type="error" title={widgetError} style={{marginBottom: 12}}/>}
        <SForm
          ref={widgetForm}
          hideSubmit
          schema={widgetSchema}
          formData={widgetDraft}
          onChange={event => {
            const next = (event.formData ?? {}) as WidgetFormValues;
            setWidgetDraft(prev => {
              if (prev.targetKey !== next.targetKey) {
                return {...next, metricFieldId: undefined, groupByFieldId: undefined, displayFieldIds: [], sortFieldId: undefined};
              }
              return next;
            });
          }}
          onSubmit={event => commitWidget((event.formData ?? {}) as WidgetFormValues)}
        />
      </Modal>
    </>
  );
}
