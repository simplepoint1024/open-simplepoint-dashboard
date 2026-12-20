/**
 * Idempotent Finance + Invoice Full Closure Upgrade Script (SimplePoint 示例组织).
 *
 * Upgrades:
 *   1. fin_ap_bills (应付账单): adds field.invoice@1 + invoiceGrossTotal / invoiceExpenseBookAmount /
 *      invoiceDeductibleTax + reconciliation constraint (invoiceGrossTotal <= payableAmount).
 *   2. fin_expense_claims (费用报销): removes confusing legacy invoiceId/invoiceTotalAmount components
 *      from scenes (preserving physical DNA columns & historical relations), wires detail-row auto-fill
 *      mapping to expenseItems, adds reconciliation constraint (invoiceGrossTotal <= totalAmount),
 *      surfaces invoice columns in list, rebinds fin_expense_approval, and republishes full execution plan
 *      (including budget + preapproval + loan + project + 3-line balanced VAT JI GL voucher).
 *   3. fin_payment_requests (付款申请): removes legacy invoiceId/invoiceTotalAmount components from
 *      scenes, wires detail-row auto-fill mapping to paymentItems, adds reconciliation constraint
 *      (invoiceGrossTotal <= paymentTotal), upgrades budget ledger reserve/execute/release writebacks
 *      to tax-exclusive book basis COALESCE([paymentTotal], 0) - COALESCE([invoiceDeductibleTax], 0),
 *      rebinds fin_payment_approval, and republishes full execution plan (including 3-line VAT FU GL voucher).
 *   4. fin_supplier_statements (供应商月度对账单): wires detail-row auto-fill mapping to statementItems,
 *      adds reconciliation constraint (invoiceGrossTotal <= statementTotal), forwards invoice totals to
 *      auto-created fin_ap_bills (updated targetFormVersion), rebinds workflow, and republishes plan.
 *   5. fin_invoices (旧进项发票台账): adds clear legacy guidance pointing users to 发票管理 -> 企业收票池
 *      while keeping historical records and relations untouched.
 *   6. Syncs all cross-form targetFormVersion references & updates .simplepoint/finance-complete/state.json.
 */

