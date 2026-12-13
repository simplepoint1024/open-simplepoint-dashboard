import {useRef, useState} from 'react';
import {Alert} from 'antd';
import type {RJSFSchema} from '@rjsf/utils';
import DataTable from '@simplepoint/components/DataTable';
import type {SFormHandle} from '@simplepoint/components/SForm';
import SForm from '@simplepoint/components/SForm/Lazy';
import TableActions from '@simplepoint/components/Table/Actions';
import {scalarFieldSchema} from '@simplepoint/components/FormRuntime/fieldSchema';
import type {FormValueKind} from '@simplepoint/components/FormRuntime/contracts';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {assignableField, choice, executionFormDefaults} from './executionRuleModel';
import {
  fieldKey,
  numericFieldType,
  type Assignment,
  type ReceiptField,
  type ValueSource,
  type WriteMode,
  type WritebackCatalog,
  type WritebackTarget,
} from './executionPlanModel';

type MappingInput = {
  target?: string;
  mode?: WriteMode;
  source?: ValueSource;
  constant?: string | number;
  clear?: boolean;
  snapshot?: string;
  expression?: string;
  receipt?: ReceiptField;
  output?: string;
};

function mappingInput(assignment?: Assignment, field?: WritebackCatalog['fields'][number]): MappingInput {
  if (!assignment) return {};
  const {target, value, mode} = assignment;
  return {
    target: fieldKey(target),
    mode: mode ?? 'SET',
    source: value.source,
    ...('constant' in value ? {
      constant: field?.field.type === 'INT32' && !field.choices.length && value.constant.value != null
        ? Number(value.constant.value) : value.constant.value ?? undefined,
      clear: value.constant.kind === 'NULL',
    } : {}),
    ...('snapshot' in value ? {snapshot: fieldKey(value.snapshot)} : {}),
    ...('calculation' in value ? {expression: value.calculation.expression} : {}),
    ...('receipt' in value ? {receipt: value.receipt, output: value.output} : {}),
  };
}

