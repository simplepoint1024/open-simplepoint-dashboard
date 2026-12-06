import {useMemo} from 'react';
import ConditionEditor from '@simplepoint/components/Table/ConditionEditor';
import QueryValue from '@simplepoint/components/Table/QueryValue';
import type {QueryNode} from '@simplepoint/components/Table/query';
import {compileCondition, ruleQueryContract} from '@simplepoint/components/FormDesigner/ruleModel';
import {resolveLocalizedText} from '@simplepoint/shared/i18n/localizedText';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {RuleField} from './executionRuleModel';

const conditionFields = (fields: RuleField[]) => ({fields: fields.map(field => ({fieldId: field.id, type: field.type}))});

export function compileExecutionCondition(node: QueryNode, fields: RuleField[]) {
  return compileCondition(node, conditionFields(fields));
}

export default function ExecutionCondition({fields, label, value, disabled, onChange}: {
  fields: RuleField[]; label: string; value: QueryNode; disabled: boolean; onChange: (value: QueryNode) => void;
}) {
  const {locale} = useI18n();
  const contract = useMemo(() => ruleQueryContract(conditionFields(fields)), [fields]);
  const properties = useMemo(() => Object.fromEntries(fields.map(field => [field.id, {
    title: resolveLocalizedText(field.labelLocalization, locale, undefined, 'TENANT', field.label).text,
    type: field.type === 'BOOLEAN' ? 'boolean' : 'string',
  }])), [fields, locale]);
  return <fieldset disabled={disabled} className="app-execution-condition">
    <legend>{label}</legend>
    <ConditionEditor contract={contract} properties={properties} preserveGroups multiline
      node={value.children ? value : {op: 'and', children: [value]}}
      renderValue={(node, change) => <QueryValue op={node.op} value={node.value} multiline maxLength={2000}
        type={properties[node.field ?? '']?.type} javaType={contract.fields[node.field ?? '']?.javaType}
        onChange={value => {if (!disabled) change({...node, value});}}/>}
      onChange={next => {if (!disabled) onChange(next);}}/>
  </fieldset>;
}
