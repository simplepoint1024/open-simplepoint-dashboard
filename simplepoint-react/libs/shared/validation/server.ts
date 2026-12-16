import type {ErrorSchema} from '@rjsf/utils';
import type {TranslateFn} from '../i18n/translator';
import {validationMessage} from './messages.ts';

export type FieldViolation = {field: string; keyword: string; params: Record<string, unknown>; messageKey?: string};

const isRecord = (value: unknown): value is Record<string, unknown> =>
  typeof value === 'object' && value !== null && !Array.isArray(value);

const isProtectedNode = (node: Record<string, unknown>): boolean =>
  Boolean(node.readOnly || (node['x-field-access'] && node['x-field-access'] !== 'EDITABLE'));

/** Read only the bounded, explicitly typed validation contract; never display rejected values. */
export function serverViolations(data: unknown): FieldViolation[] | undefined {
  if (!isRecord(data) || data.code !== 'VALIDATION_FAILED') return undefined;
  const values = data.fieldErrors;
  if (!Array.isArray(values)) return [];
  const violations: FieldViolation[] = [];
  for (const value of values.slice(0, 100)) {
    if (!isRecord(value) || typeof value.field !== 'string' || value.field.length > 256) continue;
    if (typeof value.keyword !== 'string' || !/^[a-zA-Z]+$/.test(value.keyword)) continue;
    if (!isRecord(value.params)) continue;
    violations.push({
      field: value.field,
      keyword: value.keyword,
      params: Object.fromEntries(Object.entries(value.params).filter(([key, item]) =>
        ['limit', 'min', 'max', 'type', 'format', 'multipleOf'].includes(key)
        && ((typeof item === 'string' && item.length <= 100) || typeof item === 'number'))),
      messageKey: typeof value.messageKey === 'string' && /^[a-zA-Z][a-zA-Z0-9._-]{0,199}$/.test(value.messageKey)
        ? value.messageKey : undefined,
    });
  }
  return violations;
}

export function violationMessage(violation: FieldViolation, t: TranslateFn) {
  const fallback = validationMessage(violation.keyword, violation.params, t);
  return violation.messageKey ? t(violation.messageKey, fallback, violation.params) : fallback;
}

export function serverValidationMessage(data: unknown, t: TranslateFn): string | undefined {
  const violations = serverViolations(data);
  if (!violations) return undefined;
  const details = [...new Set(violations.map(violation => violationMessage(violation, t)))].slice(0, 3);
  return details.length ? details.join('；') : t('form.validation.failed', '请检查表单中的内容后重试');
}

/** Attach only to fields actually present and writable in this form; reject prototype/path injection. */
export function serverErrorSchema(violations: FieldViolation[] | undefined, schema: unknown, t: TranslateFn): ErrorSchema {
  const errors: ErrorSchema = {};
  const resolve = (value: unknown): Record<string, unknown> | undefined => {
    let current: unknown = value;
    const seen = new Set<string>();
    while (isRecord(current) && typeof current.$ref === 'string' && current.$ref.startsWith('#/') && !seen.has(current.$ref)) {
      seen.add(current.$ref);
      const referred = current.$ref.slice(2).split('/').reduce<unknown>((node, part) => {
        const key = part.replace(/~1/g, '/').replace(/~0/g, '~');
        return isRecord(node) ? node[key] : undefined;
      }, schema);
      if (!isRecord(referred)) return undefined;
      current = {...referred, ...Object.fromEntries(Object.entries(current).filter(([key]) => key !== '$ref'))};
    }
    return isRecord(current) ? current : undefined;
  };
  for (const violation of violations ?? []) {
    const parts = violation.field.replace(/\[(\d+)\]/g, '.$1').split('.');
    if (parts.some(part => !/^[a-zA-Z0-9_-]+$/.test(part) || ['__proto__', 'prototype', 'constructor'].includes(part))) continue;
    let current = resolve(schema);
    let valid = Boolean(current);
    for (const part of parts) {
      if (!current || isProtectedNode(current)) {valid = false; break;}
      const isArray = current.type === 'array' || (Array.isArray(current.type) && current.type.includes('array'));
      const properties = isRecord(current.properties) ? current.properties : undefined;
      current = resolve(isArray && /^\d+$/.test(part) ? current.items : properties?.[part]);
      if (!current || isProtectedNode(current)) {valid = false; break;}
    }
    if (!valid) continue;
    let target: ErrorSchema = errors;
    for (const part of parts) target = (target[part] ??= {});
    (target.__errors ??= []).push(violationMessage(violation, t));
  }
  return errors;
}