import assert from 'node:assert/strict';
import {createHash, randomUUID} from 'node:crypto';
import {readFileSync, writeFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';
import {createSession} from '../finance-complete/client.mjs';

const ORIGIN = process.env.SIMPLEPOINT_FINANCE_ORIGIN || 'http://127.0.0.1:18089';
const TENANT_ID = process.env.SIMPLEPOINT_FINANCE_TENANT_ID || '27063092-5412-49b6-96e2-f6fa89bf82ac';
const APP_ID = process.env.SIMPLEPOINT_FINANCE_APP_ID || '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';
const BASELINE_PLANS_PATH = 'scripts/business/finance-invoice/baseline-plans.json';

const val = (kind, value) => ({kind, value: value === null || value === undefined ? null : String(value)});
const constVal = (kind, value) => ({
  source: 'CONSTANT',
  constant: val(kind, value),
  snapshot: null,
  calculation: null,
  receipt: null,
  output: null,
});
const snapVal = (fieldId, detailId = null) => ({
  source: 'SNAPSHOT',
  constant: null,
  snapshot: {detailId, fieldId},
  calculation: null,
  receipt: null,
  output: null,
});
const decidedVal = () => ({
  source: 'DECIDED_AT',
  constant: null,
  snapshot: null,
  calculation: null,
  receipt: null,
  output: null,
});
const calcVal = (expression) => ({
  source: 'CALCULATION',
  constant: null,
  snapshot: null,
  calculation: {languageVersion: '1', expression},
  receipt: null,
  output: null,
});
const notEmptyCond = (fieldId) => ({operator: 'IS_NOT_EMPTY', fieldId, values: [], children: []});
const gtCond = (fieldId, value, kind = 'DECIMAL') => ({
  operator: 'GREATER_THAN',
  fieldId,
  values: [val(kind, value)],
  children: [],
});

function javaNameUuidFromBytes(input) {
  const bytes = createHash('md5').update(Buffer.from(input, 'utf8')).digest();
  bytes[6] = (bytes[6] & 0x0f) | 0x30;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = bytes.toString('hex');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

async function approvePendingDnaMigrations(call, formId, detailIds = []) {
  const ownedFormIds = new Set([formId, ...detailIds.map((d) => javaNameUuidFromBytes(`${formId}:detail:${d}`))]);
  const pendingModels = [];
  for (let page = 0; page < 20; page++) {
    const resp = await call(`/dna/platform/dna/runtime/models?page=${page}&size=100`);
    const rows = resp?.content || [];
    for (const m of rows) {
      if (ownedFormIds.has(m.formId) && (m.latestVersion ?? 0) > (m.activeVersion ?? 0)) {
        pendingModels.push(m);
      }
    }
    if (rows.length < 100 || resp?.last === true) break;
  }
  for (const model of pendingModels) {
    const review = await call(`/dna/platform/dna/runtime/models/${model.id}/review`);
    assert.equal(review?.canPublish, true, `DNA model ${model.id} not publishable`);
    assert.notEqual(review?.plan?.risk, 'DESTRUCTIVE', `Refusing destructive migration on ${model.id}`);
    await call(`/dna/platform/dna/runtime/models/${model.id}/publish`, 'POST', {
      targetVersion: review.plan.targetVersion,
      expectedVersion: review.expectedVersion,
      actualChecksum: review.plan.actualChecksum,
      targetChecksum: review.plan.targetChecksum,
    });
    for (let wait = 0; wait < 60; wait++) {
      const detail = await call(`/dna/platform/dna/runtime/models/${model.id}`);
      const cur = detail?.model || detail;
      if (cur?.activeVersion === review.plan.targetVersion && cur?.status === 'ACTIVE') break;
      await delay(500);
    }
  }
}

async function publishFormVersion(call, request, appId, formId, version, pageId, detailIds = []) {
  let releaseKey = randomUUID();
  let reviews = 0;
  for (let attempt = 0; attempt < 90; attempt++) {
    const resp = await request(`/app/applications/${appId}/forms/${formId}/versions/${version}/publication`, {
      method: 'POST',
      body: {pageId, idempotencyKey: releaseKey},
    });
    if (resp.status === 409 && String(resp.raw).includes('PUBLICATION_REVIEW_REQUIRED') && reviews < 6) {
      reviews += 1;
      await approvePendingDnaMigrations(call, formId, detailIds);
      releaseKey = randomUUID();
      continue;
    }
    assert(resp.status >= 200 && resp.status < 300, `Publish failed HTTP ${resp.status}: ${resp.raw}`);
    const status = resp.data?.pageBinding?.status;
    if (status === 'ACTIVE') return resp.data;
    assert(!['FAILED', 'CANCELLED', 'ATTENTION'].includes(status), `Publication failed: ${JSON.stringify(resp.data)}`);
    await delay(800);
  }
  throw new Error(`Timed out publishing formId=${formId} v${version}`);
}

function findComponent(node, predicate) {
  if (!node) return null;
  if (predicate(node)) return node;
  for (const child of node.children || []) {
    const found = findComponent(child, predicate);
    if (found) return found;
  }
  return null;
}

function removeComponentsByFieldIds(doc, fieldIdsToHide) {
  const hiddenSet = new Set(fieldIdsToHide);
  const removedComponentIds = new Set();
  const filterTree = (node) => {
    if (!node || !Array.isArray(node.children)) return false;
    let changed = false;
    const kept = [];
    for (const child of node.children) {
      if (child?.fieldId && hiddenSet.has(child.fieldId)) {
        removedComponentIds.add(child.componentId);
        changed = true;
        continue;
      }
      if (filterTree(child)) changed = true;
      kept.push(child);
    }
    node.children = kept;
    return changed;
  };
  let changed = false;
  for (const scene of doc.scenes || []) {
    if (filterTree(scene.root)) changed = true;
  }
  if (removedComponentIds.size > 0 && Array.isArray(doc.rules)) {
    const before = doc.rules.length;
    doc.rules = doc.rules.filter((r) => !removedComponentIds.has(r.targetComponentId));
    if (doc.rules.length !== before) changed = true;
  }
  return changed;
}

function ensureInvoiceFieldsAndComponents(doc, detailMapping = null) {
  let changed = false;
  const upsertField = (def) => {
    const idx = doc.fields.findIndex((f) => f.fieldId === def.fieldId);
    if (idx < 0) {
      doc.fields.push(def);
      changed = true;
    }
  };
  upsertField({
    fieldId: 'invoiceBundle',
    storageCode: 'invoice_bundle',
    label: '关联发票',
    storageLabel: '关联发票',
    type: 'JSON',
    storageMode: 'STORED',
    submitRequired: false,
    storageRequired: false,
    choices: [],
  });
  upsertField({
    fieldId: 'invoiceGrossTotal',
    storageCode: 'invoice_gross_total',
    label: '发票价税合计（元）',
    storageLabel: '发票价税合计',
    type: 'DECIMAL',
    storageMode: 'STORED',
    submitRequired: false,
    storageRequired: false,
    precision: 14,
    scale: 2,
    choices: [],
  });
  upsertField({
    fieldId: 'invoiceExpenseBookAmount',
    storageCode: 'invoice_expense_book_amount',
    label: '发票入账/预算金额（元）',
    storageLabel: '发票入账预算金额',
    type: 'DECIMAL',
    storageMode: 'STORED',
    submitRequired: false,
    storageRequired: false,
    precision: 14,
    scale: 2,
    choices: [],
  });
  upsertField({
    fieldId: 'invoiceDeductibleTax',
    storageCode: 'invoice_deductible_tax',
    label: '发票可抵扣进项税（元）',
    storageLabel: '发票可抵扣进项税',
    type: 'DECIMAL',
    storageMode: 'STORED',
    submitRequired: false,
    storageRequired: false,
    precision: 14,
    scale: 2,
    choices: [],
  });

  const desiredProps = {
    allowPartialSplit: {kind: 'BOOLEAN', value: 'true'},
    allowMultiple: {kind: 'BOOLEAN', value: 'true'},
    allowCrossUserShared: {kind: 'BOOLEAN', value: 'true'},
    budgetBasisOverride: {kind: 'STRING', value: 'INHERIT_TENANT'},
    requireVerifiedOverride: {kind: 'STRING', value: 'INHERIT_TENANT'},
    grossAmountFieldId: {kind: 'STRING', value: 'invoiceGrossTotal'},
    expenseBookAmountFieldId: {kind: 'STRING', value: 'invoiceExpenseBookAmount'},
    deductibleTaxFieldId: {kind: 'STRING', value: 'invoiceDeductibleTax'},
    ...(detailMapping?.detailTargetId ? {detailTargetId: {kind: 'STRING', value: detailMapping.detailTargetId}} : {}),
    ...(detailMapping?.detailDateFieldId
      ? {detailDateFieldId: {kind: 'STRING', value: detailMapping.detailDateFieldId}}
      : {}),
    ...(detailMapping?.detailInvoiceNoFieldId
      ? {detailInvoiceNoFieldId: {kind: 'STRING', value: detailMapping.detailInvoiceNoFieldId}}
      : {}),
    ...(detailMapping?.detailAmountFieldId
      ? {detailAmountFieldId: {kind: 'STRING', value: detailMapping.detailAmountFieldId}}
      : {}),
    ...(detailMapping?.detailDescriptionFieldId
      ? {detailDescriptionFieldId: {kind: 'STRING', value: detailMapping.detailDescriptionFieldId}}
      : {}),
  };

  const mainScene = (doc.scenes || []).find((s) => s.type === 'MAIN') || doc.scenes?.[0];
  assert(mainScene?.root, 'Form document missing main scene root');
  const existingInvComp = findComponent(mainScene.root, (n) => n.componentType === 'field.invoice');
  if (!existingInvComp) {
    const targetChildren = mainScene.root.children || (mainScene.root.children = []);
    const firstGroup = targetChildren.find(
      (c) => c.componentType === 'layout.section' || c.componentType === 'layout.group',
    );
    const container = firstGroup?.children || targetChildren;
    container.push(
      {
        componentId: 'cmp_invoice_bundle',
        componentType: 'field.invoice',
        componentVersion: '1',
        fieldId: 'invoiceBundle',
        columnSpan: 24,
        label: '关联发票',
        description: null,
        placeholder: '从我的票夹/共享池选票或直接上传电子发票',
        targetSceneId: null,
        readOnly: false,
        properties: desiredProps,
        children: [],
      },
      {
        componentId: 'cmp_invoice_gross_total',
        componentType: 'field.number',
        componentVersion: '1',
        fieldId: 'invoiceGrossTotal',
        columnSpan: 8,
        label: '发票价税合计（元）',
        description: null,
        placeholder: null,
        targetSceneId: null,
        readOnly: false,
        properties: {},
        children: [],
      },
      {
        componentId: 'cmp_invoice_book_amount',
        componentType: 'field.number',
        componentVersion: '1',
        fieldId: 'invoiceExpenseBookAmount',
        columnSpan: 8,
        label: '发票入账/预算金额（元）',
        description: null,
        placeholder: null,
        targetSceneId: null,
        readOnly: false,
        properties: {},
        children: [],
      },
      {
        componentId: 'cmp_invoice_deductible_tax',
        componentType: 'field.number',
        componentVersion: '1',
        fieldId: 'invoiceDeductibleTax',
        columnSpan: 8,
        label: '发票可抵扣进项税（元）',
        description: null,
        placeholder: null,
        targetSceneId: null,
        readOnly: false,
        properties: {},
        children: [],
      },
    );
    changed = true;
  } else {
    existingInvComp.properties = existingInvComp.properties || {};
    for (const [k, v] of Object.entries(desiredProps)) {
      const cur = existingInvComp.properties[k];
      if (!cur || cur.kind !== v.kind || cur.value !== v.value) {
        existingInvComp.properties[k] = v;
        changed = true;
      }
    }
  }
  return changed;
}

function normalizeConstraint(c) {
  return Object.fromEntries(
    Object.entries(c || {})
      .filter(([, v]) => v !== null && v !== undefined && (!Array.isArray(v) || v.length > 0))
      .sort(([a], [b]) => a.localeCompare(b)),
  );
}

function upsertConstraint(doc, constraint) {
  doc.constraints = doc.constraints || [];
  const idx = doc.constraints.findIndex((c) => c.constraintId === constraint.constraintId);
  const serialized = JSON.stringify(normalizeConstraint(constraint));
  if (idx >= 0) {
    if (JSON.stringify(normalizeConstraint(doc.constraints[idx])) !== serialized) {
      doc.constraints[idx] = constraint;
      return true;
    }
    return false;
  }
  doc.constraints.push(constraint);
  return true;
}

function setListFieldOrder(doc, order) {
  doc.presentation = doc.presentation || {labelWidth: 140};
  const current = JSON.stringify(doc.presentation.listFieldOrder || []);
  const next = JSON.stringify(order);
  if (current !== next) {
    doc.presentation.listFieldOrder = order;
    return true;
  }
  return false;
}

async function upgradeForm(call, request, formMeta, mutateDoc) {
  const draft = await call(`/app/applications/${APP_ID}/forms/${formMeta.formId}/draft`);
  const doc = structuredClone(draft.document);
  const changed = mutateDoc(doc);
  let formVersion = formMeta.formVersion;
  if (changed) {
    const saved = await call(`/app/applications/${APP_ID}/forms/${formMeta.formId}/draft`, 'PUT', {
      expectedRevision: draft.revision,
      document: doc,
    });
    const ver = await call(`/app/applications/${APP_ID}/forms/${formMeta.formId}/versions`, 'POST', {
      expectedRevision: saved.revision,
    });
    formVersion = ver.version || ver.versionNumber || ver.formVersion;
    const detailIds = (doc.details || []).map((d) => d.detailId);
    await publishFormVersion(call, request, APP_ID, formMeta.formId, formVersion, formMeta.pageId, detailIds);
    console.log(`  [PUBLISHED] ${formMeta.code} -> v${formVersion}`);
  } else {
    console.log(`  [UNCHANGED] ${formMeta.code} already at v${formVersion}`);
  }
  return {changed, formVersion};
}

async function syncWorkflowToFormVersion(call, definitionId, targetFormVersion, comment) {
  const detail = await call(`/workflow/definitions/${definitionId}`);
  const def = detail.definition || detail;
  const contract = detail.formContract || def.formContract;
  let defVersion = (detail.versions || []).reduce((acc, v) => Math.max(acc, v.version || 0), 1);
  if (contract?.startBinding && contract.startBinding.version !== targetFormVersion) {
    const updatedContract = structuredClone(contract);
    updatedContract.startBinding.version = targetFormVersion;
    const draftRev = def.draftRevision ?? 1;
    await call(`/workflow/definitions/${definitionId}/draft`, 'PUT', {
      name: def.name,
      description: def.description,
      category: def.category || '财务管理',
      bpmnXml: detail.bpmnXml || def.bpmnXml,
      formContract: updatedContract,
      expectedRevision: draftRev,
    });
    const pub = await call(`/workflow/definitions/${definitionId}/publish`, 'POST', {
      expectedRevision: draftRev + 1,
      comment,
    });
    defVersion = pub?.version || pub?.definitionVersion || defVersion + 1;
    console.log(`  [WORKFLOW] ${def.key || definitionId} -> def v${defVersion} (bound form v${targetFormVersion})`);
  } else {
    console.log(`  [WORKFLOW] ${def.key || definitionId} already bound to form v${targetFormVersion} (def v${defVersion})`);
  }
  return defVersion;
}

async function loadExistingRuleSpec(call, pageId, binding) {
  const qs = `formVersion=${binding.formVersion}&definitionId=${encodeURIComponent(binding.definitionId)}&definitionVersion=${binding.definitionVersion}`;
  return call(`/app/applications/${APP_ID}/pages/${pageId}/execution-rule?${qs}`);
}

async function loadLatestExistingRuleSteps(call, pageId, formId, latestFormVersion, definitionId, latestDefVersion) {
  for (let fv = latestFormVersion; fv >= Math.max(1, latestFormVersion - 3); fv--) {
    for (let dv = latestDefVersion; dv >= Math.max(1, latestDefVersion - 3); dv--) {
      try {
        const ws = await loadExistingRuleSpec(call, pageId, {
          formId,
          formVersion: fv,
          definitionId,
          definitionVersion: dv,
        });
        const steps = ws?.activeSpec?.plan?.steps || ws?.draftSpec?.plan?.steps || [];
        if (steps.length > 0) {
          console.log(`  [RULE-BASE] Loaded ${steps.length} existing steps from form v${fv} / def v${dv}`);
          return steps;
        }
      } catch {
        // try older binding pair
      }
    }
  }
  return [];
}

async function saveAndPublishRule(call, pageId, binding, spec) {
  const ws = await loadExistingRuleSpec(call, pageId, binding);
  const nextRev = await call(`/app/applications/${APP_ID}/pages/${pageId}/execution-rule`, 'PUT', {
    binding,
    expectedRevision: ws.draftRevision ?? 0,
    spec,
  });
  const pub = await call(`/app/applications/${APP_ID}/pages/${pageId}/execution-rule/publish`, 'POST', {
    binding,
    expectedRevision: nextRev,
  });
  console.log(
    `  [EXEC-RULE] page=${pageId} formV=${binding.formVersion} defV=${binding.definitionVersion} -> published (${spec.plan.steps.length} steps)`,
  );
  return pub;
}

function syncTargetVersionsInSteps(steps, latestByFormId) {
  for (const step of steps) {
    if (step?.action?.receipt?.targetFormId && latestByFormId.has(step.action.receipt.targetFormId)) {
      step.action.receipt.targetFormVersion = latestByFormId.get(step.action.receipt.targetFormId);
    }
    if (step?.writeback?.relatedTarget?.targetFormId && latestByFormId.has(step.writeback.relatedTarget.targetFormId)) {
      step.writeback.relatedTarget.targetFormVersion = latestByFormId.get(step.writeback.relatedTarget.targetFormId);
    }
  }
}

function buildExpenseGlVoucherStep(glTarget) {
  return {
    key: 'create_expense_gl_voucher',
    label: '报销审批通过自动生成含进项税分录总账凭证草稿',
    trigger: {kind: 'APPROVED', reference: null},
    action: {
      action: 'CREATE_RECEIPT',
      condition: notEmptyCond('accountingPeriodId'),
      receipt: {
        targetApplicationId: APP_ID,
        targetPageId: glTarget.pageId,
        targetFormId: glTarget.formId,
        targetFormVersion: glTarget.formVersion,
        sourceRecordField: null,
        fields: {
          accountingPeriodId: 'accountingPeriodId',
          claimantId: 'preparerId',
          expenseSubject: 'voucherSummary',
          expenseNo: 'sourceBizNo',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'DRAFT',
        constants: {
          voucherWord: val('STRING', 'JI'),
          voucherStatus: val('STRING', 'DRAFT'),
          remark: val('STRING', '费用报销审批通过自动生成（支持专票可抵扣进项税自动拆分）'),
        },
        valueFields: {voucherDate: decidedVal()},
        detailRowTemplates: [
          {
            targetDetailId: 'entries',
            when: null,
            fields: {
              accountCode: constVal('STRING', '6602'),
              accountName: constVal('STRING', '管理费用-费用报销'),
              entrySummary: snapVal('expenseSubject'),
              debitAmount: calcVal('COALESCE([totalAmount], 0) - COALESCE([invoiceDeductibleTax], 0)'),
              creditAmount: constVal('DECIMAL', '0.00'),
            },
          },
          {
            targetDetailId: 'entries',
            when: gtCond('invoiceDeductibleTax', '0', 'DECIMAL'),
            fields: {
              accountCode: constVal('STRING', '22210101'),
              accountName: constVal('STRING', '应交税费-应交增值税(进项税额)'),
              entrySummary: constVal('STRING', '报销专票可抵扣进项税额'),
              debitAmount: snapVal('invoiceDeductibleTax'),
              creditAmount: constVal('DECIMAL', '0.00'),
            },
          },
          {
            targetDetailId: 'entries',
            when: null,
            fields: {
              accountCode: constVal('STRING', '2241'),
              accountName: constVal('STRING', '其他应付款-员工报销'),
              entrySummary: snapVal('expenseSubject'),
              debitAmount: constVal('DECIMAL', '0.00'),
              creditAmount: snapVal('totalAmount'),
            },
          },
        ],
      },
      external: null,
    },
    writeback: null,
    resumeNode: null,
  };
}

function buildPaymentGlVoucherStep(glTarget) {
  return {
    key: 'create_payment_gl_voucher',
    label: '付款审批通过自动生成含进项税分录总账凭证草稿',
    trigger: {kind: 'APPROVED', reference: null},
    action: {
      action: 'CREATE_RECEIPT',
      condition: notEmptyCond('accountingPeriodId'),
      receipt: {
        targetApplicationId: APP_ID,
        targetPageId: glTarget.pageId,
        targetFormId: glTarget.formId,
        targetFormVersion: glTarget.formVersion,
        sourceRecordField: null,
        fields: {
          accountingPeriodId: 'accountingPeriodId',
          applicantId: 'preparerId',
          paymentSubject: 'voucherSummary',
          paymentNo: 'sourceBizNo',
        },
        sourceDetailId: null,
        targetDetailId: null,
        sourceRowField: null,
        detailFields: {},
        targetState: 'DRAFT',
        constants: {
          voucherWord: val('STRING', 'FU'),
          voucherStatus: val('STRING', 'DRAFT'),
          remark: val('STRING', '对公付款审批通过自动生成（支持专票可抵扣进项税自动拆分）'),
        },
        valueFields: {voucherDate: decidedVal()},
        detailRowTemplates: [
          {
            targetDetailId: 'entries',
            when: null,
            fields: {
              accountCode: constVal('STRING', '2202'),
              accountName: constVal('STRING', '应付账款-对公款项'),
              entrySummary: snapVal('paymentSubject'),
              debitAmount: calcVal('COALESCE([paymentTotal], 0) - COALESCE([invoiceDeductibleTax], 0)'),
              creditAmount: constVal('DECIMAL', '0.00'),
            },
          },
          {
            targetDetailId: 'entries',
            when: gtCond('invoiceDeductibleTax', '0', 'DECIMAL'),
            fields: {
              accountCode: constVal('STRING', '22210101'),
              accountName: constVal('STRING', '应交税费-应交增值税(进项税额)'),
              entrySummary: constVal('STRING', '对公付款专票可抵扣进项税额'),
              debitAmount: snapVal('invoiceDeductibleTax'),
              creditAmount: constVal('DECIMAL', '0.00'),
            },
          },
          {
            targetDetailId: 'entries',
            when: null,
            fields: {
              accountCode: constVal('STRING', '1002'),
              accountName: constVal('STRING', '银行存款'),
              entrySummary: snapVal('paymentSubject'),
              debitAmount: constVal('DECIMAL', '0.00'),
              creditAmount: snapVal('paymentTotal'),
            },
          },
        ],
      },
      external: null,
    },
    writeback: null,
    resumeNode: null,
  };
}

async function main() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD before running upgrade-finance-full-closure.mjs');

  const session = await createSession({origin: ORIGIN, email, password, tenantId: TENANT_ID});
  const {call, request} = session;
  const state = JSON.parse(readFileSync(STATE_PATH, 'utf8'));
  const baselinePlans = JSON.parse(readFileSync(BASELINE_PLANS_PATH, 'utf8'));

  // Discover live forms & published page bindings dynamically
  const formsList = await call(`/app/applications/${APP_ID}/forms`);
  const appDetail = await call(`/app/applications/${APP_ID}`);
  const pagesList = appDetail?.pages || appDetail?.navigation?.pages || [];
  const pageByFormId = new Map();
  for (const p of pagesList) {
    if (p.formId) pageByFormId.set(p.formId, p);
  }
  const byCode = {};
  for (const f of formsList || []) {
    const page = pageByFormId.get(f.id);
    byCode[f.code] = {
      code: f.code,
      formId: f.id,
      pageId: page?.id || page?.pageId || state.targets?.[f.code]?.pageId || state.forms?.[f.code]?.pageId || state.upgraded?.[f.code]?.pageId,
      formVersion: f.publishedVersion || 1,
      name: f.name,
    };
  }

  console.log('=== Step 1: Upgrade fin_ap_bills (add field.invoice@1 + reconciliation constraint) ===');
  const apRes = await upgradeForm(call, request, byCode.fin_ap_bills, (doc) => {
    let changed = false;
    if (ensureInvoiceFieldsAndComponents(doc, null)) changed = true;
    if (
      upsertConstraint(doc, {
        constraintId: 'c_ap_inv_le_payable',
        kind: 'COMPARE',
        fieldId: 'invoiceGrossTotal',
        otherFieldId: 'payableAmount',
        detailId: null,
        detailFieldId: null,
        minimum: null,
        maximum: null,
        operator: 'LE',
        message: '关联发票价税合计不能超过应付账单总额',
      })
    ) {
      changed = true;
    }
    if (
      setListFieldOrder(doc, [
        'apNo',
        'title',
        'supplierId',
        'payableAmount',
        'invoiceGrossTotal',
        'invoiceDeductibleTax',
        'paidAmount',
        'unpaidAmount',
        'dueDate',
        'billStatus',
      ])
    ) {
      changed = true;
    }
    return changed;
  });
  byCode.fin_ap_bills.formVersion = apRes.formVersion;

  console.log('=== Step 2: Upgrade fin_expense_claims (hide legacy fields, wire detail fill, add constraint) ===');
  const expWf = state.workflows.fin_expense_claims;
  const prevExpSteps = baselinePlans.fin_expense_claims?.plan?.steps || [];

  const expRes = await upgradeForm(call, request, byCode.fin_expense_claims, (doc) => {
    let changed = false;
    if (removeComponentsByFieldIds(doc, ['invoiceId', 'invoiceTotalAmount'])) changed = true;
    if (
      ensureInvoiceFieldsAndComponents(doc, {
        detailTargetId: 'expenseItems',
        detailDateFieldId: 'expenseDate',
        detailInvoiceNoFieldId: 'invoiceNo',
        detailAmountFieldId: 'lineAmount',
        detailDescriptionFieldId: 'description',
      })
    ) {
      changed = true;
    }
    if (
      upsertConstraint(doc, {
        constraintId: 'c_exp_inv_le_total',
        kind: 'COMPARE',
        fieldId: 'invoiceGrossTotal',
        otherFieldId: 'totalAmount',
        detailId: null,
        detailFieldId: null,
        minimum: null,
        maximum: null,
        operator: 'LE',
        message: '关联发票价税合计不能超过本次报销总金额',
      })
    ) {
      changed = true;
    }
    if (
      setListFieldOrder(doc, [
        'expenseNo',
        'expenseSubject',
        'claimantId',
        'projectId',
        'totalAmount',
        'invoiceGrossTotal',
        'invoiceDeductibleTax',
        'payableAmount',
        'approvalStatus',
      ])
    ) {
      changed = true;
    }
    return changed;
  });
  byCode.fin_expense_claims.formVersion = expRes.formVersion;

  console.log('=== Step 3: Upgrade fin_payment_requests (hide legacy fields, wire detail fill, tax-excl budget) ===');
  const payWf = state.workflows.fin_payment_requests;
  const prevPaySteps = baselinePlans.fin_payment_requests?.plan?.steps || [];

  const payRes = await upgradeForm(call, request, byCode.fin_payment_requests, (doc) => {
    let changed = false;
    if (removeComponentsByFieldIds(doc, ['invoiceId', 'invoiceTotalAmount'])) changed = true;
    if (
      ensureInvoiceFieldsAndComponents(doc, {
        detailTargetId: 'paymentItems',
        detailInvoiceNoFieldId: 'invoiceNo',
        detailAmountFieldId: 'lineAmount',
        detailDescriptionFieldId: 'notes',
      })
    ) {
      changed = true;
    }
    if (
      upsertConstraint(doc, {
        constraintId: 'c_pay_inv_le_total',
        kind: 'COMPARE',
        fieldId: 'invoiceGrossTotal',
        otherFieldId: 'paymentTotal',
        detailId: null,
        detailFieldId: null,
        minimum: null,
        maximum: null,
        operator: 'LE',
        message: '关联发票价税合计不能超过本次付款申请总额',
      })
    ) {
      changed = true;
    }
    if (
      setListFieldOrder(doc, [
        'paymentNo',
        'paymentSubject',
        'supplierId',
        'paymentTotal',
        'invoiceGrossTotal',
        'invoiceDeductibleTax',
        'approvalStatus',
      ])
    ) {
      changed = true;
    }
    return changed;
  });
  byCode.fin_payment_requests.formVersion = payRes.formVersion;

  console.log('=== Step 4: Upgrade fin_supplier_statements (wire detail fill, add constraint, forward invoice totals) ===');
  const sstWf = state.workflows.fin_supplier_statements;
  const prevSstSteps = baselinePlans.fin_supplier_statements?.plan?.steps || [];

  const sstRes = await upgradeForm(call, request, byCode.fin_supplier_statements, (doc) => {
    let changed = false;
    if (
      ensureInvoiceFieldsAndComponents(doc, {
        detailTargetId: 'statementItems',
        detailDateFieldId: 'deliveryDate',
        detailInvoiceNoFieldId: 'docRefNo',
        detailAmountFieldId: 'lineAmount',
        detailDescriptionFieldId: 'itemSummary',
      })
    ) {
      changed = true;
    }
    if (
      upsertConstraint(doc, {
        constraintId: 'c_sst_inv_le_total',
        kind: 'COMPARE',
        fieldId: 'invoiceGrossTotal',
        otherFieldId: 'statementTotal',
        detailId: null,
        detailFieldId: null,
        minimum: null,
        maximum: null,
        operator: 'LE',
        message: '关联发票价税合计不能超过对账单总额',
      })
    ) {
      changed = true;
    }
    if (
      setListFieldOrder(doc, [
        'statementNo',
        'statementTitle',
        'supplierId',
        'accountingPeriodId',
        'statementTotal',
        'invoiceGrossTotal',
        'invoiceDeductibleTax',
        'dueDate',
        'approvalStatus',
      ])
    ) {
      changed = true;
    }
    return changed;
  });
  byCode.fin_supplier_statements.formVersion = sstRes.formVersion;

  console.log('=== Step 5: Add clear guidance on legacy fin_invoices form ===');
  const legacyHint =
    '【历史手工台账】日常电子发票上传解析、自动查重验真与一票多单拆报请使用左侧「发票管理 → 我的票夹 / 企业收票池」；本表单仅保留历史台账记录查阅。';
  await upgradeForm(call, request, byCode.fin_invoices, (doc) => {
    const mainScene = (doc.scenes || []).find((s) => s.type === 'MAIN') || doc.scenes?.[0];
    if (!mainScene?.root) return false;
    const existing = findComponent(mainScene.root, (n) => n.componentId === 'cmp_legacy_inv_notice');
    if (existing) return false;
    mainScene.root.children = [
      {
        componentId: 'cmp_legacy_inv_notice',
        componentType: 'display.text',
        componentVersion: '1',
        fieldId: null,
        columnSpan: 24,
        label: '使用指引',
        description: legacyHint,
        placeholder: null,
        targetSceneId: null,
        readOnly: true,
        properties: {},
        children: [],
      },
      ...(mainScene.root.children || []),
    ];
    return true;
  });

  console.log('=== Step 6: Rebind Workflows & Republish Upgraded Execution Plans ===');
  const latestByFormId = new Map(Object.values(byCode).map((m) => [m.formId, m.formVersion]));

  // 6a. fin_expense_claims
  const expDefVer = await syncWorkflowToFormVersion(
    call,
    expWf.definitionId,
    byCode.fin_expense_claims.formVersion,
    '同步费用报销发票全闭环版本（隐藏旧发票字段、支持一键生成明细、发票<=报销总额校验）',
  );
  const expSteps = structuredClone(prevExpSteps);
  assert(expSteps.length > 0, 'Baseline fin_expense_claims execution steps missing');
  syncTargetVersionsInSteps(expSteps, latestByFormId);
  const expGlStep = buildExpenseGlVoucherStep(byCode.fin_gl_vouchers);
  const expGlIdx = expSteps.findIndex((s) => s.key === expGlStep.key);
  if (expGlIdx >= 0) expSteps[expGlIdx] = expGlStep;
  else expSteps.push(expGlStep);
  await saveAndPublishRule(
    call,
    byCode.fin_expense_claims.pageId,
    {
      formVersion: byCode.fin_expense_claims.formVersion,
      definitionId: expWf.definitionId,
      definitionVersion: expDefVer,
    },
    {action: 'NONE', condition: null, receipt: null, external: null, plan: {steps: expSteps}},
  );

  // 6b. fin_payment_requests (restore ALL 28 steps + tax-exclusive budget + 3-line VAT FU GL voucher!)
  const payDefVer = await syncWorkflowToFormVersion(
    call,
    payWf.definitionId,
    byCode.fin_payment_requests.formVersion,
    '同步付款申请发票全闭环版本（不含税预算扣减、一键生成明细、发票<=付款总额校验）',
  );
  const paySteps = structuredClone(prevPaySteps);
  assert(paySteps.length > 0, 'Baseline fin_payment_requests execution steps missing');
  syncTargetVersionsInSteps(paySteps, latestByFormId);
  const taxExclPayExpr = 'COALESCE([paymentTotal], 0) - COALESCE([invoiceDeductibleTax], 0)';
  for (const step of paySteps) {
    if (
      [
        'reserve_budget_pay_on_submit',
        'execute_budget_pay_on_approve',
        'release_budget_pay_on_reject',
        'release_budget_pay_on_withdraw',
      ].includes(step.key) &&
      step.writeback?.assignments
    ) {
      for (const a of step.writeback.assignments) {
        a.value = calcVal(taxExclPayExpr);
      }
    }
  }
  const payGlStep = buildPaymentGlVoucherStep(byCode.fin_gl_vouchers);
  const payGlIdx = paySteps.findIndex((s) => s.key === payGlStep.key);
  if (payGlIdx >= 0) paySteps[payGlIdx] = payGlStep;
  else paySteps.push(payGlStep);
  await saveAndPublishRule(
    call,
    byCode.fin_payment_requests.pageId,
    {
      formVersion: byCode.fin_payment_requests.formVersion,
      definitionId: payWf.definitionId,
      definitionVersion: payDefVer,
    },
    {action: 'NONE', condition: null, receipt: null, external: null, plan: {steps: paySteps}},
  );

  // 6c. fin_supplier_statements (forward invoice summary amounts to fin_ap_bills!)
  const sstDefVer = await syncWorkflowToFormVersion(
    call,
    sstWf.definitionId,
    byCode.fin_supplier_statements.formVersion,
    '同步供应商月度对账单发票全闭环版本（一键生成明细、发票总额传递至应付账单）',
  );
  const sstSteps = structuredClone(prevSstSteps);
  assert(sstSteps.length > 0, 'Baseline fin_supplier_statements execution steps missing');
  syncTargetVersionsInSteps(sstSteps, latestByFormId);
  const createApStep = sstSteps.find((s) => s.key === 'create_ap_bill_from_statement');
  if (createApStep?.action?.receipt?.fields) {
    createApStep.action.receipt.targetFormVersion = byCode.fin_ap_bills.formVersion;
    createApStep.action.receipt.fields.invoiceGrossTotal = 'invoiceGrossTotal';
    createApStep.action.receipt.fields.invoiceExpenseBookAmount = 'invoiceExpenseBookAmount';
    createApStep.action.receipt.fields.invoiceDeductibleTax = 'invoiceDeductibleTax';
  }
  await saveAndPublishRule(
    call,
    byCode.fin_supplier_statements.pageId,
    {
      formVersion: byCode.fin_supplier_statements.formVersion,
      definitionId: sstWf.definitionId,
      definitionVersion: sstDefVer,
    },
    {action: 'NONE', condition: null, receipt: null, external: null, plan: {steps: sstSteps}},
  );

  // 6d. Verify cockpit evaluation returns valid widgets
  if (state.cockpit?.id) {
    const cockpitEval = await call(`/app/analytics/dashboards/${state.cockpit.id}/evaluate`, 'POST', {filters: {}});
    const widgetCount = (cockpitEval?.widgets || cockpitEval?.results || []).length;
    console.log(`  [COCKPIT] fin_budget_finance_cockpit evaluated cleanly (${widgetCount} widget results)`);
  }

  // Persist updated versions in state.json
  state.targets = state.targets || {};
  for (const code of ['fin_ap_bills', 'fin_expense_claims', 'fin_payment_requests', 'fin_supplier_statements']) {
    if (state.targets[code]) state.targets[code].formVersion = byCode[code].formVersion;
    if (state.forms?.[code]) {
      state.forms[code].formVersion = byCode[code].formVersion;
      state.forms[code].publishedVersion = byCode[code].formVersion;
    }
    if (state.upgraded?.[code]) state.upgraded[code].formVersion = byCode[code].formVersion;
  }
  state.workflows.fin_expense_claims.definitionVersion = expDefVer;
  state.workflows.fin_expense_claims.boundFormVersion = byCode.fin_expense_claims.formVersion;
  state.workflows.fin_payment_requests.definitionVersion = payDefVer;
  state.workflows.fin_payment_requests.boundFormVersion = byCode.fin_payment_requests.formVersion;
  state.workflows.fin_supplier_statements.definitionVersion = sstDefVer;
  state.workflows.fin_supplier_statements.boundFormVersion = byCode.fin_supplier_statements.formVersion;
  writeFileSync(STATE_PATH, `${JSON.stringify(state, null, 2)}\n`, 'utf8');

  console.log('\n=== Finance + Invoice Full Closure Upgrade Complete ===');
  console.log({
    fin_ap_bills: byCode.fin_ap_bills.formVersion,
    fin_expense_claims: {form: byCode.fin_expense_claims.formVersion, wfDef: expDefVer},
    fin_payment_requests: {form: byCode.fin_payment_requests.formVersion, wfDef: payDefVer},
    fin_supplier_statements: {form: byCode.fin_supplier_statements.formVersion, wfDef: sstDefVer},
  });
}

main().catch((err) => {
  console.error('UPGRADE FAILED:', err);
  process.exit(1);
});
