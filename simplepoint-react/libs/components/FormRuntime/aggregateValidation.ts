import {compareDecimals, exactDecimal, type ExactDecimal} from '../../shared/utils/decimal.ts';
import type {ApplicationFormDocument, FormValidationConstraint} from './contracts.ts';

const pow = (scale: number) => BigInt(10) ** BigInt(scale);
function sum(values: unknown[]): ExactDecimal {
  return values.map(exactDecimal).reduce((a, b) => {
    const scale = Math.max(a.scale, b.scale);
    return {coefficient: a.coefficient * pow(scale - a.scale) + b.coefficient * pow(scale - b.scale), scale};
  }, {coefficient: BigInt(0), scale: 0});
}
function text(value: ExactDecimal): string {
  const sign = value.coefficient < BigInt(0) ? '-' : '';
  const digits = (value.coefficient < BigInt(0) ? -value.coefficient : value.coefficient).toString();
  if (value.scale <= 0) return sign + digits + '0'.repeat(-value.scale);
  const padded = digits.padStart(value.scale + 1, '0');
  return sign + padded.slice(0, -value.scale) + '.' + padded.slice(-value.scale);
}
const rows = (values: Record<string, unknown>, rule: FormValidationConstraint): Record<string, unknown>[] => {
  const items = values[rule.detailId!];
  if (!Array.isArray(items) || items.length > 40) throw Error('Invalid details');
  return items.map(item => item.values);
};

/** Derived display totals remain ordinary submitted values, rechecked exactly by the server. */
export function deriveFormTotals(document: ApplicationFormDocument, values: Record<string, unknown>) {
  const result = {...values};
  for (const rule of document.constraints ?? []) if (rule.kind === 'DETAIL_SUM'
    && !document.fields.some(field => field.fieldId === rule.fieldId && field.calculated)) {
    try {result[rule.fieldId!] = text(sum(rows(values, rule).map(row => row[rule.detailFieldId!])));}
    catch {result[rule.fieldId!] = undefined;}
  }
  return result;
}

export function aggregateIssues(document: ApplicationFormDocument, values: Record<string, unknown>) {
  return (document.constraints ?? []).filter(rule => {
    // The server checks final computed values atomically; stale browser outputs cannot reject an input write.
    const computed = (id?: string | null) => document.fields.some(field => field.fieldId === id && field.calculated);
    if (computed(rule.fieldId) || computed(rule.otherFieldId) || document.details?.some(detail => detail.detailId === rule.detailId
      && detail.fields.some(field => field.fieldId === rule.detailFieldId && field.calculated))) return false;
    const range = (value: unknown) => {
      const n = exactDecimal(value);
      return (rule.minimum == null || compareDecimals(n, exactDecimal(rule.minimum)) >= 0)
        && (rule.maximum == null || compareDecimals(n, exactDecimal(rule.maximum)) <= 0);
    };
    try {
      switch (rule.kind) {
        case 'RANGE': return !range(values[rule.fieldId!]);
        case 'AFTER': {
          const a = values[rule.fieldId!], b = values[rule.otherFieldId!];
          if (typeof a !== 'string' || typeof b !== 'string' || !a || !b) return true;
          const type = document.fields.find(field => field.fieldId === rule.fieldId)?.type;
          return type === 'DATETIME' ? !(Date.parse(a) > Date.parse(b)) : !(a > b);
        }
        case 'COMPARE': {
          const a = values[rule.fieldId!], b = values[rule.otherFieldId!];
          if (a == null || a === '' || b == null || b === '') return false;
          const type = document.fields.find(field => field.fieldId === rule.fieldId)?.type;
          if (type === 'UUID' || type === 'STRING') {
            if (typeof a !== 'string' || typeof b !== 'string') return true;
            const left = type === 'UUID' ? a.toLowerCase() : a;
            const right = type === 'UUID' ? b.toLowerCase() : b;
            if (rule.operator === 'EQ') return left !== right;
            if (rule.operator === 'NE') return left === right;
            return false;
          }
          let cmp: number;
          if (type === 'DATE' || type === 'TIME' || type === 'DATETIME') {
            if (typeof a !== 'string' || typeof b !== 'string') return true;
            if (type === 'DATETIME') {
              const pa = Date.parse(a), pb = Date.parse(b);
              if (Number.isNaN(pa) || Number.isNaN(pb)) return true;
              cmp = pa === pb ? 0 : pa > pb ? 1 : -1;
            } else {
              cmp = a === b ? 0 : a > b ? 1 : -1;
            }
          } else {
            cmp = compareDecimals(exactDecimal(a), exactDecimal(b));
          }
          switch (rule.operator) {
            case 'LT': return !(cmp < 0);
            case 'LE': return !(cmp <= 0);
            case 'GT': return !(cmp > 0);
            case 'GE': return !(cmp >= 0);
            case 'EQ': return !(cmp === 0);
            case 'NE': return !(cmp !== 0);
            default: return false;
          }
        }
        case 'NO_OVERLAP':
        case 'RELATION_LIMIT':
        case 'RELATION_MATCH':
          return false;
        case 'DETAIL_COUNT': return !range(rows(values, rule).length);
        case 'DETAIL_RANGE': return !rows(values, rule).every(row => range(row[rule.detailFieldId!]));
        case 'DETAIL_SUM': return compareDecimals(exactDecimal(values[rule.fieldId!]),
          sum(rows(values, rule).map(row => row[rule.detailFieldId!]))) !== 0;
      }
    } catch {return true;}
  }).map(rule => ({fieldId: rule.fieldId ?? rule.detailId!, message: rule.message}));
}
