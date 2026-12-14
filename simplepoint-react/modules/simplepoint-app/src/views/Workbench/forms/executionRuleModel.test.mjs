import assert from 'node:assert/strict';
import test from 'node:test';
import {
  executionPath,
  isRecordLifecycleBinding,
  numericFieldType,
  RECORD_LIFECYCLE_DEFINITION_ID,
  RECORD_LIFECYCLE_DEFINITION_VERSION,
} from './executionPlanModel.ts';
import {getDefaultFormState} from '@rjsf/utils';
import validator from '@rjsf/validator-ajv8';
import {buildRule, choice, executionFormDefaults, mappingSchema, receiptIdentityTarget, ruleInputs, updateRuleInputs} from './executionRuleModel.ts';

const target = {formId: 'handover', formVersion: 3};
const header = {targetPageId: 'handover-page', targetFormId: target.formId, targetFormVersion: 3,
  sourceRecordField: 'request', fields: {employee: 'employeeName'}};
const lines = {sourceDetailId: 'requested', targetDetailId: 'issued', sourceRowField: 'origin',
  detailFields: {item: 'asset'}};
const action = 'CREATE_RECEIPT';

test('single-action and plan editors can round-trip drafts with or without line mappings', () => {
  for (const receipt of [header, {...header, ...lines}]) {
    const spec = {action, condition: undefined, receipt};
    const inputs = ruleInputs(spec);
    assert.equal(inputs.copyDetails, Boolean(receipt.sourceDetailId));
    assert.deepEqual(buildRule(inputs, undefined, target), spec);
  }
});

test('changing mapping scope clears stale identities and incomplete detail mappings cannot be saved', () => {
  const inputs = ruleInputs({action, receipt: {...header, ...lines}});
  const headerOnly = updateRuleInputs(inputs, {...inputs, copyDetails: false});
  assert.deepEqual(buildRule(headerOnly, undefined, target).receipt, header);
  const otherDetail = updateRuleInputs(inputs, {...inputs, targetDetailId: 'other'});
  assert.throws(() => buildRule(otherDetail, undefined, target));
  assert.throws(() => buildRule({...inputs, detailFields: {}}, undefined, target));
  const otherPage = updateRuleInputs(inputs, {...inputs, targetPageId: 'other'});
  assert.equal(otherPage.copyDetails, false);
  assert.equal(otherPage.sourceRecordField, undefined);
  assert.deepEqual(otherPage.fields, {});
});

test('an optional field with one compatible destination can stay unmapped', () => {
  const field = id => ({id, label: id, writable: true, type: 'STRING'});
  const schema = mappingSchema('fields', [field('title')], [field('name')], undefined, f => f.label, 'Skip');
  assert.deepEqual(schema.properties.title.oneOf.map(option => option.const), ['', 'name']);
  const inputs = {...ruleInputs({action, receipt: header}), fields: {subject: '', employee: 'name'}};
  assert.deepEqual(buildRule(inputs, undefined, target).receipt.fields, {employee: 'name'});
  assert.throws(() => buildRule({...inputs, fields: {subject: 'name', employee: 'name'}}, undefined, target));
  assert.equal(buildRule(inputs, undefined, {...target, formVersion: 4}).receipt.targetFormVersion, 4);
});

test('changing execution action starts its own mappings and retains the shared condition', () => {
  const previous = {action: 'CREATE_RECEIPT', conditional: true, targetPageId: 'handover-page',
    sourceRecordField: 'request', fields: {employee: 'employeeName'}};
  const next = updateRuleInputs(previous, {...previous, action: 'REQUEST_EXTERNAL_RESULT'});
  assert.deepEqual(next, {action: 'REQUEST_EXTERNAL_RESULT', conditional: true});
  assert.throws(() => buildRule(next));
});

test('field mappings respect storage capacity and expose an obsolete destination for removal', () => {
  const field = (id, type, metadata) => ({id, label: id, type, writable: true, ...metadata});
  const fields = [field('amount', 'DECIMAL', {precision: 12, scale: 3}), field('memo', 'STRING', {length: 80})];
  const destinations = [
    field('fits', 'DECIMAL', {precision: 14, scale: 4}), field('shortInteger', 'DECIMAL', {precision: 12, scale: 4}),
    field('rounds', 'DECIMAL', {precision: 12, scale: 2}), field('shortText', 'STRING', {length: 60}),
  ];
  const schema = mappingSchema('Fields', fields, destinations, undefined, f => f.label, 'Skip', {memo: 'shortText'});
  assert.deepEqual(schema.properties.amount.oneOf.map(option => option.const), ['', 'fits']);
  assert.deepEqual(schema.properties.memo.oneOf.map(option => option.const), ['']);
});

test('downstream identity targets hold a full generated UUID and must be writable', () => {
  for (const length of [undefined, 36, 64]) assert.ok(receiptIdentityTarget({type: 'STRING', writable: true, length}));
  assert.ok(receiptIdentityTarget({type: 'UUID', writable: true}));
  assert.equal(receiptIdentityTarget({type: 'STRING', writable: true, length: 35}), false);
  assert.equal(receiptIdentityTarget({type: 'UUID', writable: false}), false);
});

