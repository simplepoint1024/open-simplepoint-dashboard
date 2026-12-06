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
import {fieldKey, type Assignment, type ReceiptField, type ValueSource, type WritebackCatalog,
  type WritebackTarget} from './executionPlanModel';

type MappingInput = {target?: string; source?: ValueSource; constant?: string | number; clear?: boolean;
  snapshot?: string; expression?: string; receipt?: ReceiptField; output?: string};

function mappingInput(assignment?: Assignment, field?: WritebackCatalog['fields'][number]): MappingInput {
  if (!assignment) return {};
  const {target, value} = assignment;
  return {target: fieldKey(target), source: value.source,
    ...('constant' in value ? {
      constant: field?.field.type === 'INT32' && !field.choices.length && value.constant.value != null
        ? Number(value.constant.value) : value.constant.value ?? undefined,
      clear: value.constant.kind === 'NULL',
    } : {}),
    ...('snapshot' in value ? {snapshot: fieldKey(value.snapshot)} : {}),
    ...('calculation' in value ? {expression: value.calculation.expression} : {}),
    ...('receipt' in value ? {receipt: value.receipt, output: value.output} : {})};
}

export default function WritebackMappings({catalog, assignments, editing, onEdit, receiptAvailable, externalReceipt, disabled, onChange}: {
  catalog?: WritebackCatalog; assignments: Assignment[]; receiptAvailable: boolean; externalReceipt: boolean; disabled: boolean;
  editing?: number; onEdit: (index?: number) => void; onChange: (value: Assignment[]) => void;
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
  const fields = [...(catalog?.fields ?? []).map(item => describe(item)),
    ...(catalog?.details ?? []).flatMap(detail => detail.fields.map(item => describe(item, detail)))];
  const names = new Map(fields.map(field => [field.value, field.label]));
  const selected = fields.find(field => field.value === input.target && field.field.writable);
  const sourceLabels: Record<ValueSource, string> = {
    CONSTANT: t('app.execution.plan.constant', '固定值'),
    SNAPSHOT: t('app.execution.plan.snapshot', '提交快照字段'),
    DECISION: t('app.execution.plan.decision', '审批决定'),
    DECIDED_AT: t('app.execution.plan.decisionTime', '审批决定时间'),
    CALCULATION: t('app.execution.plan.calculation', '公式计算'),
    RECEIPT: t('app.execution.plan.receipt', '上一步业务回执'),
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
  if (externalReceipt) receipts.push({value: 'OUTPUT', label: t('app.execution.plan.externalOutput', '外部回执命名字段')});
  const snapshotFields = selected ? fields.filter(field => assignableField(field.field, selected.field)
    && (selected.storageMode !== 'ATTACHMENT' || field.storageMode === 'ATTACHMENT')
    && (!field.target.detailId || field.target.detailId === selected.target.detailId)) : [];
  const available: ValueSource[] = selected?.storageMode === 'ATTACHMENT' ? ['SNAPSHOT'] : ['CONSTANT', 'SNAPSHOT', 'CALCULATION'];
  if (text) available.push('DECISION');
  if (date) available.push('DECIDED_AT');
  if (selected && selected.storageMode !== 'ATTACHMENT' && receiptAvailable && receipts.length) available.push('RECEIPT');
  const targets = fields.filter(field => field.field.writable
    && assignments.every((item, index) => editing === index || fieldKey(item.target) !== field.value));
  const properties: Record<string, RJSFSchema> = {
    target: choice(t('app.execution.plan.targetField', '原单目标字段'), targets),
    ...(selected && {source: choice(t('app.execution.plan.valueSource', '取值来源'),
      available.map(value => ({value, label: sourceLabels[value]})))}),
  };
  if (input.source === 'CONSTANT' && selected) {
    properties.clear = {type: 'boolean', title: t('app.execution.plan.clear', '清空字段')};
    if (!input.clear) {
      const choices = selected.choices.map(item => ({value: item.value,
        label: resolveLocalizedText(item.labelLocalization, locale, undefined, 'TENANT', item.label).text}));
      if (selected.field.type === 'BOOLEAN' && !choices.length) {
        choices.push({value: 'true', label: t('app.execution.plan.true', '是')},
          {value: 'false', label: t('app.execution.plan.false', '否')});
      }
      const title = sourceLabels.CONSTANT;
      const schema = choices.length ? choice(title, choices) : {...scalarFieldSchema(selected.field), title};
      if (!choices.length && text) schema.maxLength = Math.min(selected.field.length ?? 16384, 16384);
      properties.constant = schema;
    }
  }
  if (input.source === 'SNAPSHOT') properties.snapshot = choice(sourceLabels.SNAPSHOT, snapshotFields);
  if (input.source === 'CALCULATION') properties.expression = {type: 'string', pattern: '\\S', maxLength: 8192,
    title: t('app.execution.plan.calculation', '公式计算'),
    description: t('app.execution.plan.formulaHelp', '使用平台公式语法，主表字段可写成 [parent.字段ID]，当前明细字段可写成 [row.字段ID]。')};
  if (input.source === 'RECEIPT') properties.receipt = choice(sourceLabels.RECEIPT, receipts);
  if (input.source === 'RECEIPT' && input.receipt === 'OUTPUT') {
    properties.output = {type: 'string', pattern: '^[A-Za-z0-9_-]{1,64}$',
      title: t('app.execution.plan.outputName', '外部回执字段名')};
  }

  function save(data: MappingInput) {
    if (!selected || !data.source) {setError(true); return;}
    let value: Assignment['value'];
    switch (data.source) {
      case 'CONSTANT': {
        if (!data.clear && data.constant == null) {setError(true); return;}
        const fieldType = selected.field.type;
        const kind: FormValueKind = data.clear ? 'NULL' : fieldType === 'TEXT' ? 'STRING'
          : fieldType === 'INT32' || fieldType === 'INT64' ? 'INTEGER' : fieldType;
        value = {source: 'CONSTANT', constant: {kind, value: data.clear ? null : String(data.constant)}};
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
    next[editing ?? next.length] = {target: selected.target, value};
    onChange(next);
    onEdit(undefined);
    setError(false);
  }

  function edit(index: number) {
    onEdit(index);
    const assignment = assignments[index];
    setInput(mappingInput(assignment, assignment && fields.find(field => field.value === fieldKey(assignment.target))));
    setError(false);
  }

  return <section>
    <div style={{height: 222, minWidth: 0}}>
      <DataTable rowKey="key" storageKey="form.execution.writeback-mappings" pagination={false}
        cards={false} settings={false} selectable={false} defaultOrder="provided"
        scroll={{x: 540}} dataSource={assignments.map((item, index) => ({...item, key: fieldKey(item.target), index}))}
        toolbarExtra={<TableActions selectedKeys={[]} selectedRows={[]} buttons={[{
          key: 'add', sort: 0, icon: 'PlusOutlined', disabled: disabled || editing !== undefined || !targets.length || assignments.length >= 64,
          text: t('app.execution.plan.addMapping', '添加字段映射'),
        }]} onButtonEvents={{add: () => edit(assignments.length)}}/>}
        columns={[
          {key: 'field', title: t('app.execution.plan.targetField', '原单目标字段'), width: 230,
            render: (_, item) => names.get(item.key) ?? item.target.fieldId},
          {key: 'source', title: t('app.execution.plan.valueSource', '取值来源'), width: 150,
            render: (_, item) => sourceLabels[item.value.source]},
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
          setInput(next.target !== input.target ? {target: next.target}
            : next.source !== input.source ? {target: next.target, source: next.source} : next);
          setError(false);
        }}/>
      <TableActions selectedKeys={[]} selectedRows={[]} buttons={[
        {key: 'cancel', sort: 0, text: t('app.cancel', '取消')},
        {key: 'apply', sort: 1, icon: 'CheckOutlined', disabled, text: t('app.execution.plan.applyMapping', '确认映射')},
      ]} onButtonEvents={{cancel: () => onEdit(undefined), apply: () => form.current?.submit()}}/>
    </>}
  </section>;
}
