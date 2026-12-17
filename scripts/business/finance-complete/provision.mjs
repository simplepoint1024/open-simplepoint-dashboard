import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {existsSync, mkdirSync, readFileSync, writeFileSync} from 'node:fs';
import {dirname} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';
import {createSession} from './client.mjs';
import {buildBudgetFinanceCockpit} from './cockpit.mjs';
import {buildNewFinanceExecutionPlans, buildUpgradedExecutionPlan} from './rules.mjs';
import {
  newFinanceFormSpecs,
  upgradeBankTransactionsDoc,
  upgradeCustomerReceiptsDoc,
  upgradeExpenseClaimsDoc,
  upgradePaymentRequestsDoc,
  upgradePeriodClosingsDoc,
  upgradePurchaseRequestsDoc,
} from './schemas.mjs';
import {buildFinanceWorkflow} from './workflows.mjs';

export const FINANCE_APP_ID = process.env.SIMPLEPOINT_FINANCE_APP_ID || '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';

function loadState() {
  if (!existsSync(STATE_PATH)) {
    return {forms: {}, workflows: {}, rules: {}, upgraded: {}, cockpit: null};
  }
  return JSON.parse(readFileSync(STATE_PATH, 'utf8'));
}

function saveState(state) {
  mkdirSync(dirname(STATE_PATH), {recursive: true});
  writeFileSync(STATE_PATH, JSON.stringify(state, null, 2), {mode: 0o600});
}

async function resolveRelationTarget(call, appId, probeFormId, targetFormId, keyword = '') {
  for (let page = 0; page < 10; page++) {
    const resp = await call(
      `/app/applications/${appId}/forms/${probeFormId}/relation-targets?keyword=${encodeURIComponent(keyword)}&page=${page}&size=50`,
    );
    const items = resp?.items || resp?.content || [];
    const hit = items.find((item) => item.target?.formId === targetFormId || item.formId === targetFormId);
    if (hit) {
      return {
        applicationId: hit.target?.applicationId || appId,
        formId: hit.target?.formId || targetFormId,
        accessResourceId: hit.target?.accessResourceId || hit.resourceId,
      };
    }
    if (items.length < 50) break;
  }
  throw new Error(`Relation target not discoverable via workbench catalog for formId=${targetFormId}`);
}

async function publishFormVersion(call, appId, formId, version, pageId, releaseKey) {
  for (let attempt = 0; attempt < 90; attempt++) {
    const res = await call(`/app/applications/${appId}/forms/${formId}/versions/${version}/publication`, 'POST', {
      pageId,
      idempotencyKey: releaseKey,
    });
    const status = res?.pageBinding?.status;
    if (status === 'ACTIVE') {
      return res;
    }
    assert(
      !['FAILED', 'CANCELLED', 'ATTENTION'].includes(status),
      `Form publication failed for formId=${formId} v${version}: ${JSON.stringify(res)}`,
    );
    await delay(800);
  }
  throw new Error(`Timed out publishing formId=${formId} v${version}`);
}

async function ensureWorkflow(call, wfPayload, existingByKey) {
  const existing = existingByKey.get(wfPayload.key);
  let defId;
  let draftRev;
  if (!existing) {
    const created = await call('/workflow/definitions', 'POST', wfPayload);
    defId = created.definition.id;
    draftRev = created.definition.draftRevision;
  } else {
    defId = existing.id;
    const detail = await call(`/workflow/definitions/${defId}`);
    draftRev = detail.definition?.draftRevision ?? detail.draftRevision ?? existing.draftRevision ?? 1;
  }
  await call(`/workflow/definitions/${defId}/draft`, 'PUT', {
    ...wfPayload,
    expectedRevision: draftRev,
  });
  const pub = await call(`/workflow/definitions/${defId}/publish`, 'POST', {
    expectedRevision: draftRev + 1,
    comment: '财务全面预算与闭环补全版本发布',
  });
  return {
    definitionId: defId,
    definitionVersion: pub.version ?? pub.versionNumber ?? pub.versionNo ?? 1,
  };
}