test('workflow waits can only be resumed through the unconditional success path of an approval node', () => {
  const approval = {kind: 'APPROVAL_NODE', reference: 'manager'};
  const success = {kind: 'STEP_SUCCEEDED', reference: 'a'};
  const step = {key: 'a', trigger: approval, action: {action: 'REQUEST_EXTERNAL_RESULT'}};
  assert.deepEqual(executionPath(success, [step], 'b'), {root: approval, canResume: true});
  assert.equal(executionPath({...success, kind: 'STEP_FAILED'}, [step], 'b').canResume, false);
  assert.equal(executionPath(success, [{...step, writeback: {condition: {}}}], 'b').canResume, false);
  assert.equal(executionPath(success, [{...step, trigger: {kind: 'APPROVED'}}], 'b').canResume, false);
  assert.equal(executionPath(success, [{...step, trigger: {kind: 'STEP_SUCCEEDED', reference: 'b'}}], 'b'), undefined);
});

test('dynamic rule fields demand an explicit choice and a retired selection is invalid', () => {
  const schema = {type: 'object', properties: {source: choice('Value source', [
    {value: 'CONSTANT', label: 'Constant'}, {value: 'SNAPSHOT', label: 'Snapshot'},
  ])}, required: ['source']};
  assert.deepEqual(getDefaultFormState(validator, schema, {}, schema, false, executionFormDefaults), {});
  const retired = {...schema, properties: {source: choice('Source', [])}};
  assert.ok(validator.validateFormData({source: 'CONSTANT'}, retired).errors.length);
});

test('record lifecycle bindings and notification steps preserve path and numeric checks', () => {
  assert.equal(isRecordLifecycleBinding({
    formVersion: 2,
    definitionId: RECORD_LIFECYCLE_DEFINITION_ID,
    definitionVersion: RECORD_LIFECYCLE_DEFINITION_VERSION,
  }), true);
  assert.equal(isRecordLifecycleBinding({formVersion: 2, definitionId: 'wf-1', definitionVersion: 1}), false);
  assert.equal(numericFieldType('DECIMAL'), true);
  assert.equal(numericFieldType('INT32'), true);
  assert.equal(numericFieldType('STRING'), false);
  const created = {kind: 'RECORD_CREATED'};
  const notifyStep = {key: 'n1', trigger: created, notification: {condition: {}}};
  assert.deepEqual(
    executionPath({kind: 'STEP_SUCCEEDED', reference: 'n1'}, [notifyStep], 'n2'),
    {root: created, canResume: false},
  );
});

test('receipt mappings support matching references, optional sourceRecordField, and SUBMITTED targetState', () => {
  const refA = {id: 'projectId', label: '项目', type: 'UUID', writable: true, referenceTargetFormId: 'app:projects'};
  const refB = {id: 'supplierId', label: '供应商', type: 'UUID', writable: true, referenceTargetFormId: 'app:suppliers'};
  const schema = mappingSchema('Fields', [refA], [refA, refB], undefined, f => f.label, 'Skip');
  assert.deepEqual(schema.properties.projectId.oneOf.map(option => option.const), ['', 'projectId']);
  const built = buildRule({
    action: 'CREATE_RECEIPT',
    targetPageId: 'suppliers-page',
    targetState: 'SUBMITTED',
    fields: {supplierName: 'supplierName'},
    constants: {cooperationStatus: {kind: 'STRING', value: 'ACTIVE'}},
  }, undefined, target);
  assert.equal(built.receipt.sourceRecordField, undefined);
  assert.equal(built.receipt.targetState, 'SUBMITTED');
  assert.deepEqual(built.receipt.constants, {cooperationStatus: {kind: 'STRING', value: 'ACTIVE'}});
});

test('cross-application receipt preserves targetApplicationId and resets page when application changes', () => {
  const cross = buildRule({
    action: 'CREATE_RECEIPT',
    targetApplicationId: 'scm-app',
    targetPageId: 'stock-in-page',
    targetState: 'DRAFT',
    fields: {orderNo: 'orderNo'},
  }, undefined, target, 'proc-app');
  assert.equal(cross.receipt.targetApplicationId, 'scm-app');
  assert.equal(cross.receipt.targetPageId, 'stock-in-page');

  const same = buildRule({
    action: 'CREATE_RECEIPT',
    targetApplicationId: 'proc-app',
    targetPageId: 'stock-in-page',
    fields: {orderNo: 'orderNo'},
  }, undefined, target, 'proc-app');
  assert.equal(same.receipt.targetApplicationId, undefined);

  const switched = updateRuleInputs(
    {action: 'CREATE_RECEIPT', targetApplicationId: 'scm-app', targetPageId: 'stock-in-page', fields: {a: 'b'}},
    {action: 'CREATE_RECEIPT', targetApplicationId: 'fin-app', targetPageId: 'stock-in-page', fields: {a: 'b'}},
  );
  assert.equal(switched.targetApplicationId, 'fin-app');
  assert.equal(switched.targetPageId, undefined);
  assert.deepEqual(switched.fields, {});
});

test('attendance and contacts automation steps preserve wait-node condition fencing', () => {
  const approval = {kind: 'APPROVAL_NODE', reference: 'hr'};
  const attStep = {
    key: 'att1',
    label: '写入请假考勤',
    trigger: approval,
    attendance: {operation: 'UPSERT_ADJUSTMENT', adjustmentType: 'LEAVE', startDateFieldId: 'startDate'},
  };
  const conStep = {
    key: 'con1',
    label: '同步通讯录',
    trigger: {kind: 'STEP_SUCCEEDED', reference: 'att1'},
    contacts: {operation: 'UPSERT_PROFILE', userFieldId: 'employeeUserId', condition: {}},
  };
  assert.deepEqual(executionPath({kind: 'STEP_SUCCEEDED', reference: 'att1'}, [attStep, conStep], 'next'), {
    root: approval,
    canResume: true,
  });
  assert.equal(
    executionPath({kind: 'STEP_SUCCEEDED', reference: 'con1'}, [attStep, conStep], 'next').canResume,
    false,
  );
});
