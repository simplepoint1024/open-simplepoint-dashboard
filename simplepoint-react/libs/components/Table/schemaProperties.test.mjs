import assert from 'node:assert/strict';
import test from 'node:test';
import {
  extractSchemaProperties,
  inferColumnFilterKind,
  normalizeTreeRows,
  resolveDictionaryCode,
  resolveDictionaryOptions,
  resolveOptionLabel,
  schemaScalarType,
  toNumberWidth,
} from './schemaProperties.ts';

test('schemaScalarType extracts primary scalar type from string and nullable union arrays', () => {
  assert.equal(schemaScalarType({type: 'integer'}), 'integer');
  assert.equal(schemaScalarType({type: ['null', 'number']}), 'number');
  assert.equal(schemaScalarType({type: ['null']}), undefined);
  assert.equal(schemaScalarType(undefined), undefined);
});

test('resolveOptionLabel and resolveDictionaryOptions resolve scalar and array item oneOf/anyOf entries', () => {
  const statusDef = {
    type: 'string',
    oneOf: [
      {const: 'ACTIVE', title: 'i18n:status.active'},
      {const: 'DISABLED', label: 'Disabled'},
    ],
  };
  const labeler = raw => (typeof raw === 'string' && raw.startsWith('i18n:') ? `T(${raw.slice(5)})` : String(raw ?? ''));

  assert.equal(resolveOptionLabel(statusDef, 'ACTIVE', labeler), 'T(status.active)');
  assert.equal(resolveOptionLabel(statusDef, 'DISABLED', labeler), 'Disabled');
  assert.equal(resolveOptionLabel(statusDef, 'UNKNOWN', labeler), undefined);

  const arrayDef = {
    type: 'array',
    items: {
      type: 'string',
      anyOf: [{value: 'a', title: 'Alpha'}, {const: 'b', title: 'Beta'}],
    },
  };
  assert.equal(resolveOptionLabel(arrayDef, 'a'), 'Alpha');
  assert.deepEqual(resolveDictionaryOptions(arrayDef), [
    {value: 'a', label: 'Alpha'},
    {value: 'b', label: 'Beta'},
  ]);
});

test('resolveDictionaryCode checks x-dictionary-code and x-ui aliases while rejecting blanks', () => {
  assert.equal(resolveDictionaryCode({'x-dictionary-code': ' user_type '}), 'user_type');
  assert.equal(resolveDictionaryCode({'x-ui': {dictCode: 'status_code'}}), 'status_code');
  assert.equal(resolveDictionaryCode({'x-ui': {'dict-code': 'legacy_code'}}), 'legacy_code');
  assert.equal(resolveDictionaryCode({'x-dictionary-code': '   '}), undefined);
});

test('inferColumnFilterKind maps decimals, primitives, dates, and nullable arrays consistently', () => {
  assert.equal(inferColumnFilterKind({type: 'string', 'x-decimal': {scale: 2}}), 'number');
  assert.equal(inferColumnFilterKind({type: 'string'}, 'BigDecimal'), 'number');
  assert.equal(inferColumnFilterKind({type: ['integer', 'null']}), 'integer');
  assert.equal(inferColumnFilterKind({type: ['boolean', 'null']}), 'boolean');
  assert.equal(inferColumnFilterKind({type: 'string', format: 'date-time'}), 'date');
  assert.equal(inferColumnFilterKind({type: 'string', format: 'date'}), 'date');
  assert.equal(inferColumnFilterKind({type: 'string'}), 'string');
  assert.equal(inferColumnFilterKind({}), 'unknown');
});

test('extractSchemaProperties handles JSON Schema objects and legacy array definitions', () => {
  const fromSchema = extractSchemaProperties({
    type: 'object',
    properties: {name: {type: 'string', title: 'Name'}},
  });
  assert.deepEqual(Object.keys(fromSchema), ['name']);

  const fromArray = extractSchemaProperties([
    {name: 'code', title: 'Code'},
    {key: 'status', title: 'Status'},
    {id: 'id', title: 'ID'},
    null,
  ]);
  assert.deepEqual(Object.keys(fromArray), ['code', 'status', 'id']);
  assert.deepEqual(extractSchemaProperties(null), {});
});

test('normalizeTreeRows strips empty children arrays while preserving unchanged references', () => {
  const flat = [{id: '1'}, {id: '2'}];
  assert.equal(normalizeTreeRows(flat), flat, 'unchanged rows keep referential identity');

  const nested = [
    {id: '1', children: []},
    {id: '2', children: [{id: '2-1', children: []}]},
  ];
  const normalized = normalizeTreeRows(nested);
  assert.equal('children' in normalized[0], false);
  assert.equal(normalized[1].children?.length, 1);
  assert.equal('children' in normalized[1].children[0], false);
});

test('toNumberWidth parses finite numbers and pixel strings only', () => {
  assert.equal(toNumberWidth(160), 160);
  assert.equal(toNumberWidth('240px'), 240);
  assert.equal(toNumberWidth(' 120.5px '), 120.5);
  assert.equal(toNumberWidth('50%'), undefined);
  assert.equal(toNumberWidth(Number.NaN), undefined);
  assert.equal(toNumberWidth(undefined), undefined);
});
