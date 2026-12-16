import assert from 'node:assert/strict';
import {test} from 'node:test';
import {localizeValidationErrors, validationMessage} from './messages.ts';
import {createTranslator} from '../i18n/translator.ts';

test('validationMessage covers keyword and format branches with parameter interpolation', () => {
  const t = createTranslator({});
  assert.equal(validationMessage('required', {}, t), '请填写此项');
  assert.equal(validationMessage('minLength', {limit: 5}, t), '至少填写 5 个字符');
  assert.equal(validationMessage('type', {type: 'integer'}, t), '请填写整数');
  assert.equal(validationMessage('type', {type: 'number'}, t), '请填写有效的数值');
  assert.equal(validationMessage('type', {type: 'string'}, t), '请填写符合字段类型的内容');
  assert.equal(validationMessage('format', {format: 'email'}, t), '请填写有效的邮箱地址');
  assert.equal(validationMessage('format', {format: 'date-time'}, t), '请填写有效的日期和时间');
  assert.equal(validationMessage('format', {format: 'unknown'}, t), '请填写符合格式要求的内容');
  assert.equal(validationMessage('unknownKeyword', {}, t), '填写内容不符合要求，请检查后重试');
});

test('localizeValidationErrors filters protected/readOnly fields, resolves $ref cycles, and applies custom messages', () => {
  const t = createTranslator({
    'custom.code.pattern': 'Code must match prefix',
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
    },
    properties: {
      code: {
        type: 'string',
        'x-validation-text': {pattern: 'Fallback custom pattern text'},
        'x-validation-messages': {pattern: 'custom.code.pattern'},
      },
      'a/b~c': {
        type: 'string',
        'x-validation-text': {minLength: 'Custom escaped property text'},
      },
      locked: {type: 'string', readOnly: true},
      maskedParent: {$ref: '#/definitions/protectedNode'},
      cyclicNode: {$ref: '#/definitions/cyclic'},
    },
  };

  const errors = [
    {
      name: 'pattern',
      property: '.code',
      schemaPath: '#/properties/code/pattern',
      params: {},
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
      name: 'required',
      property: '.locked',
      schemaPath: '#/required',
      params: {missingProperty: 'locked'},
      stack: '',
    },
    {
      name: 'required',
      property: '.maskedParent.secret',
      schemaPath: '#/properties/maskedParent/properties/secret/required',
      params: {},
      stack: '',
    },
    {
      name: 'minLength',
      property: '.cyclicNode.leaf',
      schemaPath: '#/properties/cyclicNode/properties/leaf/minLength',
      params: {limit: 2},
      stack: '',
    },
  ];

  const localized = localizeValidationErrors(errors, t, schema);
  assert.equal(localized.length, 3);
  assert.equal(localized[0].message, 'Code must match prefix');
  assert.equal(localized[0].stack, 'Document Code：Code must match prefix');
  assert.equal(localized[1].message, 'Custom escaped property text');
  assert.equal(localized[1].stack, 'Escaped：Custom escaped property text');
  assert.equal(localized[2].message, '至少填写 2 个字符');
});