async function saveAndPublishRule(call, appId, pageId, binding, spec) {
  const qs = `formVersion=${binding.formVersion}&definitionId=${encodeURIComponent(binding.definitionId)}&definitionVersion=${binding.definitionVersion}`;
  const ws = await call(`/app/applications/${appId}/pages/${pageId}/execution-rule?${qs}`);
  const nextRev = await call(`/app/applications/${appId}/pages/${pageId}/execution-rule`, 'PUT', {
    binding,
    expectedRevision: ws.draftRevision ?? 0,
    spec,
  });
  const published = await call(`/app/applications/${appId}/pages/${pageId}/execution-rule/publish`, 'POST', {
    binding,
    expectedRevision: nextRev,
  });
  return published;
}

async function grantPagesToRole(call, roleId, resourceCodes) {
  const changes = [];
  for (const code of resourceCodes) {
    const page = await call(
      `/common/role-resource-configuration/roles/${roleId}/resources?page=0&size=50&keyword=${encodeURIComponent(code)}`,
    );
    const items = page?.content || [];
    for (const row of items) {
      if (row.code === code || row.code.startsWith(`${code}.`)) {
        if (!row.granted) {
          changes.push({
            resourceId: row.id,
            resourceCode: row.code,
            revision: row.revision,
            granted: true,
          });
        }
      }
    }
  }
  if (changes.length) {
    await call(`/common/role-resource-configuration/roles/${roleId}/resource-changes`, 'PUT', {changes});
  }
  return changes.length;
}