export default function WritebackMappings({
  catalog,
  sourceCatalog,
  crossForm = false,
  sourceDetailId,
  targetDetailId,
  assignments,
  editing,
  onEdit,
  receiptAvailable,
  externalReceipt,
  disabled,
  onChange,
}: {
  catalog?: WritebackCatalog;
  sourceCatalog?: WritebackCatalog;
  crossForm?: boolean;
  sourceDetailId?: string;
  targetDetailId?: string;
  assignments: Assignment[];
  receiptAvailable: boolean;
  externalReceipt: boolean;
  disabled: boolean;
  editing?: number;
  onEdit: (index?: number) => void;
  onChange: (value: Assignment[]) => void;
}) {
  const {t, locale} = useI18n();
  const form = useRef<SFormHandle>(null);
  const [input, setInput] = useState<MappingInput>({});
  const [error, setError] = useState(false);

  const describe = (entry: WritebackCatalog['fields'][number], detail?: WritebackCatalog['details'][number]) => {
    const target: WritebackTarget = {fieldId: entry.field.id, ...(detail && {detailId: detail.id})};
    const label = resolveLocalizedText(entry.field.labelLocalization, locale, undefined, 'TENANT', entry.field.label).text;
    const group = detail && resolveLocalizedText(detail.labelLocalization, locale, undefined, 'TENANT', detail.label).text;
    return {...entry, target, value: fieldKey(target), label: group ? group + ' / ' + label : label};
  };

  const targetFields = [
    ...(catalog?.fields ?? []).map(item => describe(item)),
    ...(crossForm
      ? (targetDetailId
        ? (catalog?.details ?? []).filter(detail => detail.id === targetDetailId)
          .flatMap(detail => detail.fields.map(item => describe(item, detail)))
        : [])
      : (catalog?.details ?? []).flatMap(detail => detail.fields.map(item => describe(item, detail)))),
  ];
  const originCatalog = sourceCatalog ?? catalog;
  const sourceDetails = crossForm
    ? (sourceDetailId ? (originCatalog?.details ?? []).filter(detail => detail.id === sourceDetailId) : [])
    : (originCatalog?.details ?? []);
  const sourceFields = [
    ...(originCatalog?.fields ?? []).map(item => describe(item)),
    ...sourceDetails.flatMap(detail => detail.fields.map(item => describe(item, detail))),
  ];

  const names = new Map(targetFields.map(field => [field.value, field.label]));
  const selected = targetFields.find(field => field.value === input.target && field.field.writable);
  const isNumericTarget = numericFieldType(selected?.field.type);
  const effectiveMode: WriteMode = isNumericTarget ? (input.mode ?? 'SET') : 'SET';

  const sourceLabels: Record<ValueSource, string> = {
    CONSTANT: t('app.execution.plan.constant', '固定值'),
    SNAPSHOT: t('app.execution.plan.snapshot', '来源字段值'),
    DECISION: t('app.execution.plan.decision', '审批决定'),
    DECIDED_AT: t('app.execution.plan.decisionTime', '触发/审批时间'),
    CALCULATION: t('app.execution.plan.calculation', '公式计算'),
    RECEIPT: t('app.execution.plan.receipt', '上一步业务回执'),
  };
  const modeLabels: Record<WriteMode, string> = {
    SET: t('app.execution.plan.modeSet', '覆盖写入'),
    ADD: t('app.execution.plan.modeAdd', '累加'),
    SUBTRACT: t('app.execution.plan.modeSubtract', '扣减'),
  };

  const text = selected && ['STRING', 'TEXT'].includes(selected.field.type);
  const date = selected && ['DATE', 'DATETIME'].includes(selected.field.type);
  const receipts: {value: ReceiptField; label: string}[] = [];
  if (text) receipts.push(
    {value: 'OPERATION_ID', label: t('app.execution.plan.operationId', '业务操作编号')},
    {value: 'RESULT', label: t('app.execution.plan.result', '业务结果')},
    {value: 'REASON', label: t('app.execution.plan.reason', '失败原因')});
  if (text || selected?.field.type === 'UUID') receipts.push(
    {value: 'RECORD_ID', label: t('app.execution.plan.recordId', '结果记录编号')});
  if (date) receipts.push({value: 'COMPLETED_AT', label: t('app.execution.plan.completedAt', '业务完成时间')});
  if (externalReceipt && !crossForm) receipts.push({value: 'OUTPUT', label: t('app.execution.plan.externalOutput', '外部回执命名字段')});

  const snapshotFields = selected
    ? sourceFields.filter(field =>
      (effectiveMode === 'SET'
        ? assignableField(field.field, selected.field)
        : numericFieldType(field.field.type))
      && (selected.storageMode !== 'ATTACHMENT' || field.storageMode === 'ATTACHMENT')
      && (crossForm
        ? !field.target.detailId || (!!sourceDetailId && field.target.detailId === sourceDetailId
          && (!targetDetailId || selected.target.detailId === targetDetailId))
        : !field.target.detailId || field.target.detailId === selected.target.detailId))
    : [];

  const available: ValueSource[] = selected?.storageMode === 'ATTACHMENT'
    ? ['SNAPSHOT']
    : ['CONSTANT', 'SNAPSHOT', 'CALCULATION'];
  if (text && effectiveMode === 'SET') available.push('DECISION');
  if (date && effectiveMode === 'SET') available.push('DECIDED_AT');
  if (selected && selected.storageMode !== 'ATTACHMENT' && receiptAvailable && receipts.length && effectiveMode === 'SET') {
    available.push('RECEIPT');
  }

  const targets = targetFields.filter(field => field.field.writable
    && assignments.every((item, index) => editing === index || fieldKey(item.target) !== field.value));

  const targetFieldTitle = crossForm
    ? t('app.execution.plan.relatedTargetField', '关联目标表单字段')
    : t('app.execution.plan.targetField', '原单目标字段');

  const properties: Record<string, RJSFSchema> = {
    target: choice(targetFieldTitle, targets),
    ...(selected && isNumericTarget && {
      mode: choice(t('app.execution.plan.writeMode', '写入方式'), [
        {value: 'SET', label: modeLabels.SET},
        {value: 'ADD', label: modeLabels.ADD},
        {value: 'SUBTRACT', label: modeLabels.SUBTRACT},
      ]),
    }),
    ...(selected && {
      source: choice(t('app.execution.plan.valueSource', '取值来源'),
        available.map(value => ({value, label: sourceLabels[value]}))),
    }),
  };

  if (input.source === 'CONSTANT' && selected) {
    if (effectiveMode === 'SET') {
      properties.clear = {type: 'boolean', title: t('app.execution.plan.clear', '清空字段')};
    }
    if (!input.clear || effectiveMode !== 'SET') {
      const choices = selected.choices.map(item => ({
        value: item.value,
        label: resolveLocalizedText(item.labelLocalization, locale, undefined, 'TENANT', item.label).text,
      }));
      if (selected.field.type === 'BOOLEAN' && !choices.length) {
        choices.push(
          {value: 'true', label: t('app.execution.plan.true', '是')},
          {value: 'false', label: t('app.execution.plan.false', '否')});
      }
      const title = sourceLabels.CONSTANT;
      const schema = choices.length ? choice(title, choices) : {...scalarFieldSchema(selected.field), title};
      if (!choices.length && text) schema.maxLength = Math.min(selected.field.length ?? 16384, 16384);
      properties.constant = schema;
    }
  }
  if (input.source === 'SNAPSHOT') properties.snapshot = choice(sourceLabels.SNAPSHOT, snapshotFields);
  if (input.source === 'CALCULATION') {
    const detailHint = originCatalog?.details?.length
      ? ` ${t('app.execution.plan.detailFormulaHint', '可汇总明细如 SUM([明细ID.字段ID])')} (${originCatalog.details.map(d => d.id).join(', ')})`
      : '';
    properties.expression = {
      type: 'string',
      pattern: '\\S',
      maxLength: 8192,
      title: t('app.execution.plan.calculation', '公式计算'),
      description: t(
        'app.execution.plan.formulaHelp',
        '使用平台公式语法，主表字段可写成 [parent.字段ID]，明细行内可写成 [row.字段ID]，主表聚合明细可写成 SUM([明细ID.字段ID])。',
      ) + detailHint,
    };
  }
  if (input.source === 'RECEIPT') properties.receipt = choice(sourceLabels.RECEIPT, receipts);
  if (input.source === 'RECEIPT' && input.receipt === 'OUTPUT') {
    properties.output = {
      type: 'string',
      pattern: '^[A-Za-z0-9_-]{1,64}$',
      title: t('app.execution.plan.outputName', '外部回执字段名'),
    };
  }

  function save(data: MappingInput) {
    if (!selected || !data.source) {setError(true); return;}
    let value: Assignment['value'];
    switch (data.source) {
      case 'CONSTANT': {
        const clearing = effectiveMode === 'SET' && Boolean(data.clear);
        if (!clearing && data.constant == null) {setError(true); return;}
        const fieldType = selected.field.type;
        const kind: FormValueKind = clearing ? 'NULL' : fieldType === 'TEXT' ? 'STRING'
          : fieldType === 'INT32' || fieldType === 'INT64' ? 'INTEGER' : fieldType;
        value = {source: 'CONSTANT', constant: {kind, value: clearing ? null : String(data.constant)}};
        break;
      }
      case 'SNAPSHOT': {
        const origin = snapshotFields.find(field => data.snapshot === field.value);
        if (!origin) {setError(true); return;}
        value = {source: 'SNAPSHOT', snapshot: origin.target};
        break;
      }
      case 'CALCULATION':
        value = {source: 'CALCULATION', calculation: {languageVersion: '1', expression: data.expression!}};
        break;
      case 'RECEIPT':
        if (!data.receipt) {setError(true); return;}
        value = {source: 'RECEIPT', receipt: data.receipt, ...(data.receipt === 'OUTPUT' && {output: data.output})};
        break;
      default:
        value = {source: data.source};
    }
    const next = assignments.slice();
    next[editing ?? next.length] = {
      target: selected.target,
      value,
      ...(effectiveMode !== 'SET' ? {mode: effectiveMode} : {}),
    };
    onChange(next);
    onEdit(undefined);
    setError(false);
  }

  function edit(index: number) {
    onEdit(index);
    const assignment = assignments[index];
    setInput(mappingInput(assignment, assignment && targetFields.find(field => field.value === fieldKey(assignment.target))));
    setError(false);
  }

  return <section>
    <div style={{height: 222, minWidth: 0}}>
      <DataTable rowKey="key" storageKey="form.execution.writeback-mappings" pagination={false}
        cards={false} settings={false} selectable={false} defaultOrder="provided"
        scroll={{x: 560}} dataSource={assignments.map((item, index) => ({...item, key: fieldKey(item.target), index}))}
        toolbarExtra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{
          key: 'add', sort: 0, icon: 'PlusOutlined',
          disabled: disabled || editing !== undefined || !targets.length || assignments.length >= 64,
          text: t('app.execution.plan.addMapping', '添加字段映射'),
        }]} onButtonEvents={{add: () => edit(assignments.length)}}/>}
        columns={[
          {key: 'field', title: targetFieldTitle, width: 220,
            render: (_, item) => names.get(item.key) ?? item.target.fieldId},
          {key: 'source', title: t('app.execution.plan.valueSource', '取值来源'), width: 180,
            render: (_, item) => item.mode && item.mode !== 'SET'
              ? `${sourceLabels[item.value.source]} · ${modeLabels[item.mode]}`
              : sourceLabels[item.value.source]},
          {key: 'actions', title: t('app.designer.actions', '操作'), width: 160,
            render: (_, item) => <TableActions appearance="row" selectedKeys={[]} selectedRows={[]} buttons={[
              {key: 'edit', sort: 0, icon: 'EditOutlined', disabled: disabled || editing !== undefined,
                text: t('table.button.edit', '编辑')},
              {key: 'remove', sort: 1, icon: 'DeleteOutlined', disabled: disabled || editing !== undefined, danger: true,
                text: t('table.button.delete', '删除')},
            ]} onButtonEvents={{edit: () => edit(item.index),
              remove: () => onChange(assignments.filter((_, index) => index !== item.index))}}/>},
        ]}/>
    </div>
    {editing !== undefined && <>
      {error && <Alert showIcon type="error" title={t('app.execution.incomplete', '请补全字段映射或修正条件')}/>}
      <SForm ref={form} experimental_defaultFormStateBehavior={executionFormDefaults} hideSubmit disabled={disabled} formData={input}
        schema={{type: 'object', properties, required: Object.keys(properties).filter(key => key !== 'clear')}}
        onSubmit={({formData}) => {if (formData && !disabled) save(formData as MappingInput);}}
        onChange={({formData}, changed) => {
          if (!changed || disabled || !formData) return;
          const next = formData as MappingInput;
          setInput(next.target !== input.target
            ? {target: next.target, mode: 'SET'}
            : next.mode !== input.mode
              ? {target: next.target, mode: next.mode}
              : next.source !== input.source
                ? {target: next.target, mode: next.mode, source: next.source}
                : next);
          setError(false);
        }}/>
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
        {key: 'cancel', sort: 0, text: t('app.cancel', '取消')},
        {key: 'apply', sort: 1, icon: 'CheckOutlined', disabled, text: t('app.execution.plan.applyMapping', '确认映射')},
      ]} onButtonEvents={{cancel: () => onEdit(undefined), apply: () => form.current?.submit()}}/>
    </>}
  </section>;
}
