import assert from 'node:assert/strict';
import test from 'node:test';
import {
  applyFieldAccessMode,
  availableFieldAccessModes,
  canvasNodeBadges,
  formulaStarterTemplates,
  hasActiveAdvancedSettings,
  hasSceneLabelOverride,
  isWidthPreset,
  resolveFieldAccessMode,
  summarizeFieldRules,
} from './propertyInspectorModel.ts';

const baseField = (overrides = {}) => ({
  fieldId: 'amount',
  storageCode: 'amount',
  label: '报销金额',
  storageLabel: '报销金额',
  type: 'DECIMAL',
  precision: 18,
  scale: 2,
  storageMode: 'STORED',
  storageRequired: false,
  submitRequired: false,
  choices: [],
  ...overrides,
});

const baseNode = (overrides = {}) => ({
  componentId: 'comp-amount',
  componentType: 'field.number',
  componentVersion: '1',
  fieldId: 'amount',
  columnSpan: 12,
  readOnly: false,
  properties: {},
  children: [],
  ...overrides,
});

const baseDocument = (overrides = {}) => ({
  contractVersion: '1',
  fields: [baseField()],
  indexes: [],
  scenes: [{sceneId: 'main', code: 'main', name: '主表单', type: 'MAIN', root: baseNode({componentId: 'root', componentType: 'layout.form', fieldId: undefined, children: [baseNode()]})}],
  rules: [],
  ...overrides,
});

test('width preset detection matches 24/12/8/6 only', () => {
  assert.equal(isWidthPreset(24), true);
  assert.equal(isWidthPreset(12), true);
  assert.equal(isWidthPreset(8), true);
  assert.equal(isWidthPreset(6), true);
  assert.equal(isWidthPreset(16), false);
  assert.equal(isWidthPreset(4), false);
});

test('unified field access mode resolves and round-trips losslessly while preserving create/edit access flags', () => {
  const policies = ['EDITABLE', 'CREATE_ONLY', 'UNTIL_SUBMITTED'];
  const node = baseNode();
  const field = baseField({access: {readOnly: false, create: 'WRITE', edit: 'HIDDEN'}});

  assert.equal(resolveFieldAccessMode(node, field), 'EDITABLE');

  applyFieldAccessMode(node, field, 'CREATE_ONLY', policies);
  assert.equal(field.writePolicy, 'CREATE_ONLY');
  assert.equal(node.readOnly, false);
  assert.equal(field.access?.edit, 'HIDDEN');
  assert.equal(resolveFieldAccessMode(node, field), 'CREATE_ONLY');

  applyFieldAccessMode(node, field, 'UNTIL_SUBMITTED', policies);
  assert.equal(field.writePolicy, 'UNTIL_SUBMITTED');
  assert.equal(resolveFieldAccessMode(node, field), 'UNTIL_SUBMITTED');

  applyFieldAccessMode(node, field, 'SYSTEM_LOCKED', policies);
  assert.equal(field.writePolicy, undefined);
  assert.equal(field.access?.readOnly, true);
  assert.equal(field.access?.edit, 'HIDDEN');
  assert.equal(resolveFieldAccessMode(node, field), 'SYSTEM_LOCKED');

  applyFieldAccessMode(node, field, 'UI_READ_ONLY', policies);
  assert.equal(node.readOnly, true);
  assert.equal(field.access?.readOnly, false);
  assert.equal(field.access?.edit, 'HIDDEN');
  assert.equal(resolveFieldAccessMode(node, field), 'UI_READ_ONLY');

  applyFieldAccessMode(node, field, 'EDITABLE', policies);
  assert.equal(node.readOnly, false);
  assert.equal(field.writePolicy, undefined);
  assert.equal(field.access?.edit, 'HIDDEN');
  assert.equal(resolveFieldAccessMode(node, field), 'EDITABLE');

  // When no create/edit overrides exist, turning off SYSTEM_LOCKED cleans up empty access object
  const plainField = baseField();
  applyFieldAccessMode(node, plainField, 'SYSTEM_LOCKED', policies);
  assert.equal(plainField.access?.readOnly, true);
  applyFieldAccessMode(node, plainField, 'EDITABLE', policies);
  assert.equal(plainField.access, undefined);
});

test('availableFieldAccessModes adapts to detail columns vs canvas controls and policy capabilities', () => {
  const stored = baseField();
  assert.deepEqual(
    availableFieldAccessModes(true, stored, ['EDITABLE', 'CREATE_ONLY', 'UNTIL_SUBMITTED']),
    ['EDITABLE', 'CREATE_ONLY', 'UNTIL_SUBMITTED', 'SYSTEM_LOCKED', 'UI_READ_ONLY'],
  );
  assert.deepEqual(
    availableFieldAccessModes(false, stored, ['EDITABLE', 'CREATE_ONLY']),
    ['EDITABLE', 'CREATE_ONLY', 'SYSTEM_LOCKED'],
  );
  assert.deepEqual(
    availableFieldAccessModes(true, baseField({storageMode: 'TRANSIENT'}), ['EDITABLE', 'CREATE_ONLY']),
    ['EDITABLE', 'UI_READ_ONLY'],
  );
});