export async function provisionFinanceComplete() {
  const ownerEmail = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const ownerPassword = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(
    ownerPassword,
    'Set SIMPLEPOINT_FINANCE_PASSWORD (and optionally SIMPLEPOINT_FINANCE_EMAIL / SIMPLEPOINT_FINANCE_ORIGIN) before running provision.mjs',
  );

  const client = await createSession({email: ownerEmail, password: ownerPassword});
  const {call, request} = client;
  const state = loadState();
  state.appId = FINANCE_APP_ID;

  // 1. Discover existing forms & pages in 财务管理
  const appDetail = await call(`/app/applications/${FINANCE_APP_ID}`);
  const existingForms = await call(`/app/applications/${FINANCE_APP_ID}/forms`);
  const formsByCode = new Map(existingForms.map((f) => [f.code, f]));
  const pagesById = new Map((appDetail.pages || []).map((p) => [p.id, p]));
  const pagesByName = new Map((appDetail.pages || []).map((p) => [p.name, p]));

  // Map existing active finance targets
  const targets = {};
  const probeFormId = formsByCode.get('fin_projects')?.id || existingForms[0].id;
  for (const p of appDetail.pages || []) {
    const runtime = await request(`/app/runtime/applications/${FINANCE_APP_ID}/pages/${p.id}`);
    if (runtime.status !== 200 || !runtime.data?.formId) continue;
    const formMeta = existingForms.find((f) => f.id === runtime.data.formId);
    if (!formMeta) continue;
    const relTarget = await resolveRelationTarget(call, FINANCE_APP_ID, probeFormId, formMeta.id, formMeta.name).catch(
      () => null,
    );
    targets[formMeta.code] = {
      applicationId: FINANCE_APP_ID,
      formId: formMeta.id,
      pageId: p.id,
      formVersion: runtime.data.formVersion,
      resourceCode: runtime.data.resourceCode,
      accessResourceId: relTarget?.accessResourceId || null,
      document: runtime.data.document,
    };
  }
  console.log(`Discovered ${Object.keys(targets).length} active finance forms.`);

  // 2. Create & publish all 13 new finance forms in topological order
  const newSpecs = newFinanceFormSpecs();
  for (const spec of newSpecs) {
    const entry = (state.forms[spec.code] ??= {});
    let form = formsByCode.get(spec.code);
    if (!form) {
      form = await call(`/app/applications/${FINANCE_APP_ID}/forms`, 'POST', {
        code: spec.code,
        name: spec.name,
        description: spec.description,
      });
      formsByCode.set(spec.code, form);
    }
    entry.formId = form.id;

    let pageId = targets[spec.code]?.pageId || entry.pageId || pagesByName.get(spec.name)?.id;
    if (!pageId) {
      const createdPage = await call(`/app/applications/${FINANCE_APP_ID}/pages`, 'POST', {
        name: spec.name,
        description: spec.description,
      });
      pageId = createdPage.id;
    }
    entry.pageId = pageId;

    const doc = spec.buildDocument(targets);
    if (!entry.publishedVersion || process.env.SIMPLEPOINT_FORCE_REPUBLISH === 'true') {
      const draft = await call(`/app/applications/${FINANCE_APP_ID}/forms/${form.id}/draft`);
      const saved = await call(`/app/applications/${FINANCE_APP_ID}/forms/${form.id}/draft`, 'PUT', {
        expectedRevision: draft.revision,
        document: doc,
      });
      const ver = await call(`/app/applications/${FINANCE_APP_ID}/forms/${form.id}/versions`, 'POST', {
        expectedRevision: saved.revision,
      });
      entry.formVersion = ver.version;
      const releaseKey = randomUUID();
      await publishFormVersion(call, FINANCE_APP_ID, form.id, ver.version, pageId, releaseKey);
      entry.publishedVersion = ver.version;
      saveState(state);
    }

    const runtime = await call(`/app/runtime/applications/${FINANCE_APP_ID}/pages/${pageId}`);
    const relTarget = await resolveRelationTarget(call, FINANCE_APP_ID, probeFormId, form.id, spec.name);
    entry.resourceCode = runtime.resourceCode;
    entry.accessResourceId = relTarget.accessResourceId;
    entry.formVersion = runtime.formVersion;
    targets[spec.code] = {
      applicationId: FINANCE_APP_ID,
      formId: form.id,
      pageId,
      formVersion: runtime.formVersion,
      resourceCode: runtime.resourceCode,
      accessResourceId: relTarget.accessResourceId,
    };
    saveState(state);
    console.log(`Published new form: ${spec.code} (${spec.name}) v${runtime.formVersion} [${runtime.resourceCode}]`);
  }

  // 3. Upgrade 6 existing finance forms with backward-compatible fields, relations & constraints
  const upgraders = [
    ['fin_bank_transactions', (d) => upgradeBankTransactionsDoc(d)],
    ['fin_period_closings', (d) => upgradePeriodClosingsDoc(d, targets)],
    ['fin_expense_claims', (d) => upgradeExpenseClaimsDoc(d, targets)],
    ['fin_payment_requests', (d) => upgradePaymentRequestsDoc(d, targets)],
    ['fin_purchase_requests', (d) => upgradePurchaseRequestsDoc(d, targets)],
    ['fin_customer_receipts', (d) => upgradeCustomerReceiptsDoc(d, targets)],
  ];
  for (const [code, transform] of upgraders) {
    const info = targets[code];
    assert(info, `Existing finance form ${code} not found`);
    if (!state.upgraded[code] || process.env.SIMPLEPOINT_FORCE_REPUBLISH === 'true') {
      const draft = await call(`/app/applications/${FINANCE_APP_ID}/forms/${info.formId}/draft`);
      const upgradedDoc = transform(draft.document);
      const saved = await call(`/app/applications/${FINANCE_APP_ID}/forms/${info.formId}/draft`, 'PUT', {
        expectedRevision: draft.revision,
        document: upgradedDoc,
      });
      const ver = await call(`/app/applications/${FINANCE_APP_ID}/forms/${info.formId}/versions`, 'POST', {
        expectedRevision: saved.revision,
      });
      await publishFormVersion(call, FINANCE_APP_ID, info.formId, ver.version, info.pageId, randomUUID());
      info.formVersion = ver.version;
      state.upgraded[code] = {formId: info.formId, pageId: info.pageId, formVersion: ver.version};
      saveState(state);
      console.log(`Upgraded existing form: ${code} -> v${ver.version}`);
    }
  }

  // 4. Discover existing workflows
  const wfListResp = await call('/workflow/definitions?page=0&size=200');
  const wfList = wfListResp?.content || wfListResp || [];
  const wfByKey = new Map(wfList.map((w) => [w.key || w.definitionKey, w]));

  // Deploy & publish workflows for all 9 new workflow-driven forms
  for (const spec of newSpecs.filter((s) => s.hasWorkflow)) {
    const t = targets[spec.code];
    const wfPayload = buildFinanceWorkflow(spec, t.formId, t.formVersion);
    const wfInfo = await ensureWorkflow(call, wfPayload, wfByKey);
    state.workflows[spec.code] = {key: spec.workflowKey, ...wfInfo};
    saveState(state);
    console.log(`Published workflow: ${spec.workflowKey} v${wfInfo.definitionVersion} -> ${spec.code} v${t.formVersion}`);
  }

  // Re-bind workflows for upgraded workflow-driven forms to their new form versions
  const upgradedWfMap = {
    fin_period_closings: 'fin_period_closing_approval',
    fin_expense_claims: 'fin_expense_approval',
    fin_payment_requests: 'fin_payment_approval',
    fin_purchase_requests: 'fin_purchase_approval',
    fin_customer_receipts: 'fin_customer_receipt_approval',
  };
  const prevRuleSpecs = {};
  for (const [code, wfKey] of Object.entries(upgradedWfMap)) {
    const existingWf = wfByKey.get(wfKey);
    assert(existingWf, `Existing workflow ${wfKey} not found`);
    const detail = await call(`/workflow/definitions/${existingWf.id}`);
    const def = detail.definition || detail;
    const prevVersion = def.publishedVersion ?? def.latestVersion ?? 1;
    const prevFormVersion = (targets[code].formVersion || 2) - 1;
    // Fetch previous published execution rule so we preserve every existing step
    const prevWs = await call(
      `/app/applications/${FINANCE_APP_ID}/pages/${targets[code].pageId}/execution-rule?formVersion=${prevFormVersion}&definitionId=${encodeURIComponent(def.id)}&definitionVersion=${prevVersion}`,
    ).catch(() => null);
    prevRuleSpecs[code] = prevWs?.versions?.[0]?.spec || prevWs?.draft || null;

    const updatedContract = structuredClone(detail.formContract || def.formContract);
    updatedContract.startBinding.version = targets[code].formVersion;
    const draftRev = def.draftRevision ?? 1;
    await call(`/workflow/definitions/${def.id}/draft`, 'PUT', {
      name: def.name,
      description: def.description,
      category: def.category || '财务管理',
      bpmnXml: detail.bpmnXml || def.bpmnXml,
      formContract: updatedContract,
      expectedRevision: draftRev,
    });
    const pub = await call(`/workflow/definitions/${def.id}/publish`, 'POST', {
      expectedRevision: draftRev + 1,
      comment: `绑定升级表单 ${code} v${targets[code].formVersion}`,
    });
    const newDefVer = pub.version ?? pub.versionNumber ?? pub.versionNo ?? prevVersion + 1;
    state.workflows[code] = {key: wfKey, definitionId: def.id, definitionVersion: newDefVer};
    saveState(state);
    console.log(`Re-bound existing workflow: ${wfKey} v${newDefVer} -> ${code} v${targets[code].formVersion}`);
  }

  // 5. Save & publish execution plans for ALL new & upgraded workflow-driven forms
  const newPlans = buildNewFinanceExecutionPlans(targets);
  for (const [code, spec] of Object.entries(newPlans)) {
    const t = targets[code];
    const wf = state.workflows[code];
    const pub = await saveAndPublishRule(
      call,
      FINANCE_APP_ID,
      t.pageId,
      {formVersion: t.formVersion, definitionId: wf.definitionId, definitionVersion: wf.definitionVersion},
      spec,
    );
    state.rules[code] = pub.version;
    saveState(state);
    console.log(`Published execution plan for ${code}: rule v${pub.version} (${spec.plan.steps.length} steps)`);
  }

  for (const code of ['fin_period_closings', 'fin_expense_claims', 'fin_payment_requests', 'fin_purchase_requests', 'fin_customer_receipts']) {
    const t = targets[code];
    const wf = state.workflows[code];
    const upgradedPlan = buildUpgradedExecutionPlan(code, prevRuleSpecs[code], targets);
    if (upgradedPlan.plan.steps.length) {
      const pub = await saveAndPublishRule(
        call,
        FINANCE_APP_ID,
        t.pageId,
        {formVersion: t.formVersion, definitionId: wf.definitionId, definitionVersion: wf.definitionVersion},
        upgradedPlan,
      );
      state.rules[code] = pub.version;
      saveState(state);
      console.log(`Published upgraded execution plan for ${code}: rule v${pub.version} (${upgradedPlan.plan.steps.length} steps)`);
    }
  }

  // 6. Clean up orphan unbound form `fin_payment_request` (0 pages, 0 records)
  const orphan = formsByCode.get('fin_payment_request');
  if (orphan) {
    const draft = await request(`/app/applications/${FINANCE_APP_ID}/forms/${orphan.id}/draft`);
    if (draft.status === 200 && draft.data?.revision != null) {
      const del = await request(
        `/app/applications/${FINANCE_APP_ID}/forms/${orphan.id}?expectedRevision=${draft.data.revision}`,
        {method: 'DELETE'},
      );
      if ([200, 204].includes(del.status)) {
        state.cleanedOrphan = orphan.id;
        console.log(`Removed orphan unbound draft form fin_payment_request (${orphan.id})`);
      } else {
        // Fallback: if form had a frozen version without active page, request durable removal
        const rem = await request(`/app/applications/${FINANCE_APP_ID}/forms/removals`, {
          method: 'POST',
          body: [{formId: orphan.id, expectedUpdatedAt: orphan.updatedAt}],
        });
        console.log(`Requested durable removal for fin_payment_request -> HTTP ${rem.status}`);
        state.cleanedOrphan = {formId: orphan.id, status: rem.status};
      }
      saveState(state);
    }
  }

  // 7. Reorganize 财务管理 navigation directories & complete zh-CN/en-US translations
  const navView = await call(`/app/applications/${FINANCE_APP_ID}/navigation`);
  const budgetDirId = 'e1b9a240-7c18-4d32-9a11-8b2f4c6e1001';
  const glTaxDirId = 'e1b9a240-7c18-4d32-9a11-8b2f4c6e1002';
  const dirIds = {
    suppliers: 'c43d2524-0e0b-4525-a8ee-e590141f8dfa',
    projects: 'd3d1502e-46c3-4ba9-aedc-45449d027163',
    budget: budgetDirId,
    p2p: '5e4e6e14-1828-4b1c-b3fe-58a74190de69',
    expenses: '4a29dc47-9b76-4364-81f1-e15b31c95e9d',
    ar: 'a92c4e18-7f3d-4a2b-9c8e-1d5f6a7b8c9d',
    gl_tax: glTaxDirId,
  };
  const loc = (zh, en) => ({defaultValue: zh, defaultLocale: 'zh-CN', translations: {'en-US': en}});
  const directories = [
    {id: dirIds.budget, parentId: null, name: loc('全面预算管理', 'Budget Management'), icon: 'FundProjectionScreenOutlined', sort: 0},
    {id: dirIds.expenses, parentId: null, name: loc('报销、借款与资金', 'Expenses & Treasury'), icon: 'CreditCardOutlined', sort: 1},
    {id: dirIds.p2p, parentId: null, name: loc('采购、合同与应付', 'Procurement & Payables'), icon: 'ShoppingOutlined', sort: 2},
    {id: dirIds.ar, parentId: null, name: loc('收入与应收管理', 'Revenue & Receivables'), icon: 'AccountBookOutlined', sort: 3},
    {id: dirIds.gl_tax, parentId: null, name: loc('总账、资产与税务', 'GL, Assets & Tax'), icon: 'AuditOutlined', sort: 4},
    {id: dirIds.projects, parentId: null, name: loc('项目管理', 'Project Management'), icon: 'DeploymentUnitOutlined', sort: 5},
    {id: dirIds.suppliers, parentId: null, name: loc('供应商管理', 'Supplier Management'), icon: 'ApartmentOutlined', sort: 6},
  ];
  const enByCode = {
    fin_budget_subjects: ['预算科目档案', 'Budget Subjects', dirIds.budget, 0],
    fin_budget_plans: ['预算编制与下达单', 'Budget Plans & Allocations', dirIds.budget, 1],
    fin_budget_ledgers: ['预算执行台账', 'Budget Execution Ledgers', dirIds.budget, 2],
    fin_budget_transfers: ['预算追加与调剂单', 'Budget Increases & Transfers', dirIds.budget, 3],
    fin_expense_preapprovals: ['事前费用申请单', 'Expense Pre-Approvals', dirIds.budget, 4],
    fin_budget_adjustments: ['项目预算调整', 'Project Budget Adjustments', dirIds.budget, 5],
    fin_expense_claims: ['费用报销', 'Expense Claims', dirIds.expenses, 0],
    fin_loan_requests: ['借款申请', 'Loan Requests', dirIds.expenses, 1],
    fin_loan_repayments: ['员工还款单', 'Employee Loan Repayments', dirIds.expenses, 2],
    fin_bank_accounts: ['公司对公账户', 'Corporate Bank Accounts', dirIds.expenses, 3],
    fin_fund_transfers: ['内部资金调拨单', 'Internal Fund Transfers', dirIds.expenses, 4],
    fin_bank_transactions: ['银行收支流水台账', 'Bank Transactions', dirIds.expenses, 5],
    fin_purchase_requests: ['采购申请', 'Purchase Requests', dirIds.p2p, 0],
    fin_purchase_contracts: ['采购合同', 'Purchase Contracts', dirIds.p2p, 1],
    fin_goods_receipts: ['到货验收单', 'Goods Receipts', dirIds.p2p, 2],
    fin_invoices: ['进项发票台账', 'Input Invoices', dirIds.p2p, 3],
    fin_supplier_statements: ['供应商月度对账单', 'Supplier Statements', dirIds.p2p, 4],
    fin_ap_bills: ['应付账单', 'AP Bills', dirIds.p2p, 5],
    fin_payment_requests: ['付款申请', 'Payment Requests', dirIds.p2p, 6],
    fin_sales_invoices: ['销项开票申请', 'Sales Invoices', dirIds.ar, 0],
    fin_ar_bills: ['应收账单', 'AR Bills', dirIds.ar, 1],
    fin_customer_receipts: ['客户回款单', 'Customer Receipts', dirIds.ar, 2],
    fin_accounting_periods: ['会计期间档案', 'Accounting Periods', dirIds.gl_tax, 0],
    fin_gl_vouchers: ['财务记账凭证', 'General Ledger Vouchers', dirIds.gl_tax, 1],
    fin_fixed_assets: ['固定资产卡片台账', 'Fixed Asset Register', dirIds.gl_tax, 2],
    fin_asset_depreciations: ['固定资产月度折旧单', 'Monthly Asset Depreciations', dirIds.gl_tax, 3],
    fin_tax_filings: ['税务申报与缴税台账', 'Tax Filings & Payments', dirIds.gl_tax, 4],
    fin_period_closings: ['财务月度结账单', 'Monthly Period Closings', dirIds.gl_tax, 5],
    fin_project_initiations: ['项目立项申请', 'Project Initiations', dirIds.projects, 0],
    fin_projects: ['项目台账', 'Project Register', dirIds.projects, 1],
    fin_supplier_admissions: ['供应商准入申请', 'Supplier Admissions', dirIds.suppliers, 0],
    fin_supplier_changes: ['供应商变更与停用', 'Supplier Changes', dirIds.suppliers, 1],
    fin_suppliers: ['供应商名录', 'Supplier Directory', dirIds.suppliers, 2],
  };
  const pageIdToCode = new Map(Object.entries(targets).map(([code, t]) => [t.pageId, code]));
  const updatedPages = (navView.configuration?.pages || []).map((p) => {
    const code = pageIdToCode.get(p.id);
    if (code && enByCode[code]) {
      const [zh, en, directoryId, sort] = enByCode[code];
      return {id: p.id, directoryId, name: loc(zh, en), sort};
    }
    if (p.id === 'bdbe6a06-f819-4080-9532-6affe6269882') {
      return {id: p.id, directoryId: dirIds.expenses, name: loc('出差申请（已下线）', 'Travel Requests (Legacy)'), sort: 99};
    }
    return p;
  });
  await call(`/app/applications/${FINANCE_APP_ID}/navigation`, 'POST', {
    expectedRevision: navView.revision,
    configuration: {
      tenantParentCode: navView.configuration?.tenantParentCode ?? null,
      name: loc('财务管理', 'Finance Management'),
      directories,
      pages: updatedPages,
    },
  });
  console.log(`Updated 财务管理 navigation tree (${directories.length} directories, ${updatedPages.length} pages with full zh-CN/en-US i18n).`);

  // 8. Create & publish 全面预算与财务闭环分析驾驶舱 (fin_budget_finance_cockpit)
  const pageMap = Object.fromEntries(Object.entries(targets).map(([k, v]) => [k, v.pageId]));
  const cockpitCmd = buildBudgetFinanceCockpit(FINANCE_APP_ID, pageMap);
  const dashboards = await call('/app/analytics/dashboards');
  let dash = dashboards.find((d) => d.code === cockpitCmd.code);
  if (!dash) {
    dash = await call('/app/analytics/dashboards', 'POST', cockpitCmd);
  } else {
    dash = await call(`/app/analytics/dashboards/${dash.id}`, 'PUT', cockpitCmd);
  }
  if (dash.status !== 'PUBLISHED') {
    dash = await call(`/app/analytics/dashboards/${dash.id}/publish`, 'POST');
  }
  state.cockpit = {id: dash.id, code: dash.code, resourceCode: dash.resourceCode, status: dash.status};
  saveState(state);
  console.log(`Published analytics cockpit: ${dash.code} (${dash.id}, resource=${dash.resourceCode})`);

  // 9. Grant RBAC permissions on all new pages + cockpit to Finance/Manager/Director/Employee roles
  const rolesResp = await call('/common/roles?page=0&size=100');
  const roles = rolesResp?.content || rolesResp || [];
  const roleIdByAuth = new Map(roles.map((r) => [r.authority, r.id]));
  const allNewResourceCodes = newSpecs.map((s) => targets[s.code].resourceCode);
  if (dash.resourceCode) allNewResourceCodes.push(dash.resourceCode);

  const employeeResourceCodes = [
    'fin_budget_subjects',
    'fin_accounting_periods',
    'fin_budget_ledgers',
    'fin_expense_preapprovals',
    'fin_loan_repayments',
  ].map((c) => targets[c].resourceCode);

  for (const auth of ['ROLE_Office_finance', 'ROLE_Office_director', 'ROLE_Office_manager']) {
    const rid = roleIdByAuth.get(auth);
    if (rid) {
      const n = await grantPagesToRole(call, rid, allNewResourceCodes);
      console.log(`Granted ${n} resource permissions to ${auth}`);
    }
  }
  if (roleIdByAuth.get('ROLE_Office_employee')) {
    const n = await grantPagesToRole(call, roleIdByAuth.get('ROLE_Office_employee'), employeeResourceCodes);
    console.log(`Granted ${n} resource permissions to ROLE_Office_employee`);
  }

  state.targets = targets;
  state.completedAt = new Date().toISOString();
  saveState(state);
  console.log('FINANCE PROVISIONING COMPLETE!');
  return state;
}

if (import.meta.url === `file://${process.argv[1]}`) {
  await provisionFinanceComplete();
}
