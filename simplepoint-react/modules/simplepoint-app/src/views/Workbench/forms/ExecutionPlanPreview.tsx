import DataTable from '@simplepoint/components/DataTable';
import type {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {formatTemporal} from '@simplepoint/shared/format/temporal';
import {fieldKey, receiptTrigger, type Assignment, type PlanTrigger, type WritebackTarget} from './executionPlanModel';
import type {RulePage} from './executionRuleModel';

type Change = {target: WritebackTarget; rowId?: string; before: unknown; after: unknown};
type Step = {
  step: string;
  label: string;
  trigger: PlanTrigger;
  matched: boolean;
  skippedBy?: string;
  assignments: Assignment[];
  changes: Change[];
  input?: Record<string, unknown>;
};
type Locale = Pick<ReturnType<typeof useI18n>, 't' | 'locale'>;

export default function ExecutionPlanPreview({steps, source, t, locale}: Locale & {steps: Step[]; source: RulePage}) {
  const names = new Map<string, string>();
  const fieldTypes = new Map<string, string>();
  const add = (fields: NonNullable<RulePage['writeback']>['fields'], detailId?: string, prefix?: string) => {
    for (const {field} of fields) {
      const key = fieldKey({fieldId: field.id, detailId});
      const label = resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text;
      if (!names.has(key)) names.set(key, prefix ? `${prefix} / ${label}` : label);
      if (!fieldTypes.has(key)) fieldTypes.set(key, field.type);
    }
  };
  add(source.writeback?.fields ?? []);
  source.writeback?.details.forEach(detail => add(detail.fields, detail.id));
  source.relatedWritebacks?.forEach(related => add(related.writeback.fields, undefined, related.targetPageName));
  const describe = (target: WritebackTarget) => names.get(fieldKey(target)) ?? target.fieldId;
  const value = (target: WritebackTarget, input: unknown) => {
    if (input == null) return '—';
    const type = fieldTypes.get(fieldKey(target));
    if (type === 'DATE' || type === 'DATETIME' || type === 'TIME') return formatTemporal(input,
      {locale, kind: type === 'DATE' ? 'date' : type === 'TIME' ? 'time' : 'datetime'});
    return typeof input === 'object' ? JSON.stringify(input) : String(input);
  };
  const types = {
    CONSTANT: t('app.execution.plan.constant', '固定值'),
    SNAPSHOT: t('app.execution.plan.snapshot', '提交快照字段'),
    DECISION: t('app.execution.plan.decision', '审批决定'),
    DECIDED_AT: t('app.execution.plan.decisionTime', '审批决定时间'),
    CALCULATION: t('app.execution.plan.calculation', '公式计算'),
    RECEIPT: t('app.execution.plan.receipt', '上一步业务回执'),
  };
  const modes = {
    SET: '',
    ADD: ` (${t('app.execution.plan.modeAdd', '累加')})`,
    SUBTRACT: ` (${t('app.execution.plan.modeSubtract', '扣减')})`,
  };
  return <div style={{height: 260, minWidth: 0}}>
    <DataTable rowKey="step" storageKey="app.execution.plan.preview" pagination={false}
      cards={false} settings={false} selectable={false} defaultOrder="provided" scroll={{x: 690}}
      dataSource={steps} columns={[
        {key: 'step', title: t('app.execution.plan.step', '步骤'), width: 165, dataIndex: 'label'},
        {key: 'condition', title: t('app.execution.condition', '执行条件'), width: 160, render: (_, item) => {
          if (item.skippedBy) return t('app.execution.plan.skippedUpstream', {
            step: steps.find(step => step.step === item.skippedBy)?.label ?? item.skippedBy,
          });
          if (!item.matched) return t('app.execution.notMatched', '本次数据未命中执行条件');
          return receiptTrigger(item.trigger.kind)
            ? t('app.execution.plan.awaitReceipt', '条件命中，等待前置回执')
            : t('app.execution.plan.conditionMatched', '条件命中');
        }},
        {key: 'fields', title: t('app.execution.plan.targetField', '目标字段'), width: 195,
          render: (_, item) => item.assignments.map(entry => <div key={fieldKey(entry.target)}>
            {describe(entry.target)} · {types[entry.value.source]}{modes[entry.mode ?? 'SET']}
          </div>)},
        ...(steps.some(step => step.input) ? [{key: 'input', title: t('app.execution.sampleInput', '拟传入动作的值'), width: 210,
          render: (_: unknown, item: Step) => item.input && <details><summary>{t('app.execution.viewSampleInput', '查看输入')}</summary>
            <pre style={{whiteSpace: 'pre-wrap', overflowWrap: 'anywhere'}}>{JSON.stringify(item.input, null, 2)}</pre></details>}] : []),
        {key: 'changes', title: t('app.execution.plan.changes', '字段变更'), width: 220,
          render: (_, item) => item.changes.map(change =>
            <div key={JSON.stringify([change.target.detailId, change.target.fieldId, change.rowId])}>
              {describe(change.target)} {value(change.target, change.before)} → {value(change.target, change.after)}
            </div>)},
      ]}/>
  </div>;
}
