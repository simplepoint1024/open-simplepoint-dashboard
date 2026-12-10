import {useMemo, useState} from 'react';
import {Alert, App, Empty, Segmented, Spin, Tag} from 'antd';
import TableActions from '../Table/Actions';
import {post, put} from '@simplepoint/shared/api/methods';
import {resolveApiErrorMessage} from '@simplepoint/shared/api/client';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useOperationScope} from '@simplepoint/shared/hooks/useOperationScope';
import {useOwnedData} from '@simplepoint/shared/hooks/useOwnedData';
import {usePageSelected} from '@simplepoint/shared/page/hooks';
import type {ApplicationFormRuntimeView, FormFieldDefinition} from './contracts';
import {
  editableFieldIds,
  runtimeIdentity,
  type FormRecord,
  type FormRecordPage,
  type RecordRow,
  type recordPageQuery,
} from './recordTableModel';

const UNASSIGNED_KEY = '__unassigned__';

function formatCardValue(field: FormFieldDefinition, value: unknown, locale: string): string {
  if (value == null || value === '') return '—';
  if (field.choices?.length) {
    const matched = field.choices.find(item => String(item.value) === String(value));
    if (matched) return matched.label;
  }
  if (field.type === 'DATE' || field.type === 'DATETIME' || field.type === 'TIME') {
    return formatTemporal(value, {
      locale,
      kind: field.type === 'DATE' ? 'date' : field.type === 'TIME' ? 'time' : 'datetime',
    });
  }
  if (field.type === 'BOOLEAN') {
    return value ? '✓' : '—';
  }
  return typeof value === 'object' ? JSON.stringify(value) : String(value);
}

function typedChoiceValue(field: FormFieldDefinition, raw: string): unknown {
  if (field.type === 'INT32') return Number(raw);
  if (field.type === 'BOOLEAN') return raw === 'true';
  return raw;
}

