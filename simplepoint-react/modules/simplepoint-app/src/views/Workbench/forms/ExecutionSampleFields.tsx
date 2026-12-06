import {useMemo} from 'react';
import SForm from '@simplepoint/components/SForm/Lazy';
import {scalarFieldSchema} from '@simplepoint/components/FormRuntime/fieldSchema';
import {choiceValue} from '@simplepoint/components/FormRuntime/choiceValues';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {RJSFSchema} from '@rjsf/utils';
import {executionFormDefaults, type RuleField, type RulePage} from './executionRuleModel';
import type {WritebackCatalog} from './executionPlanModel';

export type ExecutionSample = {values?: Record<string, unknown>; details?: Record<string, Record<string, unknown>[]>};

export default function ExecutionSampleFields({source, sample, disabled, onChange}: {
  source: RulePage; sample: ExecutionSample; disabled: boolean; onChange: (sample: ExecutionSample) => void;
}) {
  const {t, locale} = useI18n();
  const schema = useMemo<RJSFSchema>(() => {
    const title = (item: Pick<RuleField, 'labelLocalization' | 'label'>) =>
      resolveLocalizedText(item.labelLocalization, locale, undefined, 'TENANT', item.label).text;
    const fields = (items: RuleField[], catalog?: WritebackCatalog['fields']) => Object.fromEntries(
      items.filter(field => !field.masked).map(field => {
        const choices = catalog?.find(entry => entry.field.id === field.id)?.choices ?? [];
        const schema = choices.length ? {
          type: field.type === 'BOOLEAN' ? 'boolean' : field.type === 'INT32' ? 'integer' : 'string',
          oneOf: choices.map(option => ({const: choiceValue(field.type, option.value), title: title(option)})),
        } : scalarFieldSchema(field);
        return [field.id, {...schema, title: title(field)}];
      }));
    const details = Object.fromEntries<RJSFSchema>(source.details.filter(detail => detail.fields.length).map(detail => [
      detail.id, {type: 'array', title: title(detail), maxItems: 40, items: {type: 'object', additionalProperties: false,
        properties: fields(detail.fields, source.writeback?.details.find(entry => entry.id === detail.id)?.fields)}},
    ]));
    return {type: 'object', additionalProperties: false, properties: {
      values: {type: 'object', title: t('app.execution.sampleFields', '主表样例'), additionalProperties: false,
        properties: fields([...source.fields, ...source.references], source.writeback?.fields)},
      ...(Object.keys(details).length ? {details: {type: 'object', title: t('app.execution.sampleDetails', '明细样例'),
        additionalProperties: false, properties: details}} : {}),
    }};
  }, [source, t, locale]);
  return <div className="app-execution-sample"><p>{t('app.execution.sampleHelp',
    '填写假设的字段值和关联标识，可添加多行明细。试运行展示条件结果与拟执行输入。业务动作不会发出，依赖真实回执的步骤显示为等待。')}</p>
    <SForm hideSubmit disabled={disabled} schema={schema} formData={sample}
      experimental_defaultFormStateBehavior={executionFormDefaults}
      onChange={({formData}, changed) => {if (changed && !disabled) onChange(formData as ExecutionSample);}}/>
  </div>;
}
