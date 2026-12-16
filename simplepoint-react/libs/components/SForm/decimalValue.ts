import {exactDecimal, compareDecimals} from '@simplepoint/shared/utils/decimal.ts';
import {hasOwn} from '@simplepoint/shared/utils/hasOwn.ts';

type DecimalRule = {precision?: number; scale?: number; minimum?: string; maximum?: string; exclusiveMinimum?: boolean; exclusiveMaximum?: boolean};
export type DecimalIssue = 'format' | 'scale' | 'minimum' | 'maximum';
type SchemaRecord = Record<string, unknown>;
type ErrorTree = {addError?: (message: string) => void; [key: string]: unknown};

const zero = BigInt(0), ten = BigInt(10);
const isRecord = (value: unknown): value is SchemaRecord => !!value && typeof value === 'object' && !Array.isArray(value);

export function decimalIssue(value: unknown, rule: DecimalRule): DecimalIssue | undefined {
  if (value == null) return undefined;
  if (typeof value !== 'string') return 'format';
  try {
    const decimal = exactDecimal(value);
    // Match server UNNECESSARY rounding: harmless trailing zeroes never change the value.
    let coefficient = decimal.coefficient, scale = decimal.scale;
    if (coefficient === zero) scale = 0;
    else while (scale > (rule.scale ?? scale) && coefficient % ten === zero) {coefficient /= ten; scale--;}
    if (Number.isSafeInteger(rule.scale) && coefficient !== zero && scale > rule.scale!) return 'scale';
    if (rule.minimum !== undefined) {
      const result = compareDecimals(decimal, exactDecimal(rule.minimum));
      if (result < 0 || result === 0 && rule.exclusiveMinimum) return 'minimum';
    }
    if (rule.maximum !== undefined) {
      const result = compareDecimals(decimal, exactDecimal(rule.maximum));
      if (result > 0 || result === 0 && rule.exclusiveMaximum) return 'maximum';
    }
  } catch {return 'format';}
}

/** Extend the existing engine's custom validation; readonly/masked values remain server-owned. */
export function validateDecimalFields(schema: unknown, value: unknown, errors: unknown,
  message: (issue: DecimalIssue, rule: DecimalRule) => string, root: unknown = schema, references = new Set<object>()) {
  if (!isRecord(schema) || !errors || typeof errors !== 'object' || value == null) return;
  if (schema.readOnly === true || schema['x-field-access'] != null && schema['x-field-access'] !== 'EDITABLE') return;
  if (typeof schema.$ref === 'string' && schema.$ref.startsWith('#/')) {
    const resolved = schema.$ref.slice(2).split('/').reduce<unknown>(
      (node, part) => (isRecord(node) ? node[part.replace(/~1/g, '/').replace(/~0/g, '~')] : undefined),
      root,
    );
    if (isRecord(resolved) && resolved !== schema && !references.has(resolved)) {
      const branch = new Set(references); branch.add(schema); branch.add(resolved);
      validateDecimalFields(resolved, value, errors, message, root, branch);
    }
  }
  const errorNode = errors as ErrorTree;
  const rule = schema['x-decimal'];
  if (isRecord(rule)) {
    const issue = decimalIssue(value, rule as DecimalRule);
    if (issue) errorNode.addError?.(message(issue, rule as DecimalRule));
  }
  if (isRecord(schema.properties) && isRecord(value)) {
    for (const [field, child] of Object.entries(schema.properties)) {
      if (hasOwn(value, field)) {
        validateDecimalFields(child, value[field], errorNode[field], message, root);
      }
    }
  }
  if (Array.isArray(value) && isRecord(schema.items)) {
    value.forEach((item, index) => validateDecimalFields(schema.items, item, errorNode[String(index)], message, root));
  }
}