export default function RecordKanbanView({
  baseUrl,
  descriptor,
  choiceFields,
  filter,
  sorts,
  available,
  canEdit,
  onOpenDetail,
  onMutated,
}: {
  baseUrl: string;
  descriptor: ApplicationFormRuntimeView;
  choiceFields: FormFieldDefinition[];
  filter?: ReturnType<typeof recordPageQuery>['filter'];
  sorts?: ReturnType<typeof recordPageQuery>['sorts'];
  available: boolean;
  canEdit: boolean;
  onOpenDetail: (row: RecordRow) => void;
  onMutated: () => void;
}) {
  const {t, locale} = useI18n();
  const {message} = App.useApp();
  const selected = usePageSelected();
  const operation = useOperationScope(baseUrl + '/kanban');
  const [groupFieldId, setGroupFieldId] = useState(choiceFields[0]?.fieldId ?? '');
  const [dragRecordId, setDragRecordId] = useState<string>();
  const [dragOverColumn, setDragOverColumn] = useState<string>();

  const activeField = useMemo(
    () => choiceFields.find(item => item.fieldId === groupFieldId) ?? choiceFields[0],
    [choiceFields, groupFieldId],
  );

  const board = useOwnedData<FormRecordPage>(
    ['app-record-kanban', baseUrl, filter, sorts],
    ({signal}) => post<FormRecordPage>(
      baseUrl + '/query',
      {page: 0, size: 200, fieldIds: [], filter, sorts: sorts ?? []},
      {signal, notifyOnError: false},
    ),
    {enabled: selected && !!activeField, retry: false},
  );

  const displayFields = useMemo(() => {
    const others = descriptor.document.fields.filter(field =>
      field.fieldId !== activeField?.fieldId && field.type !== 'JSON');
    return {title: others[0], details: others.slice(1, 4)};
  }, [activeField?.fieldId, descriptor.document.fields]);

  const draftEditable = useMemo(() => editableFieldIds(descriptor, undefined, 'DRAFT'), [descriptor]);
  const submittedEditable = useMemo(() => editableFieldIds(descriptor, undefined, 'SUBMITTED'), [descriptor]);

  const canDragRecord = (record: FormRecord) => {
    if (!available || !canEdit || operation.busy || !activeField) return false;
    const allowed = record.state === 'SUBMITTED' ? submittedEditable : draftEditable;
    return allowed.has(activeField.fieldId);
  };

  const columns = useMemo(() => {
    if (!activeField) return [];
    const records = board.data?.records ?? [];
    const buckets = new Map<string, FormRecord[]>();
    for (const option of activeField.choices ?? []) {
      buckets.set(String(option.value), []);
    }
    const unassigned: FormRecord[] = [];
    for (const record of records) {
      const val = record.values?.[activeField.fieldId];
      const key = val == null || val === '' ? UNASSIGNED_KEY : String(val);
      if (buckets.has(key)) {
        buckets.get(key)!.push(record);
      } else {
        unassigned.push(record);
      }
    }
    const result = (activeField.choices ?? []).map(option => ({
      key: String(option.value),
      label: option.label,
      records: buckets.get(String(option.value)) ?? [],
      droppable: true,
    }));
    if (unassigned.length) {
      result.push({
        key: UNASSIGNED_KEY,
        label: t('app.runtime.kanban.unassigned', '未分类'),
        records: unassigned,
        droppable: false,
      });
    }
    return result;
  }, [activeField, board.data?.records, t]);

  const handleDrop = async (targetColumnKey: string) => {
    const movingId = dragRecordId;
    setDragRecordId(undefined);
    setDragOverColumn(undefined);
    if (!movingId || !activeField || targetColumnKey === UNASSIGNED_KEY || !available || operation.busy) return;
    const record = (board.data?.records ?? []).find(item => item.id === movingId);
    if (!record || !canDragRecord(record)) return;
    const currentKey = record.values?.[activeField.fieldId];
    if (currentKey != null && String(currentKey) === targetColumnKey) return;
    const request = operation.begin();
    if (!request) return;
    try {
      await put(
        `${baseUrl}/${encodeURIComponent(record.id)}`,
        {
          runtime: runtimeIdentity(descriptor),
          idempotencyKey: crypto.randomUUID(),
          expectedVersion: record.version,
          state: record.state,
          values: {[activeField.fieldId]: typedChoiceValue(activeField, targetColumnKey)},
        },
        {signal: request.signal, notifyOnError: false},
      );
      if (!operation.current(request.signal)) return;
      message.success(t('app.runtime.kanban.moved', '记录状态已更新'));
      await board.refetch();
      onMutated();
    } catch (cause) {
      if (operation.current(request.signal)) {
        message.error(resolveApiErrorMessage(cause, t('app.runtime.kanban.moveFailed', '看板移动更新失败')));
      }
    } finally {
      operation.finish(request);
    }
  };

  if (!activeField) return null;

  return <section className="sp-kanban-wrap">
    <div className="sp-kanban-toolbar">
      {choiceFields.length > 1 ? (
        <Segmented
          size="small"
          value={activeField.fieldId}
          options={choiceFields.map(field => ({value: field.fieldId, label: field.label}))}
          onChange={value => setGroupFieldId(String(value))}
        />
      ) : (
        <Tag>{t('app.runtime.kanban.groupBy', '按「{field}」分组', {field: activeField.label})}</Tag>
      )}
      <TableActions
        selectedKeys={[]}
        selectedRows={[]}
        buttons={[{
          key: 'refresh',
          sort: 0,
          icon: 'ReloadOutlined',
          disabled: board.isFetching || operation.busy,
          text: t('app.runtime.kanban.refresh', '刷新看板'),
        }]}
        onButtonEvents={{refresh: () => void board.refetch()}}
      />
    </div>
    {board.error && <Alert type="error" showIcon title={resolveApiErrorMessage(board.error, t('app.runtime.loadFailed', '应用页面加载失败'))}/>}
    {(board.data?.total ?? 0) > 200 && (
      <Alert type="info" showIcon title={t('app.runtime.kanban.limitHint', '看板最多展示前 200 条记录，请结合筛选条件查看或切回列表视图。')}/>
    )}
    {board.isFetching && !board.data ? (
      <div style={{padding: 40, textAlign: 'center'}}><Spin/></div>
    ) : (
      <div className="sp-kanban-board">
        {columns.map(column => (
          <div
            key={column.key}
            className={`sp-kanban-column${dragOverColumn === column.key ? ' is-drag-over' : ''}`}
            onDragOver={event => {
              if (column.droppable && dragRecordId) {
                event.preventDefault();
                if (dragOverColumn !== column.key) setDragOverColumn(column.key);
              }
            }}
            onDragLeave={() => {
              if (dragOverColumn === column.key) setDragOverColumn(undefined);
            }}
            onDrop={event => {
              event.preventDefault();
              void handleDrop(column.key);
            }}
          >
            <div className="sp-kanban-column-head">
              <span>{column.label}</span>
              <Tag>{column.records.length}</Tag>
            </div>
            <div className="sp-kanban-column-cards">
              {column.records.length === 0 ? (
                <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={t('app.runtime.kanban.empty', '暂无记录')}/>
              ) : column.records.map(record => {
                const draggable = canDragRecord(record);
                const titleValue = displayFields.title
                  ? formatCardValue(displayFields.title, record.values?.[displayFields.title.fieldId], locale)
                  : record.id.slice(0, 8);
                const row: RecordRow = {
                  ...record.values,
                  id: record.id,
                  version: record.version,
                  recordState: record.state,
                };
                return <div
                  key={record.id}
                  className="sp-kanban-card"
                  draggable={draggable}
                  onDragStart={() => setDragRecordId(record.id)}
                  onDragEnd={() => {setDragRecordId(undefined); setDragOverColumn(undefined);}}
                  onClick={() => onOpenDetail(row)}
                >
                  <div className="sp-kanban-card-title">{titleValue}</div>
                  {displayFields.details.map(field => (
                    <div key={field.fieldId} className="sp-kanban-card-row">
                      <span>{field.label}</span>
                      <span className="sp-kanban-card-row-val">
                        {formatCardValue(field, record.values?.[field.fieldId], locale)}
                      </span>
                    </div>
                  ))}
                  <div className="sp-kanban-card-foot">
                    <Tag color={record.state === 'SUBMITTED' ? 'blue' : 'default'}>
                      {record.state === 'SUBMITTED'
                        ? t('app.runtime.record.state.submitted', '已提交')
                        : t('app.runtime.record.state.draft', '草稿')}
                    </Tag>
                    {draggable && (
                      <span style={{fontSize: 11, color: 'var(--sp-text-secondary, rgba(15,23,42,0.45))'}}>
                        {t('app.runtime.kanban.dragHint', '可拖拽切换')}
                      </span>
                    )}
                  </div>
                </div>;
              })}
            </div>
          </div>
        ))}
      </div>
    )}
  </section>;
}