test('scene label override and active advanced indicator detect non-default metadata accurately', () => {
  const field = baseField({type: 'STRING', length: 255, precision: null, scale: null});
  const node = baseNode({label: null});

  assert.equal(hasSceneLabelOverride(node, field), false);
  assert.equal(hasActiveAdvancedSettings(node, field), false);

  assert.equal(hasSceneLabelOverride({...node, label: '独立显示名'}, field), true);
  assert.equal(hasActiveAdvancedSettings({...node, description: '请按发票填写'}, field), true);
  assert.equal(hasActiveAdvancedSettings(node, {...field, storageRequired: true}), true);
  assert.equal(hasActiveAdvancedSettings(node, {...field, length: 64}), true);
  assert.equal(hasActiveAdvancedSettings(node, {...field, validation: {minLength: 2}}), true);
});

test('summarizeFieldRules and canvasNodeBadges surface formulas, relations, rules, dynamic defaults, and locks', () => {
  const doc = baseDocument({
    fields: [
      baseField({fieldId: 'amount', calculation: {languageVersion: '1', expression: '1+1'}, storageMode: 'COMPUTED'}),
      baseField({fieldId: 'vendor', type: 'UUID', storageMode: 'REFERENCE'}),
      baseField({fieldId: 'applicant', type: 'STRING', length: 120, precision: null, scale: null, dynamicDefault: 'CURRENT_USER', access: {readOnly: true, create: 'WRITE', edit: 'WRITE'}}),
    ],
    relations: [
      {
        contractVersion: '1',
        relationId: 'rel-vendor',
        cardinality: 'MANY_TO_ONE',
        sourceField: {fieldId: 'vendor'},
        target: {applicationId: 'app1', formId: 'vendors', accessResourceId: 'vendors-page'},
        referenceView: {labelFieldId: 'name', searchFieldIds: ['name'], displayFieldIds: [], allowDrillThrough: false},
        mappings: [{mappingId: 'm1', targetFieldId: 'taxNo', destinationFieldId: 'applicant', conversion: 'EXACT'}],
      },
    ],
    rules: [
      {
        ruleId: 'r1',
        targetComponentId: 'comp-vendor',
        effect: 'REQUIRE',
        condition: {operator: 'IS_NOT_EMPTY', fieldId: 'amount', values: [], children: []},
      },
    ],
  });

  const vendorRules = summarizeFieldRules(doc, 'comp-vendor', 'vendor');
  assert.equal(vendorRules.targeted.length, 1);
  assert.equal(vendorRules.referenced.length, 0);

  const amountRules = summarizeFieldRules(doc, 'comp-amount', 'amount');
  assert.equal(amountRules.targeted.length, 0);
  assert.equal(amountRules.referenced.length, 1);

  const formulaBadges = canvasNodeBadges(doc, baseNode({componentId: 'comp-amount', fieldId: 'amount'}));
  assert.deepEqual(formulaBadges.map(b => b.kind), ['formula', 'rules']);

  const relationBadges = canvasNodeBadges(doc, baseNode({componentId: 'comp-vendor', componentType: 'field.reference', fieldId: 'vendor'}));
  assert.deepEqual(relationBadges, [
    {kind: 'relation', configured: true, mappingsCount: 1},
    {kind: 'rules', count: 1},
  ]);

  const applicantBadges = canvasNodeBadges(doc, baseNode({componentId: 'comp-applicant', componentType: 'field.text', fieldId: 'applicant'}));
  assert.deepEqual(applicantBadges, [
    {kind: 'dynamic', dynamicDefault: 'CURRENT_USER'},
    {kind: 'lock', mode: 'SYSTEM_LOCKED'},
  ]);
});

test('formulaStarterTemplates generates validated SUM/COUNT/multiply/add templates for available catalog functions', () => {
  const fields = [
    {id: 'qty', label: '数量', type: 'INT32', group: ''},
    {id: 'price', label: '单价', type: 'DECIMAL', group: ''},
    {id: 'lines.amount', label: '行金额', type: 'DECIMAL', group: '报销明细'},
  ];
  const functions = [
    {name: 'SUM', category: 'AGGREGATE', resultType: 'DECIMAL', minArguments: 1, maxArguments: 1, parameters: ['DECIMAL']},
    {name: 'COUNT', category: 'AGGREGATE', resultType: 'INT64', minArguments: 1, maxArguments: 1, parameters: ['ANY']},
  ];
  const presets = formulaStarterTemplates(fields, functions, 'parent');
  assert.deepEqual(
    presets.map(p => p.expression),
    ['SUM([lines.amount])', 'COUNT([lines.amount])', '[qty] * [price]', '[qty] + [price]'],
  );

  // Without SUM/COUNT in catalog, only binary arithmetic templates remain
  const basicOnly = formulaStarterTemplates(fields, [], 'parent');
  assert.deepEqual(basicOnly.map(p => p.expression), ['[qty] * [price]', '[qty] + [price]']);
});
