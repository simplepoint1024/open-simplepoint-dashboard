import type {RJSFValidationError} from '@rjsf/utils';
import {describe, expect, it} from 'vitest';
import {createTranslator} from '../i18n/translator.ts';
import {localizeValidationErrors, validationMessage} from './messages.ts';

describe('validation messages and localizeValidationErrors', () => {
  describe('validationMessage', () => {
    it('covers every JSON schema keyword, type, and format branch with default Chinese copy and parameter interpolation', () => {
      const t = createTranslator({});

      expect(validationMessage('required', {}, t)).toBe('请填写此项');
      expect(validationMessage('minLength', {limit: 5}, t)).toBe('至少填写 5 个字符');
      expect(validationMessage('maxLength', {limit: 20}, t)).toBe('最多填写 20 个字符');
      expect(validationMessage('minimum', {limit: 0}, t)).toBe('数值不能小于 0');
      expect(validationMessage('maximum', {limit: 100}, t)).toBe('数值不能大于 100');
      expect(validationMessage('exclusiveMinimum', {limit: 1}, t)).toBe('数值必须大于 1');
      expect(validationMessage('exclusiveMaximum', {limit: 99}, t)).toBe('数值必须小于 99');
      expect(validationMessage('multipleOf', {multipleOf: 5}, t)).toBe('数值必须是 5 的整数倍');
      expect(validationMessage('minItems', {limit: 2}, t)).toBe('至少选择或添加 2 项');
      expect(validationMessage('maxItems', {limit: 10}, t)).toBe('最多选择或添加 10 项');
      expect(validationMessage('uniqueItems', {}, t)).toBe('不能包含重复项');
      expect(validationMessage('minProperties', {limit: 1}, t)).toBe('至少填写 1 个字段');
      expect(validationMessage('maxProperties', {limit: 8}, t)).toBe('最多填写 8 个字段');
      expect(validationMessage('pattern', {}, t)).toBe('格式不符合要求，请参考字段说明');
      expect(validationMessage('size', {min: 2, max: 6}, t)).toBe('长度或数量应在 2 到 6 之间');
      expect(validationMessage('enum', {}, t)).toBe('请选择有效的选项');
      expect(validationMessage('const', {}, t)).toBe('请选择有效的选项');

      expect(validationMessage('type', {type: 'integer'}, t)).toBe('请填写整数');
      expect(validationMessage('type', {type: 'number'}, t)).toBe('请填写有效的数值');
      expect(validationMessage('type', {type: 'string'}, t)).toBe('请填写符合字段类型的内容');

      expect(validationMessage('format', {format: 'email'}, t)).toBe('请填写有效的邮箱地址');
      expect(validationMessage('format', {format: 'idn-email'}, t)).toBe('请填写有效的邮箱地址');
      expect(validationMessage('format', {format: 'uri'}, t)).toBe('请填写有效的完整网址');
      expect(validationMessage('format', {format: 'url'}, t)).toBe('请填写有效的完整网址');
      expect(validationMessage('format', {format: 'date'}, t)).toBe('请填写有效的日期');
      expect(validationMessage('format', {format: 'date-time'}, t)).toBe('请填写有效的日期和时间');
      expect(validationMessage('format', {format: 'time'}, t)).toBe('请填写有效的时间');
      expect(validationMessage('format', {format: 'ipv4'}, t)).toBe('请填写符合格式要求的内容');

      expect(validationMessage('customUnknown', {}, t)).toBe('填写内容不符合要求，请检查后重试');
    });

    it('uses provided translator messages when available', () => {
      const t = createTranslator({
        'form.validation.minLength': 'At least {limit} characters',
        'form.validation.email': 'Invalid email',
      });
      expect(validationMessage('minLength', {limit: 3}, t)).toBe('At least 3 characters');
      expect(validationMessage('format', {format: 'email'}, t)).toBe('Invalid email');
    });
  });

  describe('localizeValidationErrors', () => {
    it('filters protected/readOnly fields across properties, $ref chains, arrays, and ancestors while applying custom messages', () => {
      const t = createTranslator({
        'custom.code.pattern': 'Code must match prefix ({limit})',
        'field.code.title': 'Document Code',
      });

      const schema = {
        definitions: {
          protectedNode: {
            type: 'object',
            'x-field-access': 'MASKED',
            properties: {secret: {type: 'string'}},
          },
          cyclic: {
            $ref: '#/definitions/cyclic',
            properties: {leaf: {type: 'string'}},
          },
          danglingRef: {
            $ref: '#/definitions/nonexistent',
          },
        },
        properties: {
          code: {
            type: 'string',
            'x-field-access': 'EDITABLE',
            'x-validation-text': {pattern: 'Fallback custom pattern text'},
            'x-validation-messages': {pattern: 'custom.code.pattern'},
          },
          'a/b~c': {
            type: 'string',
            'x-validation-text': {minLength: 'Custom escaped property text'},
          },
          longCustomText: {
            type: 'string',
            'x-validation-text': {pattern: 'x'.repeat(501)},
            'x-validation-messages': {pattern: '123-invalid-key'},
          },
          locked: {type: 'string', readOnly: true},
          maskedParent: {$ref: '#/definitions/protectedNode'},
          cyclicNode: {$ref: '#/definitions/cyclic'},
          dangling: {$ref: '#/definitions/danglingRef'},
          rows: {
            type: 'array',
            items: {
              type: 'object',
              properties: {
                readonlyCol: {type: 'string', readOnly: true},
                editableCol: {type: 'string'},
              },
            },
          },
          hiddenBranch: {
            anyOf: [
              {type: 'string', readOnly: true},
              {type: 'number'},
            ],
          },
        },
      };

      const errors: RJSFValidationError[] = [
        {
          name: 'pattern',
          property: '.code',
          schemaPath: '#/properties/code/pattern',
          params: {limit: 6},
          title: 'i18n:field.code.title',
          stack: '',
        },
        {
          name: 'minLength',
          property: '.a/b~c',
          schemaPath: '#/properties/a~1b~0c/minLength',
          params: {limit: 3},
          title: 'Escaped',
          stack: '',
        },
        {
          // Overlong x-validation-text (>500) and invalid message key are ignored, falling back to default message
          name: 'pattern',
          property: '.longCustomText',
          schemaPath: '#/properties/longCustomText/pattern',
          params: {},
          stack: '',
        },
        {
          // Protected via required missingProperty on root schema
          name: 'required',
          property: '.locked',
          schemaPath: '#/required',
          params: {missingProperty: 'locked'},
          stack: '',
        },
        {
          // Protected via $ref ancestor
          name: 'required',
          property: '.maskedParent.secret',
          schemaPath: '#/properties/maskedParent/properties/secret/required',
          params: {},
          stack: '',
        },
        {
          // Cyclic $ref terminates cleanly and preserves editable error
          name: 'minLength',
          property: '.cyclicNode.leaf',
          schemaPath: '#/properties/cyclicNode/properties/leaf/minLength',
          params: {limit: 2},
          stack: '',
        },
        {
          // Dangling $ref breaks cleanly
          name: 'minLength',
          property: '.dangling.sub',
          schemaPath: '#/properties/dangling/minLength',
          params: {limit: 2},
          stack: '',
        },
        {
          // Array item protected property filtered out via numeric index traversal
          name: 'minLength',
          property: '.rows.0.readonlyCol',
          schemaPath: '#/properties/rows/items/properties/readonlyCol/minLength',
          params: {limit: 2},
          stack: '',
        },
        {
          // Array item editable property kept
          name: 'minLength',
          property: '.rows.0.editableCol',
          schemaPath: '#/properties/rows/items/properties/editableCol/minLength',
          params: {limit: 2},
          stack: '',
        },
        {
          // Protected via array index inside schemaPath (anyOf/0)
          name: 'minLength',
          property: '.hiddenBranch',
          schemaPath: '#/properties/hiddenBranch/anyOf/0/minLength',
          params: {limit: 2},
          stack: '',
        },
      ];

      const localized = localizeValidationErrors(errors, t, schema);
      expect(localized.map(err => err.property)).toEqual([
        '.code',
        '.a/b~c',
        '.longCustomText',
        '.cyclicNode.leaf',
        '.dangling.sub',
        '.rows.0.editableCol',
      ]);
      expect(localized[0].message).toBe('Code must match prefix (6)');
      expect(localized[0].stack).toBe('Document Code：Code must match prefix (6)');
      expect(localized[1].message).toBe('Custom escaped property text');
      expect(localized[1].stack).toBe('Escaped：Custom escaped property text');
      expect(localized[2].message).toBe('格式不符合要求，请参考字段说明');
      expect(localized[2].stack).toBe('格式不符合要求，请参考字段说明');
      expect(localized[3].message).toBe('至少填写 2 个字符');
    });

    it('handles missing schema, external schemaPath pointers, root protected schemas, and missing error metadata', () => {
      const t = createTranslator({});

      // Root schema itself readOnly filters errors immediately
      expect(
        localizeValidationErrors(
          [{name: 'required', property: '.a', schemaPath: '#/required', params: {}, stack: ''}],
          t,
          {readOnly: true, properties: {a: {type: 'string'}}},
        ),
      ).toEqual([]);

      // Protected required missingProperty detected via errorDefinition even if property path omitted
      expect(
        localizeValidationErrors(
          [{name: 'required', schemaPath: '#/required', params: {missingProperty: 'secret'}, stack: ''}],
          t,
          {properties: {secret: {'x-field-access': 'HIDDEN'}}},
        ),
      ).toEqual([]);

      // Missing schema, non-local schemaPath, omitted schemaPath, missing error.name, and non-record params
      const result = localizeValidationErrors(
        [
          {
            schemaPath: 'http://external.example/schema#/properties/a',
            params: null as unknown as Record<string, unknown>,
            stack: '',
          },
          {
            name: 'required',
            property: '.a.b',
            schemaPath: '#/required',
            params: {},
            stack: '',
          },
          {
            name: 'required',
            property: '.missing',
            params: {missingProperty: 'missing'},
            stack: '',
          },
        ],
        t,
        undefined,
      );
      expect(result).toHaveLength(3);
      expect(result[0].message).toBe('填写内容不符合要求，请检查后重试');
      expect(result[1].message).toBe('请填写此项');
      expect(result[2].message).toBe('请填写此项');

      // Required error on schema without properties or unknown missingProperty resolves safely
      const partialSchemaResult = localizeValidationErrors(
        [
          {name: 'required', schemaPath: '#/required', params: {}, stack: ''},
          {name: 'required', schemaPath: '#/required', params: {missingProperty: 'unknownProp'}, stack: ''},
        ],
        t,
        {type: 'object'},
      );
      expect(partialSchemaResult).toHaveLength(2);
      expect(partialSchemaResult[0].message).toBe('请填写此项');
      expect(partialSchemaResult[1].message).toBe('请填写此项');
    });
  });
});
