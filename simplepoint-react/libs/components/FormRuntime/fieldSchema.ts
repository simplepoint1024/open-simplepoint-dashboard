import type {FormFieldDefinition, FormComponentDefinition, FormValue} from './contracts.ts';
import {choiceValue} from './choiceValues.ts';
import {selectionOptions} from '../FormComponents/Standard/model.ts';

type ScalarField = Pick<FormFieldDefinition, 'type' | 'length' | 'precision' | 'scale'>;
export function scalarFieldSchema(field: ScalarField): Record<string, unknown> {
  switch (field.type) {
    case 'BOOLEAN':
      return {type: 'boolean'};
    case 'INT32':
      return {type: 'integer', minimum: -2147483648, maximum: 2147483647};
    case 'INT64':
      return {
        type: ['string', 'null'],
        pattern: '^[+-]?[0-9]+$',
        maxLength: 2000,
        'x-decimal': {scale: 0, minimum: '-9223372036854775808', maximum: '9223372036854775807'},
        'x-ui': {widget: 'Decimal'},
      };
    case 'DECIMAL':
      return {
        type: ['string', 'null'],
        maxLength: 2000,
        'x-decimal': decimalConstraints(field),
        'x-ui': {widget: 'Decimal'},
      };
    case 'DATE':
      return {type: 'string', format: 'date'};
    case 'DATETIME':
      return {type: 'string', format: 'date-time'};
    case 'TIME':
      return {type: 'string', format: 'time'};
    case 'UUID':
      return {type: 'string', format: 'uuid'};
    case 'JSON':
      return {type: 'string', 'x-json-value': true, 'x-ui': {widget: 'textarea', format: 'json'}};
    case 'TEXT':
      return {type: 'string'};
    default:
      return {type: 'string', ...(field.length ? {maxLength: field.length} : {})};
  }
}

export function fieldSchema(field: FormFieldDefinition, component: FormComponentDefinition) {
  const base: Record<string, unknown> = {
    title: component.label || field.label,
    ...(field.reference ? {'x-form-reference': field.reference, 'x-ui': {widget: 'FormReference'}} : {}),
    ...(component.description ? {description: component.description} : {}),
    ...scalarFieldSchema(field),
  };
  if (component.componentType === 'field.rating')
    Object.assign(base, {minimum: 0, maximum: Number(component.properties.count?.value ?? 5)});
  if (component.componentType === 'field.cascader' || component.componentType === 'field.transfer') {
    base['x-display-selection'] = {
      kind: component.componentType === 'field.cascader' ? 'path' : 'multiple',
      options: selectionOptions(component.properties.options?.value ?? undefined),
    };
  }
  if (component.componentType === 'field.schedule-rule') {
    base['x-ui'] = {widget: 'ScheduleRule'};
  }
  if (component.componentType === 'field.location') {
    base['x-ui'] = {widget: 'Location'};
  }
  if (component.componentType === 'field.phone') {
    base['x-ui'] = {widget: 'Phone'};
    base['x-display-format'] = 'phone';
  }
  if (component.componentType === 'field.invoice') {
    base['x-ui'] = {widget: 'Invoice'};
    base['x-display-format'] = 'invoice';
  }
  if (component.componentType === 'field.remote-plugin') {
    base['x-ui'] = {widget: 'RemotePlugin'};
  }
  if (['field.user', 'field.role', 'field.organization', 'field.tenant'].includes(component.componentType)) {
    const kind = component.componentType.slice('field.'.length) as 'user' | 'role' | 'organization' | 'tenant';
    base['x-display-identity'] = {
      kind,
      directory: component.properties?.directory?.value ?? undefined,
      multiple: component.properties?.multiple?.value === 'true' || field.type === 'JSON',
    };
  }
  if (field.choices.length) {
    base.type = field.type === 'BOOLEAN' ? 'boolean' : field.type === 'INT32' ? 'integer' : 'string';
    delete base['x-ui'];
    delete base['x-decimal'];
    delete base.pattern;
    base.oneOf = field.choices.map((choice) => ({const: choiceValue(field.type, choice.value), title: choice.label}));
  }
  if (field.validation && (field.type === 'STRING' || field.type === 'TEXT')) {
    const {minLength, maxLength, pattern, patternMessage} = field.validation;
    if (minLength != null) base.minLength = minLength;
    if (maxLength != null) base.maxLength = Math.min(maxLength, field.length ?? maxLength);
    if (pattern) base['x-business-pattern'] = pattern;
    if (patternMessage) base['x-validation-text'] = {pattern: patternMessage};
  }
  const defaultValue =
    field.choices.length && field.defaultValue?.value != null
      ? choiceValue(field.type, field.defaultValue.value)
      : field.type === 'INT64' && field.defaultValue?.kind === 'INTEGER'
        ? field.defaultValue.value
        : defaultFormValue(field.defaultValue);
  if (defaultValue !== undefined) base.default = defaultValue;
  return base;
}

function decimalConstraints(field: ScalarField) {
  const precision = field.precision ?? 18,
    scale = field.scale ?? 2;
  const maximum = ('9'.repeat(precision - scale) || '0') + (scale ? '.' + '9'.repeat(scale) : '');
  return {precision, scale, minimum: '-' + maximum, maximum};
}

function formValue(value?: FormValue | null): unknown {
  if (!value || value.kind === 'NULL') return undefined;
  const text = value.value ?? '';
  switch (value.kind) {
    case 'BOOLEAN':
      return text === 'true';
    case 'INTEGER':
      return text;
    case 'DECIMAL':
      return text;
    case 'JSON':
      try {
        return JSON.parse(text);
      } catch {
        return text;
      }
    default:
      return text;
  }
}

function defaultFormValue(value?: FormValue | null): unknown {
  if (value?.kind === 'JSON') return value.value ?? '';
  if (value?.kind === 'INTEGER') {
    const numeric = Number(value.value);
    return Number.isSafeInteger(numeric) ? numeric : value.value;
  }
  return formValue(value);
}
