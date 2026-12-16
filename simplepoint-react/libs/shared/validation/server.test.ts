import {describe, expect, it} from 'vitest';
import {createTranslator} from '../i18n/translator.ts';
import {
  serverErrorSchema,
  serverValidationMessage,
  serverViolations,
  violationMessage,
} from './server.ts';

describe('server validation envelope mapping', () => {
  describe('serverViolations', () => {
    it('returns undefined for non-validation envelopes and empty array for non-array fieldErrors', () => {
      expect(serverViolations(null)).toBeUndefined();
      expect(serverViolations('error')).toBeUndefined();
      expect(serverViolations([])).toBeUndefined();
      expect(serverViolations({code: 'INTERNAL_ERROR'})).toBeUndefined();
      expect(serverViolations({code: 'VALIDATION_FAILED', fieldErrors: 'bad'})).toEqual([]);
      expect(serverViolations({code: 'VALIDATION_FAILED'})).toEqual([]);
    });

    it('filters invalid items, strips disallowed or oversized params, validates messageKeys, and caps at 100 entries', () => {
      const manyErrors = Array.from({length: 120}, (_, index) => ({
        field: `field_${index}`,
        keyword: 'required',
        params: {},
      }));
      expect(serverViolations({code: 'VALIDATION_FAILED', fieldErrors: manyErrors})).toHaveLength(100);

      const parsed = serverViolations({
        code: 'VALIDATION_FAILED',
        fieldErrors: [
          null,
          'not-object',
          {field: 123, keyword: 'required', params: {}},
          {field: 'x'.repeat(257), keyword: 'required', params: {}},
          {field: 'badKeyword', keyword: 'not-alpha', params: {}},
          {field: 'noParams', keyword: 'required', params: null},
          {
            field: 'amount',
            keyword: 'minimum',
            params: {
              limit: 10,
              min: 1,
              max: 100,
              type: 'number',
              format: 'decimal',
              multipleOf: 0.5,
              rejectedValue: 'secret-user-input',
              tooLong: 'a'.repeat(101),
              limitTooLong: 'b'.repeat(101),
              flag: true,
            },
            messageKey: 'form.custom.amount',
          },
          {
            field: 'title',
            keyword: 'minLength',
            params: {limit: '3', format: 'x'.repeat(101)},
            messageKey: '123-invalid',
          },
        ],
      });

      expect(parsed).toEqual([
        {
          field: 'amount',
          keyword: 'minimum',
          params: {limit: 10, min: 1, max: 100, type: 'number', format: 'decimal', multipleOf: 0.5},
          messageKey: 'form.custom.amount',
        },
        {
          field: 'title',
          keyword: 'minLength',
          params: {limit: '3'},
          messageKey: undefined,
        },
      ]);
      expect(JSON.stringify(parsed)).not.toContain('secret-user-input');
    });
  });

  describe('violationMessage and serverValidationMessage', () => {
    it('formats individual violations, deduplicates summary details up to 3 items, and falls back when empty', () => {
      const t = createTranslator({
        'form.custom.name': 'Please enter a name',
        'form.validation.failed': 'Please review the form',
      });

      expect(violationMessage({field: 'name', keyword: 'required', params: {}}, t)).toBe('请填写此项');
      expect(
        violationMessage({field: 'name', keyword: 'required', params: {}, messageKey: 'form.custom.name'}, t),
      ).toBe('Please enter a name');

      expect(serverValidationMessage({code: 'OTHER'}, t)).toBeUndefined();
      expect(serverValidationMessage({code: 'VALIDATION_FAILED', fieldErrors: []}, t)).toBe('Please review the form');

      const summary = serverValidationMessage(
        {
          code: 'VALIDATION_FAILED',
          fieldErrors: [
            {field: 'a', keyword: 'required', params: {}, messageKey: 'form.custom.name'},
            {field: 'b', keyword: 'required', params: {}, messageKey: 'form.custom.name'}, // duplicate removed
            {field: 'c', keyword: 'minLength', params: {limit: 4}},
            {field: 'd', keyword: 'maxLength', params: {limit: 10}},
            {field: 'e', keyword: 'pattern', params: {}}, // 4th distinct dropped by slice(0, 3)
          ],
        },
        t,
      );
      expect(summary).toBe('Please enter a name；至少填写 4 个字符；最多填写 10 个字符');
    });
  });

  describe('serverErrorSchema', () => {
    it('attaches errors only to existing editable fields, supports arrays/$ref/escaping, and blocks prototype pollution', () => {
      const t = createTranslator({'form.custom.name': 'Please enter a name'});
      const schema = {
        definitions: {
          'row/item~v1': {
            properties: {
              code: {type: 'string', 'x-field-access': 'EDITABLE'},
              secret: {type: 'string', readOnly: true},
            },
          },
          dangling: {$ref: '#/definitions/missing/deep'},
        },
        properties: {
          name: {type: 'string'},
          protected: {type: 'string', readOnly: true},
          masked: {$ref: '#/definitions/row~1item~0v1', 'x-field-access': 'MASKED'},
          rows: {
            type: ['array', 'null'],
            items: {$ref: '#/definitions/row~1item~0v1'},
          },
          simpleList: {
            type: 'array',
            items: {type: 'string'},
          },
          danglingField: {$ref: '#/definitions/dangling'},
        },
      };

      const violations = [
        {field: 'name', keyword: 'required', params: {}, messageKey: 'form.custom.name'},
        {field: 'name', keyword: 'minLength', params: {limit: 2}},
        {field: 'rows[0].code', keyword: 'pattern', params: {}},
        {field: 'rows[0].secret', keyword: 'pattern', params: {}},
        {field: 'simpleList.1', keyword: 'minLength', params: {limit: 3}},
        {field: 'protected', keyword: 'pattern', params: {}},
        {field: 'masked.code', keyword: 'required', params: {}},
        {field: 'danglingField.code', keyword: 'required', params: {}},
        {field: 'invisible', keyword: 'required', params: {}},
        {field: '__proto__.polluted', keyword: 'required', params: {}},
        {field: 'constructor.prototype', keyword: 'required', params: {}},
        {field: 'bad$path', keyword: 'required', params: {}},
      ];

      expect(serverErrorSchema(violations, schema, t)).toEqual({
        name: {__errors: ['Please enter a name', '至少填写 2 个字符']},
        rows: {0: {code: {__errors: ['格式不符合要求，请参考字段说明']}}},
        simpleList: {1: {__errors: ['至少填写 3 个字符']}},
      });
      expect(({} as Record<string, unknown>).polluted).toBeUndefined();
    });

    it('returns empty error schema when violations are undefined or root schema is protected/non-record', () => {
      const t = createTranslator({});
      expect(serverErrorSchema(undefined, {properties: {a: {}}}, t)).toEqual({});
      expect(serverErrorSchema([{field: 'a', keyword: 'required', params: {}}], null, t)).toEqual({});
      expect(
        serverErrorSchema(
          [{field: 'a', keyword: 'required', params: {}}],
          {readOnly: true, properties: {a: {}}},
          t,
        ),
      ).toEqual({});
    });
  });
});
