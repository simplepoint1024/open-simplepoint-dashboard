import TableActions from '../Table/Actions';
import {Alert, Input, InputNumber, Segmented, Select, Switch, Typography} from 'antd';
import {useEffect, useRef, useState} from 'react';
import {
  compileEditableFilter,
  extractEditableFilter,
  type EditableFilterGroup,
  type EditableFilterRule,
} from './model';
import {
  isTemporalField,
  type AnalyticsFieldOption,
  type RecordFilter,
} from './types';

type LeafOperator = EditableFilterRule['operator'];

const OPERATOR_LABELS: Record<LeafOperator, string> = {
  EQUALS: '等于',
  NOT_EQUALS: '不等于',
  IN: '包含于',
  NOT_IN: '不包含于',
  LIKE: '模糊包含',
  NOT_LIKE: '模糊排除',
  GREATER_THAN: '大于',
  LESS_THAN: '小于',
  GREATER_THAN_OR_EQUAL: '大于等于',
  LESS_THAN_OR_EQUAL: '小于等于',
  BETWEEN: '介于区间',
  NOT_BETWEEN: '不在区间',
  IS_NULL: '为空',
  IS_NOT_NULL: '不为空',
};

function operatorsForField(field?: AnalyticsFieldOption): LeafOperator[] {
  if (!field) return ['EQUALS', 'NOT_EQUALS', 'IS_NULL', 'IS_NOT_NULL'];
  if (field.type === 'BOOLEAN') {
    return ['EQUALS', 'NOT_EQUALS', 'IS_NULL', 'IS_NOT_NULL'];
  }
  if (field.numeric || isTemporalField(field)) {
    return [
      'EQUALS',
      'NOT_EQUALS',
      'GREATER_THAN',
      'GREATER_THAN_OR_EQUAL',
      'LESS_THAN',
      'LESS_THAN_OR_EQUAL',
      'BETWEEN',
      'NOT_BETWEEN',
      'IS_NULL',
      'IS_NOT_NULL',
    ];
  }
  if (field.choices?.length) {
    return ['EQUALS', 'NOT_EQUALS', 'IN', 'NOT_IN', 'IS_NULL', 'IS_NOT_NULL'];
  }
  return ['EQUALS', 'NOT_EQUALS', 'LIKE', 'NOT_LIKE', 'IN', 'NOT_IN', 'IS_NULL', 'IS_NOT_NULL'];
}

export interface FilterBuilderProps {
  value?: RecordFilter | null;
  fields: readonly AnalyticsFieldOption[];
  disabled?: boolean;
  onChange: (next: RecordFilter | null) => void;
}

/** Visual editor for ApplicationFormRecordFilter bound to authorized readable fields. */
export default function FilterBuilder({
  value,
  fields,
  disabled = false,
  onChange,
}: FilterBuilderProps) {
  const [group, setGroup] = useState<EditableFilterGroup>(() => extractEditableFilter(value));
  const lastEmittedRef = useRef<string>(JSON.stringify(value ?? null));
  const fieldById = new Map(fields.map(f => [f.fieldId, f]));

  useEffect(() => {
    const serialized = JSON.stringify(value ?? null);
    if (serialized !== lastEmittedRef.current) {
      lastEmittedRef.current = serialized;
      setGroup(extractEditableFilter(value));
    }
  }, [value]);

  const commit = (nextGroup: EditableFilterGroup) => {
    setGroup(nextGroup);
    const compiled = compileEditableFilter(nextGroup);
    lastEmittedRef.current = JSON.stringify(compiled ?? null);
    onChange(compiled);
  };

  if (group.unsupported) {
    return (
      <Alert
        type="info"
        showIcon
        title="当前组件包含多层嵌套筛选表达式"
        description="为防止覆盖复杂条件，当前已原样保留。如需改为可视化编辑，可点击重置。"
        action={
          <TableActions
            appearance="row"
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[{key: 'reset', sort: 0, text: '重置为可视化', argumentMinSize: 0, argumentMaxSize: 0, disabled}]}
            onButtonEvents={{reset: () => commit({logic: 'AND', rules: []})}}
          />
        }
      />
    );
  }

  const addRule = () => {
    const firstField = fields[0];
    if (!firstField) return;
    const ops = operatorsForField(firstField);
    const defaultValue = firstField.type === 'BOOLEAN'
      ? [true]
      : firstField.choices?.length
        ? [firstField.choices[0].value]
        : [];
    const nextRule: EditableFilterRule = {
      id: `r_${Date.now().toString(36)}_${group.rules.length}`,
      fieldId: firstField.fieldId,
      operator: ops[0],
      values: defaultValue,
    };
    commit({logic: group.logic, rules: [...group.rules, nextRule]});
  };

  const updateRule = (index: number, patch: Partial<EditableFilterRule>) => {
    const nextRules = group.rules.map((rule, idx) => (idx === index ? {...rule, ...patch} : rule));
    commit({logic: group.logic, rules: nextRules});
  };

  const removeRule = (index: number) => {
    const nextRules = group.rules.filter((_, idx) => idx !== index);
    commit({logic: group.logic, rules: nextRules});
  };

  return (
    <div className="sp-filter-builder">
      <div className="sp-filter-builder-head">
        <Segmented
          size="small"
          disabled={disabled || group.rules.length < 2}
          value={group.logic}
          options={[
            {label: '满足全部 (AND)', value: 'AND'},
            {label: '满足任一 (OR)', value: 'OR'},
          ]}
          onChange={logic => commit({logic: logic as 'AND' | 'OR', rules: group.rules})}
        />
        <TableActions
          appearance="row"
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'add',
              sort: 0,
              text: '添加条件',
              icon: 'PlusOutlined',
              argumentMinSize: 0,
              argumentMaxSize: 0,
              disabled: disabled || fields.length === 0 || group.rules.length >= 12,
            },
          ]}
          onButtonEvents={{add: addRule}}
        />
      </div>

      {group.rules.length === 0 ? (
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          未配置筛选条件（默认统计当前权限范围内的全部记录）
        </Typography.Text>
      ) : (
        <div className="sp-filter-rule-list">
          {group.rules.map((rule, idx) => {
            const field = fieldById.get(rule.fieldId);
            const allowedOps = operatorsForField(field);
            return (
              <div key={`${rule.id}_${idx}`} className="sp-filter-rule-card">
                <div className="sp-filter-rule-top">
                  <Select
                    size="small"
                    style={{flex: 1, minWidth: 0}}
                    disabled={disabled}
                    value={rule.fieldId || undefined}
                    placeholder="选择字段"
                    showSearch
                    optionFilterProp="label"
                    options={fields.map(f => ({value: f.fieldId, label: f.label}))}
                    onChange={fieldId => {
                      const nextField = fieldById.get(fieldId);
                      const nextOps = operatorsForField(nextField);
                      const nextOp = nextOps.includes(rule.operator) ? rule.operator : nextOps[0];
                      const nextVals = nextOp === 'IS_NULL' || nextOp === 'IS_NOT_NULL'
                        ? []
                        : nextField?.type === 'BOOLEAN'
                          ? [true]
                          : nextField?.choices?.length
                            ? [nextField.choices[0].value]
                            : [];
                      updateRule(idx, {
                        fieldId,
                        operator: nextOp,
                        values: nextVals,
                      });
                    }}
                  />
                  <Select
                    size="small"
                    style={{width: 112}}
                    disabled={disabled}
                    value={rule.operator}
                    options={allowedOps.map(op => ({value: op, label: OPERATOR_LABELS[op]}))}
                    onChange={operator => {
                      const nextOp = operator as LeafOperator;
                      let nextVals = rule.values;
                      if (nextOp === 'IS_NULL' || nextOp === 'IS_NOT_NULL') {
                        nextVals = [];
                      } else if (nextOp === 'BETWEEN' || nextOp === 'NOT_BETWEEN') {
                        nextVals = [rule.values[0] ?? (field?.numeric ? 0 : ''), rule.values[1] ?? (field?.numeric ? 100 : '')];
                      } else if (nextVals.length === 0) {
                        nextVals = field?.type === 'BOOLEAN'
                          ? [true]
                          : field?.choices?.length
                            ? [field.choices[0].value]
                            : field?.numeric
                              ? [0]
                              : [''];
                      }
                      updateRule(idx, {operator: nextOp, values: nextVals});
                    }}
                  />
                  <TableActions
                    appearance="row"
                    selectedKeys={[rule.id]}
                    selectedRows={[rule]}
                    buttons={[
                      {key: 'remove', sort: 0, text: '', icon: 'DeleteOutlined', danger: true, argumentMinSize: 1, argumentMaxSize: 1, disabled},
                    ]}
                    onButtonEvents={{remove: () => removeRule(idx)}}
                  />
                </div>
                {rule.operator !== 'IS_NULL' && rule.operator !== 'IS_NOT_NULL' && (
                  <div className="sp-filter-rule-value">
                    <FilterValueInput
                      field={field}
                      operator={rule.operator}
                      values={rule.values}
                      disabled={disabled}
                      onChange={values => updateRule(idx, {values})}
                    />
                  </div>
                )}
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
}

function FilterValueInput({
  field,
  operator,
  values,
  disabled,
  onChange,
}: {
  field?: AnalyticsFieldOption;
  operator: LeafOperator;
  values: unknown[];
  disabled: boolean;
  onChange: (values: unknown[]) => void;
}) {
  if (operator === 'BETWEEN' || operator === 'NOT_BETWEEN') {
    if (field?.numeric) {
      return (
        <div className="sp-filter-range-row">
          <InputNumber
            size="small"
            style={{flex: 1}}
            disabled={disabled}
            placeholder="最小值"
            value={values[0] != null && values[0] !== '' ? Number(values[0]) : undefined}
            onChange={v => onChange([v ?? '', values[1] ?? ''])}
          />
          <span>~</span>
          <InputNumber
            size="small"
            style={{flex: 1}}
            disabled={disabled}
            placeholder="最大值"
            value={values[1] != null && values[1] !== '' ? Number(values[1]) : undefined}
            onChange={v => onChange([values[0] ?? '', v ?? ''])}
          />
        </div>
      );
    }
    return (
      <div className="sp-filter-range-row">
        <Input
          size="small"
          disabled={disabled}
          placeholder={isTemporalField(field!) ? 'YYYY-MM-DD' : '起始值'}
          value={values[0] == null ? '' : String(values[0])}
          onChange={e => onChange([e.target.value, values[1] ?? ''])}
        />
        <span>~</span>
        <Input
          size="small"
          disabled={disabled}
          placeholder={isTemporalField(field!) ? 'YYYY-MM-DD' : '结束值'}
          value={values[1] == null ? '' : String(values[1])}
          onChange={e => onChange([values[0] ?? '', e.target.value])}
        />
      </div>
    );
  }

  if (field?.type === 'BOOLEAN') {
    return (
      <Switch
        size="small"
        disabled={disabled}
        checked={values[0] === true || values[0] === 'true'}
        checkedChildren="是"
        unCheckedChildren="否"
        onChange={checked => onChange([checked])}
      />
    );
  }

  if (operator === 'IN' || operator === 'NOT_IN') {
    if (field?.choices?.length) {
      return (
        <Select
          size="small"
          mode="multiple"
          style={{width: '100%'}}
          disabled={disabled}
          placeholder="选择多个枚举值"
          value={values.map(String)}
          options={field.choices.map(c => ({value: c.value, label: c.label}))}
          onChange={next => onChange(next)}
        />
      );
    }
    return (
      <Select
        size="small"
        mode="tags"
        style={{width: '100%'}}
        disabled={disabled}
        placeholder="输入值后回车添加"
        value={values.map(String)}
        onChange={next => onChange(next)}
      />
    );
  }

  if (field?.choices?.length) {
    return (
      <Select
        size="small"
        style={{width: '100%'}}
        disabled={disabled}
        placeholder="选择值"
        value={values[0] == null ? undefined : String(values[0])}
        options={field.choices.map(c => ({value: c.value, label: c.label}))}
        onChange={val => onChange([val])}
      />
    );
  }

  if (field?.numeric) {
    return (
      <InputNumber
        size="small"
        style={{width: '100%'}}
        disabled={disabled}
        placeholder="输入比较数值"
        value={values[0] != null && values[0] !== '' ? Number(values[0]) : undefined}
        onChange={v => onChange(v == null ? [] : [v])}
      />
    );
  }

  return (
    <Input
      size="small"
      disabled={disabled}
      placeholder={field && isTemporalField(field) ? 'YYYY-MM-DD' : '输入匹配值'}
      value={values[0] == null ? '' : String(values[0])}
      onChange={e => onChange(e.target.value ? [e.target.value] : [])}
    />
  );
}
