import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {mkdirSync, readFileSync, writeFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';
import {createSession} from './client.mjs';
import {FINANCE_APP_ID} from './provision.mjs';

const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';
const REPORT_JSON = 'doc/verification/20261216-finance-complete-closure.json';
const REPORT_MD = 'doc/verification/20261216-finance-complete-closure.md';

const num = (v) => Number.parseFloat(String(v ?? 0));
const closeTo = (actual, expected, msg) => {
  assert(
    Math.abs(num(actual) - num(expected)) < 0.005,
    `${msg}: expected=${expected}, actual=${actual}`,
  );
};

const runtimeDocCache = new Map();

async function getRuntimeDoc(call, appId, target) {
  if (runtimeDocCache.has(target.pageId)) {
    return runtimeDocCache.get(target.pageId);
  }
  const draft = await call(`/app/applications/${appId}/forms/${target.formId}/draft`);
  const doc = draft?.document || {relations: []};
  runtimeDocCache.set(target.pageId, doc);
  return doc;
}

async function resolveReferenceMappings(call, appId, target, values) {
  const doc = await getRuntimeDoc(call, appId, target);
  const mappedRelations = (doc.relations || []).filter(
    (r) => !r.retired && r.sourceField && (r.mappings || []).some((m) => m.mode !== 'LIVE'),
  );
  if (!mappedRelations.length) {
    return null;
  }
  const runtime = {formId: target.formId, formVersion: target.formVersion};
  const confirmations = [];
  for (const rel of mappedRelations) {
    const detailId = rel.sourceField.detailId || null;
    const fieldId = rel.sourceField.fieldId;
    if (!detailId) {
      const targetRecordId = values?.[fieldId];
      if (!targetRecordId) continue;
      const view = await call(
        `/app/runtime/applications/${appId}/pages/${target.pageId}/references/${rel.relationId}/mapping`,
        'POST',
        {runtime, targetRecordId, applyDefaultMappingIds: []},
      );
      confirmations.push({
        relationId: rel.relationId,
        detailId: null,
        rowIndex: null,
        sourceRowId: null,
        observation: view.observation,
        applyDefaultMappingIds: [],
      });
    } else {
      const rows = Array.isArray(values?.[detailId]) ? values[detailId] : [];
      for (let rowIndex = 0; rowIndex < rows.length; rowIndex++) {
        const targetRecordId = rows[rowIndex]?.values?.[fieldId];
        if (!targetRecordId) continue;
        const view = await call(
          `/app/runtime/applications/${appId}/pages/${target.pageId}/references/${rel.relationId}/mapping`,
          'POST',
          {runtime, targetRecordId, applyDefaultMappingIds: [], newDetailRow: true},
        );
        confirmations.push({
          relationId: rel.relationId,
          detailId,
          rowIndex,
          sourceRowId: null,
          observation: view.observation,
          applyDefaultMappingIds: [],
        });
      }
    }
  }
  return confirmations.length ? {contractVersion: '1', confirmations} : null;
}

async function createRecord(call, appId, target, values, state = 'SUBMITTED') {
  const referenceMappings = await resolveReferenceMappings(call, appId, target, values);
  const resp = await call(`/app/runtime/applications/${appId}/pages/${target.pageId}/records`, 'POST', {
    runtime: {formId: target.formId, formVersion: target.formVersion},
    idempotencyKey: randomUUID(),
    state,
    values,
    ...(referenceMappings ? {referenceMappings} : {}),
  });
  return resp.recordId || resp.id;
}

async function getRecord(call, appId, target, recordId) {
  return call(`/app/runtime/applications/${appId}/pages/${target.pageId}/records/${recordId}`);
}

async function queryRecords(call, appId, target, filter = null, size = 100) {
  const res = await call(`/app/runtime/applications/${appId}/pages/${target.pageId}/records/query`, 'POST', {
    page: 0,
    size,
    ...(filter ? {filter} : {}),
  });
  return res.records || res.content || [];
}

async function expectReject(call, request, appId, target, wf, values, expectedSubstring, label) {
  const referenceMappings = await resolveReferenceMappings(call, appId, target, values).catch(() => null);
  const url = wf
    ? `/app/runtime/applications/${appId}/pages/${target.pageId}/submissions`
    : `/app/runtime/applications/${appId}/pages/${target.pageId}/records`;
  const body = wf
    ? {
        runtime: {formId: target.formId, formVersion: target.formVersion},
        idempotencyKey: randomUUID(),
        definitionId: wf.definitionId,
        definitionVersion: wf.definitionVersion,
        title: `[负向校验] ${label}`,
        values,
        variables: {},
        ...(referenceMappings ? {referenceMappings} : {}),
      }
    : {
        runtime: {formId: target.formId, formVersion: target.formVersion},
        idempotencyKey: randomUUID(),
        state: 'SUBMITTED',
        values,
        ...(referenceMappings ? {referenceMappings} : {}),
      };
  const res = await request(url, {method: 'POST', body});
  assert(
    [400, 409, 422].includes(res.status),
    `Expected hard server rejection for [${label}], got HTTP ${res.status}: ${res.raw.slice(0, 400)}`,
  );
  if (expectedSubstring) {
    assert(
      res.raw.includes(expectedSubstring),
      `Rejection for [${label}] missing expected message "${expectedSubstring}": ${res.raw.slice(0, 400)}`,
    );
  }
  return {label, status: res.status, code: res.data?.code || res.parsed?.code, message: res.data?.message || res.parsed?.message};
}

async function submitWorkflow(call, appId, target, wf, title, values) {
  const referenceMappings = await resolveReferenceMappings(call, appId, target, values);
  const base = `/app/runtime/applications/${appId}/pages/${target.pageId}`;
  let sub = await call(`${base}/submissions`, 'POST', {
    runtime: {formId: target.formId, formVersion: target.formVersion},
    idempotencyKey: randomUUID(),
    definitionId: wf.definitionId,
    definitionVersion: wf.definitionVersion,
    title,
    values,
    variables: {},
    ...(referenceMappings ? {referenceMappings} : {}),
  });
  for (let i = 0; i < 60 && !sub.processInstanceId; i++) {
    assert.notEqual(sub.status, 'ATTENTION', `Submission entered ATTENTION: ${JSON.stringify(sub)}`);
    await delay(800);
    sub = await call(`${base}/submissions/${sub.id}`);
  }
  assert(sub.processInstanceId, `Workflow process did not start for submission ${sub.id}`);
  return sub;
}

async function waitForCondition(fn, description, timeoutMs = 45_000) {
  const deadline = Date.now() + timeoutMs;
  let lastErr;
  while (Date.now() < deadline) {
    try {
      const val = await fn();
      if (val) return val;
    } catch (err) {
      lastErr = err;
    }
    await delay(1000);
  }
  throw new Error(`Timed out waiting for: ${description}${lastErr ? ` (${lastErr.message})` : ''}`);
}

async function completeAllTasks(call, processInstanceId, action = 'APPROVE', comment = '同意，按制度执行') {
  const completed = [];
  const readStatus = async () => {
    const prog = await call(`/workflow/instances/${processInstanceId}/progress`);
    return prog?.matter?.status || prog?.diagram?.status || prog?.status;
  };
  if (action === 'WITHDRAW') {
    await call(`/workflow/instances/${processInstanceId}/withdraw`, 'POST', {
      reason: comment,
      idempotencyKey: randomUUID(),
    });
    completed.push({taskId: null, name: 'starter_withdraw', action: 'WITHDRAWN'});
  } else {
    for (let step = 0; step < 25; step++) {
      const status = await readStatus();
      if (['COMPLETED', 'REJECTED', 'WITHDRAWN', 'CANCELED', 'CANCELLED'].includes(status)) {
        return {status, completed};
      }
      const pending = await call('/workflow/tasks/pending?page=0&size=100');
      const pendingItems = pending?.items || pending?.content || [];
      const task = pendingItems.find((t) => t.processInstanceId === processInstanceId);
      if (!task) {
        await delay(800);
        continue;
      }
      if (action === 'APPROVE') {
        await call(`/workflow/tasks/${task.id}/complete`, 'POST', {
          variables: {},
          comment,
          idempotencyKey: randomUUID(),
        });
        completed.push({taskId: task.id, name: task.name, action: 'APPROVED'});
      } else if (action === 'REJECT') {
        await call(`/workflow/tasks/${task.id}/reject`, 'POST', {
          reason: comment,
          idempotencyKey: randomUUID(),
        });
        completed.push({taskId: task.id, name: task.name, action: 'REJECTED'});
        break;
      }
      await delay(600);
    }
  }
  const finalStatus = await waitForCondition(async () => {
    const status = await readStatus();
    return ['COMPLETED', 'REJECTED', 'WITHDRAWN', 'CANCELED', 'CANCELLED'].includes(status) ? status : null;
  }, `workflow instance ${processInstanceId} terminal`);
  return {status: finalStatus, completed};
}

export async function runFinanceWalkthrough() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD before running walkthrough.mjs');

  const state = JSON.parse(readFileSync(STATE_PATH, 'utf8'));
  const {targets, workflows, cockpit} = state;
  const appId = FINANCE_APP_ID;

  const client0 = await createSession({email, password});
  const me = await client0.call('/common/users/me');
  const currentUserId = me?.id;
  assert(currentUserId, 'Failed to load current user profile from /common/users/me');

  // Ensure the walkthrough approver temporarily holds the workflow candidate group roles
  // (ROLE_Office_finance, ROLE_Office_manager, ROLE_Office_director) via official RBAC API,
  // and cleanly restore the original role assignment in finally{}.
  const rolesResp = await client0.call('/common/roles?page=0&size=100');
  const allRoles = rolesResp?.content || rolesResp || [];
  const roleIdByAuth = new Map(allRoles.map((r) => [r.authority, r.id]));
  const currentAuths = new Set(await client0.call(`/common/users/authorized?userId=${encodeURIComponent(currentUserId)}`));
  const neededAuths = ['ROLE_Office_finance', 'ROLE_Office_manager', 'ROLE_Office_director'];
  const tempAddedRoleIds = [];
  for (const auth of neededAuths) {
    if (!currentAuths.has(auth) && roleIdByAuth.has(auth)) {
      tempAddedRoleIds.push(roleIdByAuth.get(auth));
    }
  }
  let client = client0;
  if (tempAddedRoleIds.length) {
    await client0.call('/common/users/authorize', 'POST', {
      userId: currentUserId,
      roleIds: tempAddedRoleIds,
    });
    // Create a fresh session so X-Context-Id carries the newly authorized workflow candidate roles
    client = await createSession({email, password});
    console.log(`Temporarily granted ${tempAddedRoleIds.length} workflow approver role(s) to ${email} for traceable E2E walkthrough.`);
  }

  // Temporarily align starter's org leadership chain so ${initiatorDeptLeader} falls back to
  // candidateGroups="ROLE_Office_manager" during the single-operator E2E walkthrough, and restore in finally{}.
  const orgsResp = await client0.call('/common/organizations?page=0&size=100');
  const allOrgs = orgsResp?.content || [];
  const orgById = new Map(allOrgs.map((o) => [o.id, o]));
  const tempOrgBackups = [];
  let cursorOrg = allOrgs.find((o) => o.name === '总经办');
  while (cursorOrg) {
    if (cursorOrg.leaderId && cursorOrg.leaderId !== currentUserId) {
      tempOrgBackups.push(structuredClone(cursorOrg));
      await client0.call('/common/organizations', 'PUT', {...cursorOrg, leaderId: currentUserId});
    }
    cursorOrg = cursorOrg.parentId ? orgById.get(cursorOrg.parentId) : null;
  }

  try {
  const {call, request} = client;
  const runTag = `FIN202612-${Date.now().toString(36).slice(-4).toUpperCase()}`;
  const evidence = {
    runTag,
    startedAt: new Date().toISOString(),
    tenantId: client.tenantId,
    applicationId: appId,
    scenarios: [],
    negativeGuards: [],
    cockpitEvaluation: null,
  };
  const recordScenario = (id, name, details) => {
    evidence.scenarios.push({id, name, passed: true, ...details});
    console.log(`PASS [${id}] ${name}`);
  };
  const recordGuard = (guard) => {
    evidence.negativeGuards.push(guard);
    console.log(`GUARD BLOCKED [${guard.label}] -> HTTP ${guard.status} (${guard.code})`);
  };

  // Discover existing baseline records (projects, bank accounts, suppliers, loans)
  const projects = await queryRecords(call, appId, targets.fin_projects);
  const bankAccounts = await queryRecords(call, appId, targets.fin_bank_accounts);
  const suppliers = await queryRecords(call, appId, targets.fin_suppliers);
  assert(projects.length >= 1, 'Need at least 1 active fin_projects record');
  assert(bankAccounts.length >= 2, 'Need at least 2 active fin_bank_accounts records');
  assert(suppliers.length >= 1, 'Need at least 1 fin_suppliers record');

  const activeProjects = projects.filter((p) => p.values.projectStatus === 'ACTIVE');
  const proj = activeProjects[0] || projects[0];
  const deptId = proj.values.departmentId || proj.systemValues?.createOrgDeptId || '257b72fd-91e5-4bd7-a1b4-77579c3ce422';
  const activeAccounts = bankAccounts.filter((a) => a.values.accountStatus === 'ACTIVE');
  assert(activeAccounts.length >= 2, 'Need at least 2 ACTIVE bank accounts for internal fund transfer');
  const bankA = activeAccounts[0];
  const bankB = activeAccounts[1];
  const supplier = suppliers[0];

  // =========================================================================
  // SCENARIO 1: Seed Master Data (Budget Subjects, Accounting Periods, Fixed Assets)
  // =========================================================================
  const subjTravelId = await createRecord(call, appId, targets.fin_budget_subjects, {
    subjectCode: `${runTag}-TRV`,
    subjectName: `差旅交通费(${runTag})`,
    subjectCategory: 'TRAVEL',
    defaultControlMode: 'HARD',
    defaultWarningRatio: '80.00',
    subjectStatus: 'ACTIVE',
    description: '刚性控费差旅科目',
  });
  const subjCloudId = await createRecord(call, appId, targets.fin_budget_subjects, {
    subjectCode: `${runTag}-CLD`,
    subjectName: `云资源算力费(${runTag})`,
    subjectCategory: 'IT_CLOUD',
    defaultControlMode: 'HARD',
    defaultWarningRatio: '85.00',
    subjectStatus: 'ACTIVE',
    description: '刚性控费IT云服务科目',
  });
  const subjHospId = await createRecord(call, appId, targets.fin_budget_subjects, {
    subjectCode: `${runTag}-HSP`,
    subjectName: `业务招待费(${runTag})`,
    subjectCategory: 'MARKETING',
    defaultControlMode: 'WARN',
    defaultWarningRatio: '80.00',
    subjectStatus: 'ACTIVE',
    description: '柔性预警业务招待科目',
  });
  const subjOfficeId = await createRecord(call, appId, targets.fin_budget_subjects, {
    subjectCode: `${runTag}-OFC`,
    subjectName: `办公行政费(${runTag})`,
    subjectCategory: 'OPEX',
    defaultControlMode: 'HARD',
    defaultWarningRatio: '80.00',
    subjectStatus: 'ACTIVE',
    description: '刚性控费日常办公科目',
  });

  const periodNovId = await createRecord(call, appId, targets.fin_accounting_periods, {
    periodCode: `${runTag}-2026-11`,
    periodName: `2026年11月(${runTag})`,
    fiscalYear: 2026,
    fiscalMonth: 11,
    startDate: '2026-11-01',
    endDate: '2026-11-30',
    periodStatus: 'OPEN',
    remark: '用于结账锁期全链路验证',
  });
  const periodDecId = await createRecord(call, appId, targets.fin_accounting_periods, {
    periodCode: `${runTag}-2026-12`,
    periodName: `2026年12月(${runTag})`,
    fiscalYear: 2026,
    fiscalMonth: 12,
    startDate: '2026-12-01',
    endDate: '2026-12-31',
    periodStatus: 'OPEN',
    remark: '当前开账会计期间',
  });

  const asset1Id = await createRecord(call, appId, targets.fin_fixed_assets, {
    assetName: `AI训练GPU服务器集群(${runTag})`,
    assetCategory: 'SERVER_IT',
    purchaseDate: '2026-01-15',
    originalValue: '120000.00',
    residualRate: '5.00',
    usefulLifeMonths: 36,
    accumulatedDepreciation: '0.00',
    assetStatus: 'IN_USE',
    remark: '研发中心机房A01',
  });
  const asset2Id = await createRecord(call, appId, targets.fin_fixed_assets, {
    assetName: `高精测试示波器(${runTag})`,
    assetCategory: 'MACHINERY',
    purchaseDate: '2026-02-01',
    originalValue: '60000.00',
    residualRate: '5.00',
    usefulLifeMonths: 60,
    accumulatedDepreciation: '0.00',
    assetStatus: 'IN_USE',
    remark: '硬件实验室',
  });
  const assetScrappedId = await createRecord(call, appId, targets.fin_fixed_assets, {
    assetName: `已报废旧办公主机(${runTag})`,
    assetCategory: 'OFFICE_EQUIP',
    purchaseDate: '2022-01-01',
    originalValue: '10000.00',
    residualRate: '5.00',
    usefulLifeMonths: 36,
    accumulatedDepreciation: '9500.00',
    assetStatus: 'SCRAPPED',
    remark: '已报废用于负向折旧拦截验证',
  });

  recordScenario('S01', '基础档案初始化（预算科目、会计期间、固定资产卡片）', {
    subjects: [subjTravelId, subjCloudId, subjHospId, subjOfficeId],
    periods: {nov: periodNovId, dec: periodDecId},
    assets: {gpu: asset1Id, scope: asset2Id, scrapped: assetScrappedId},
  });

  // =========================================================================
  // SCENARIO 2: Budget Plan Fan-Out CREATE_RECEIPT -> 4 Budget Ledgers
  // =========================================================================
  const planSub = await submitWorkflow(
    call,
    appId,
    targets.fin_budget_plans,
    workflows.fin_budget_plans,
    `2026年第四季度部门全面预算编制(${runTag})`,
    {
      planTitle: `2026Q4全面预算编制(${runTag})`,
      fiscalYear: '2026',
      periodStart: '2026-10-01',
      periodEnd: '2026-12-31',
      projectId: proj.id,
      remark: '验证明细行批量扇出自动生成4条预算执行台账',
      planItems: [
        {values: {subjectId: subjTravelId, ledgerName: `差旅费台账(${runTag})`, controlMode: 'HARD', warningThreshold: '80.00', planAmount: '50000.00', basisNote: 'Q4客户交付差旅'}},
        {values: {subjectId: subjCloudId, ledgerName: `云资源台账(${runTag})`, controlMode: 'HARD', warningThreshold: '85.00', planAmount: '120000.00', basisNote: 'Q4生产与算力云资源'}},
        {values: {subjectId: subjHospId, ledgerName: `业务招待台账(${runTag})`, controlMode: 'WARN', warningThreshold: '80.00', planAmount: '5000.00', basisNote: '柔性预警招待费'}},
        {values: {subjectId: subjOfficeId, ledgerName: `办公费台账(${runTag})`, controlMode: 'HARD', warningThreshold: '80.00', planAmount: '30000.00', basisNote: 'Q4办公行政'}},
      ],
    },
    {totalBudgetAmount: '205000.00'},
  );
  await completeAllTasks(call, planSub.processInstanceId, 'APPROVE', '批准2026Q4预算编制并下达台账');

  const fanOutLedgers = await waitForCondition(async () => {
    const rows = await queryRecords(call, appId, targets.fin_budget_ledgers, {
      operator: 'EQUALS',
      fieldId: 'sourcePlanId',
      values: [planSub.recordId],
      children: [],
    });
    return rows.length === 4 ? rows : null;
  }, '4 fan-out budget ledgers generated from budget plan');

  const ledgerBySubj = new Map(fanOutLedgers.map((r) => [r.values.subjectId, r]));
  const ledgerTravel = ledgerBySubj.get(subjTravelId);
  const ledgerCloud = ledgerBySubj.get(subjCloudId);
  const ledgerHosp = ledgerBySubj.get(subjHospId);
  const ledgerOffice = ledgerBySubj.get(subjOfficeId);
  assert(ledgerTravel && ledgerCloud && ledgerHosp && ledgerOffice, 'All 4 fan-out ledgers must exist');
  closeTo(ledgerTravel.values.availableBudget, 50000, 'Travel ledger initial availableBudget');
  closeTo(ledgerCloud.values.availableBudget, 120000, 'Cloud ledger initial availableBudget');

  // Also create 1 FROZEN ledger for negative guard proof
  const subjFrozenId = await createRecord(call, appId, targets.fin_budget_subjects, {
    subjectCode: `${runTag}-FRZ`,
    subjectName: `冻结测试科目(${runTag})`,
    subjectCategory: 'OPEX',
    defaultControlMode: 'HARD',
    defaultWarningRatio: '80.00',
    subjectStatus: 'ACTIVE',
  });
  const frozenLedgerId = await createRecord(call, appId, targets.fin_budget_ledgers, {
    ledgerName: `已冻结台账(${runTag})`,
    fiscalYear: '2026',
    periodStart: '2026-10-01',
    periodEnd: '2026-12-31',
    subjectId: subjFrozenId,
    controlMode: 'HARD',
    warningThreshold: '80.00',
    initialBudget: '20000.00',
    adjustedAmount: '0.00',
    reservedAmount: '0.00',
    executedAmount: '0.00',
    ledgerStatus: 'FROZEN',
  });

  recordScenario('S02', '预算编制审批通过后明细扇出自动生成4条预算执行台账', {
    planSubmissionId: planSub.id,
    planRecordId: planSub.recordId,
    generatedLedgerIds: fanOutLedgers.map((r) => r.id),
  });

  // =========================================================================
  // SCENARIO 3: Budget Transfer & Increase (Negative Overrun + Same-Ledger Guard + SUBMITTED Reserve + Approved Bidirectional Writeback)
  // =========================================================================
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_budget_transfers,
      workflows.fin_budget_transfers,
      {
        transferTitle: '超额调出负向测试',
        accountingPeriodId: periodDecId,
        adjustType: 'TRANSFER',
        sourceLedgerId: ledgerTravel.id,
        targetLedgerId: ledgerCloud.id,
        adjustAmount: '999999.00',
        reason: '测试超过调出方可用余额必须硬拦',
      },
      '不能超过调出预算台账当前可用余额',
      '预算调剂超额调出拦截',
    ),
  );
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_budget_transfers,
      workflows.fin_budget_transfers,
      {
        transferTitle: '同台账调剂负向测试',
        accountingPeriodId: periodDecId,
        adjustType: 'TRANSFER',
        sourceLedgerId: ledgerCloud.id,
        targetLedgerId: ledgerCloud.id,
        adjustAmount: '1000.00',
        reason: '测试同台账自调剂拦截',
      },
      '不能为同一预算台账',
      '预算同台账自调剂拦截',
    ),
  );

  // Positive TRANSFER: move 20,000 from Cloud (120k -> 100k) to Travel (50k -> 70k)
  const trfSub = await submitWorkflow(
    call,
    appId,
    targets.fin_budget_transfers,
    workflows.fin_budget_transfers,
    `云资源向差旅调剂20000(${runTag})`,
    {
      transferTitle: `云资源调剂2万元至差旅(${runTag})`,
      accountingPeriodId: periodDecId,
      adjustType: 'TRANSFER',
      sourceLedgerId: ledgerCloud.id,
      targetLedgerId: ledgerTravel.id,
      adjustAmount: '20000.00',
      reason: 'Q4客户现场交付增多，从云资源结余调剂至差旅预算',
    },
    {adjustAmount: '20000.00'},
  );
  // Verify SUBMITTED pre-reserve on Cloud ledger!
  await waitForCondition(async () => {
    const c = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerCloud.id);
    return Math.abs(num(c.values.reservedAmount) - 20000) < 0.01 ? c : null;
  }, 'Cloud ledger reservedAmount == 20000 on SUBMITTED');

  await completeAllTasks(call, trfSub.processInstanceId, 'APPROVE', '同意跨科目预算调剂');

  const [cloudAfterTrf, travelAfterTrf] = await waitForCondition(async () => {
    const c = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerCloud.id);
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    if (
      Math.abs(num(c.values.reservedAmount)) < 0.01 &&
      Math.abs(num(c.values.effectiveBudget) - 100000) < 0.01 &&
      Math.abs(num(t.values.effectiveBudget) - 70000) < 0.01
    ) {
      return [c, t];
    }
    return null;
  }, 'Bidirectional budget transfer completion (Cloud=100k, Travel=70k, reserved=0)');

  // Positive INCREASE: add 10,000 to Office (30k -> 40k)
  const incSub = await submitWorkflow(
    call,
    appId,
    targets.fin_budget_transfers,
    workflows.fin_budget_transfers,
    `办公费预算追加10000(${runTag})`,
    {
      transferTitle: `办公费追加1万元(${runTag})`,
      accountingPeriodId: periodDecId,
      adjustType: 'INCREASE',
      targetLedgerId: ledgerOffice.id,
      adjustAmount: '10000.00',
      reason: '年底扩编增补工位与耗材预算',
    },
    {adjustAmount: '10000.00'},
  );
  await completeAllTasks(call, incSub.processInstanceId, 'APPROVE', '同意追加办公费预算');
  await waitForCondition(async () => {
    const o = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerOffice.id);
    return Math.abs(num(o.values.effectiveBudget) - 40000) < 0.01 ? o : null;
  }, 'Office ledger effectiveBudget == 40000 after INCREASE');

  recordScenario('S03', '预算跨科目调剂与追加（SUBMITTED预占 + 双向回写 + 余额守恒）', {
    transferSubmissionId: trfSub.id,
    increaseSubmissionId: incSub.id,
    cloudEffective: cloudAfterTrf.values.effectiveBudget,
    travelEffective: travelAfterTrf.values.effectiveBudget,
  });

  // =========================================================================
  // SCENARIO 4: Expense Pre-Approval (SUBMITTED Reserve -> REJECT Release + APPROVE Lock Quota)
  // =========================================================================
  const preRejectSub = await submitWorkflow(
    call,
    appId,
    targets.fin_expense_preapprovals,
    workflows.fin_expense_preapprovals,
    `事前差旅申请-驳回释放验证(${runTag})`,
    {
      subject: `北京峰会事前申请(驳回释放验证 ${runTag})`,
      accountingPeriodId: periodDecId,
      projectId: proj.id,
      budgetLedgerId: ledgerTravel.id,
      estimatedAmount: '8000.00',
      expectedSpendDate: '2026-12-20',
      businessReason: '验证提交即预占、驳回即释放预算闭环',
    },
    {estimatedAmount: '8000.00'},
  );
  await waitForCondition(async () => {
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    return Math.abs(num(t.values.reservedAmount) - 8000) < 0.01 ? t : null;
  }, 'Travel ledger reservedAmount == 8000 on preapproval SUBMITTED');

  await completeAllTasks(call, preRejectSub.processInstanceId, 'REJECT', '活动延期，驳回并释放预占预算');
  await waitForCondition(async () => {
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    return Math.abs(num(t.values.reservedAmount)) < 0.01 ? t : null;
  }, 'Travel ledger reservedAmount == 0 after preapproval REJECT');

  // Positive Approved Pre-Approval: 10,000 on Travel ledger (locks 10,000 reservation)
  const preApproveSub = await submitWorkflow(
    call,
    appId,
    targets.fin_expense_preapprovals,
    workflows.fin_expense_preapprovals,
    `华东客户驻场差旅事前申请(${runTag})`,
    {
      subject: `华东大客户驻场差旅事前核准(${runTag})`,
      accountingPeriodId: periodDecId,
      projectId: proj.id,
      budgetLedgerId: ledgerTravel.id,
      estimatedAmount: '10000.00',
      expectedSpendDate: '2026-12-22',
      businessReason: '华东大客户上线驻场差旅机酒费用',
    },
    {estimatedAmount: '10000.00'},
  );
  await waitForCondition(async () => {
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    return Math.abs(num(t.values.reservedAmount) - 10000) < 0.01 ? t : null;
  }, 'Travel ledger reservedAmount == 10000 on approved preapproval SUBMITTED');
  await completeAllTasks(call, preApproveSub.processInstanceId, 'APPROVE', '核准事前差旅额度');
  await waitForCondition(async () => {
    const p = await getRecord(call, appId, targets.fin_expense_preapprovals, preApproveSub.recordId);
    return p.values.approvalStatus === 'APPROVED' ? p : null;
  }, 'Preapproval status == APPROVED');

  recordScenario('S04', '事前费用申请（SUBMITTED预占 + 驳回即时释放 + 审批锁定额度）', {
    rejectedSubmissionId: preRejectSub.id,
    approvedSubmissionId: preApproveSub.id,
    approvedPreapprovalRecordId: preApproveSub.recordId,
  });

  // =========================================================================
  // SCENARIO 5: Multi-Line Expense Claims (Split-Row Hard Overrun Block + Frozen Ledger Block + Withdraw Release + Preapproval Consume + Soft-Control WARN)
  // =========================================================================
  // Negative Guard A: Split 2 rows of 35,000 + 35,000 = 70,000 targeting Travel ledger (available = 70k - 10k reserved = 60k) -> MUST BLOCK!
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_expense_claims,
      workflows.fin_expense_claims,
      {
        expenseSubject: '拆单规避刚性预算上限负向测试',
        claimantId: currentUserId,
        departmentId: deptId,
        projectId: proj.id,
        accountingPeriodId: periodDecId,
        expenseType: 'TRAINING',
        offsetLoanAmount: '0.00',
        payeeName: '测试员工',
        payeeAccount: '6222020200001234567',
        expenseItems: [
          {values: {expenseDate: '2026-12-10', category: 'TRANSPORT', invoiceNo: 'INV-SPLIT-1', lineAmount: '35000.00', description: '拆单行1', budgetLedgerId: ledgerTravel.id}},
          {values: {expenseDate: '2026-12-11', category: 'HOTEL', invoiceNo: 'INV-SPLIT-2', lineAmount: '35000.00', description: '拆单行2', budgetLedgerId: ledgerTravel.id}},
        ],
      },
      '超出当前可用余额',
      '多行拆单汇总超刚性预算硬拦',
    ),
  );

  // Negative Guard B: Targeting FROZEN budget ledger -> MUST BLOCK via detail RELATION_MATCH!
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_expense_claims,
      workflows.fin_expense_claims,
      {
        expenseSubject: '冻结预算台账提交负向测试',
        claimantId: currentUserId,
        departmentId: deptId,
        projectId: proj.id,
        accountingPeriodId: periodDecId,
        expenseType: 'OFFICE',
        offsetLoanAmount: '0.00',
        payeeName: '测试员工',
        payeeAccount: '6222020200001234567',
        expenseItems: [
          {values: {expenseDate: '2026-12-10', category: 'OFFICE', invoiceNo: 'INV-FRZ-1', lineAmount: '500.00', description: '命中冻结台账', budgetLedgerId: frozenLedgerId}},
        ],
      },
      '已冻结或关闭',
      '明细引用冻结预算台账拦截',
    ),
  );

  // Positive Withdraw Test: Multi-subject claim (Office 3,000 + Travel 2,000) -> SUBMITTED batch reserves BOTH -> WITHDRAW releases BOTH!
  const expWithdrawSub = await submitWorkflow(
    call,
    appId,
    targets.fin_expense_claims,
    workflows.fin_expense_claims,
    `多科目报销-撤回释放验证(${runTag})`,
    {
      expenseSubject: `多科目报销撤回验证(${runTag})`,
      claimantId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      accountingPeriodId: periodDecId,
      expenseType: 'OTHER',
      offsetLoanAmount: '0.00',
      payeeName: '赵一帆',
      payeeAccount: '6222020200001234567',
      expenseItems: [
        {values: {expenseDate: '2026-12-12', category: 'OFFICE', invoiceNo: 'INV-W1', lineAmount: '3000.00', description: '办公采购', budgetLedgerId: ledgerOffice.id}},
        {values: {expenseDate: '2026-12-12', category: 'TRANSPORT', invoiceNo: 'INV-W2', lineAmount: '2000.00', description: '市内交通', budgetLedgerId: ledgerTravel.id}},
      ],
    },
    {totalAmount: '5000.00'},
  );
  await waitForCondition(async () => {
    const o = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerOffice.id);
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    return Math.abs(num(o.values.reservedAmount) - 3000) < 0.01 && Math.abs(num(t.values.reservedAmount) - 12000) < 0.01;
  }, 'Multi-ledger batch reserve on expense SUBMITTED (Office=3k, Travel=12k)');

  await completeAllTasks(call, expWithdrawSub.processInstanceId, 'WITHDRAW', '附件补传，撤回重提');
  await waitForCondition(async () => {
    const o = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerOffice.id);
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    return Math.abs(num(o.values.reservedAmount)) < 0.01 && Math.abs(num(t.values.reservedAmount) - 10000) < 0.01;
  }, 'Multi-ledger batch release on expense WITHDRAWN (Office=0, Travel=10k)');

  // Positive Approve Claim #1: Linked to Approved Preapproval (6,000 <= 10,000) -> consumes preapproval & moves 6,000 from reserved -> executed!
  const expPreApproveClaimSub = await submitWorkflow(
    call,
    appId,
    targets.fin_expense_claims,
    workflows.fin_expense_claims,
    `华东驻场事前核销报销单(${runTag})`,
    {
      expenseSubject: `华东驻场机酒核销报销(${runTag})`,
      claimantId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      accountingPeriodId: periodDecId,
      preapprovalId: preApproveSub.recordId,
      expenseType: 'OTHER',
      offsetLoanAmount: '0.00',
      payeeName: '赵一帆',
      payeeAccount: '6222020200001234567',
      expenseItems: [
        {values: {expenseDate: '2026-12-14', category: 'TRANSPORT', invoiceNo: 'INV-PRE-1', lineAmount: '2500.00', description: '往返机票', budgetLedgerId: ledgerTravel.id}},
        {values: {expenseDate: '2026-12-15', category: 'HOTEL', invoiceNo: 'INV-PRE-2', lineAmount: '3500.00', description: '驻场住宿', budgetLedgerId: ledgerTravel.id}},
      ],
    },
    {totalAmount: '6000.00'},
  );
  await completeAllTasks(call, expPreApproveClaimSub.processInstanceId, 'APPROVE', '核对票据无误，同意核销事前申请并报销');

  await waitForCondition(async () => {
    const t = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerTravel.id);
    const p = await getRecord(call, appId, targets.fin_expense_preapprovals, preApproveSub.recordId);
    return (
      Math.abs(num(t.values.reservedAmount) - 4000) < 0.01 &&
      Math.abs(num(t.values.executedAmount) - 6000) < 0.01 &&
      Math.abs(num(p.values.consumedAmount) - 6000) < 0.01 &&
      Math.abs(num(p.values.remainingQuota) - 4000) < 0.01
    );
  }, 'Preapproval claim reconciliation (Travel reserved=4k, executed=6k, preapproval remaining=4k)');

  // Positive Approve Claim #2: Soft-Control WARN line exceeding 5,000 budget (6,500 > 5,000 allowed for WARN!)
  const expWarnSub = await submitWorkflow(
    call,
    appId,
    targets.fin_expense_claims,
    workflows.fin_expense_claims,
    `柔性预警超预算客户招待报销(${runTag})`,
    {
      expenseSubject: `战略客户签约招待(柔性预警放行 ${runTag})`,
      claimantId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      accountingPeriodId: periodDecId,
      expenseType: 'HOSPITALITY',
      offsetLoanAmount: '0.00',
      payeeName: '顾长风',
      payeeAccount: '6222020200009998888',
      expenseItems: [
        {values: {expenseDate: '2026-12-15', category: 'MEALS', invoiceNo: 'INV-WARN-1', lineAmount: '6500.00', description: '战略客户晚宴', budgetLedgerId: ledgerHosp.id}},
      ],
    },
    {totalAmount: '6500.00'},
  );
  await completeAllTasks(call, expWarnSub.processInstanceId, 'APPROVE', '柔性预警特批放行');
  await waitForCondition(async () => {
    const h = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerHosp.id);
    return Math.abs(num(h.values.executedAmount) - 6500) < 0.01 && Math.abs(num(h.values.reservedAmount)) < 0.01;
  }, 'Soft-control WARN ledger executed == 6500 (130% execution rate)');

  recordScenario('S05', '费用报销全场景闭环（拆单硬拦 + 冻结拦截 + 撤回释放 + 事前核销 + 柔性预警放行）', {
    withdrawSubmissionId: expWithdrawSub.id,
    preapprovalClaimSubmissionId: expPreApproveClaimSub.id,
    softWarnClaimSubmissionId: expWarnSub.id,
  });

  // =========================================================================
  // SCENARIO 6: Purchase Request & Payment Request Budget Integration
  // =========================================================================
  const poSub = await submitWorkflow(
    call,
    appId,
    targets.fin_purchase_requests,
    workflows.fin_purchase_requests,
    `云服务器续费采购申请(${runTag})`,
    {
      purchaseSubject: `生产集群云服务器续费(${runTag})`,
      applicantId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      supplierId: supplier.id,
      budgetLedgerId: ledgerCloud.id,
      expectedDeliveryDate: '2026-12-25',
      reason: '保障线上业务高可用算力资源',
      purchaseItems: [
        {values: {itemName: 'GPU计算节点包年', spec: 'A100-80G', quantity: '2', unitPrice: '15000.00', notes: '云资源续费'}},
      ],
    },
    {purchaseTotal: '30000.00'},
  );
  await waitForCondition(async () => {
    const c = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerCloud.id);
    return Math.abs(num(c.values.reservedAmount) - 30000) < 0.01;
  }, 'Cloud ledger reservedAmount == 30000 on Purchase Request SUBMITTED');
  await completeAllTasks(call, poSub.processInstanceId, 'APPROVE', '批准云资源采购');
  await waitForCondition(async () => {
    const c = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerCloud.id);
    return Math.abs(num(c.values.reservedAmount)) < 0.01 && Math.abs(num(c.values.executedAmount) - 30000) < 0.01;
  }, 'Cloud ledger executedAmount == 30000 after Purchase Request APPROVED');

  const paySub = await submitWorkflow(
    call,
    appId,
    targets.fin_payment_requests,
    workflows.fin_payment_requests,
    `办公设备款项支付申请(${runTag})`,
    {
      paymentSubject: `办公设备尾款支付(${runTag})`,
      applicantId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      supplierId: supplier.id,
      bankAccountId: bankA.id,
      accountingPeriodId: periodDecId,
      budgetLedgerId: ledgerOffice.id,
      paymentMethod: 'CORPORATE_TRANSFER',
      remark: '绑定办公费预算台账与开账会计期间',
      paymentItems: [
        {values: {stageName: '验收尾款', invoiceNo: `INV-PAY-${runTag}`, lineAmount: '8000.00', notes: '办公设备采购款'}},
      ],
    },
    {paymentTotal: '8000.00'},
  );
  await waitForCondition(async () => {
    const o = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerOffice.id);
    return Math.abs(num(o.values.reservedAmount) - 8000) < 0.01;
  }, 'Office ledger reservedAmount == 8000 on Payment Request SUBMITTED');
  await completeAllTasks(call, paySub.processInstanceId, 'APPROVE', '批准对公付款并核销办公预算');
  await waitForCondition(async () => {
    const o = await getRecord(call, appId, targets.fin_budget_ledgers, ledgerOffice.id);
    return Math.abs(num(o.values.reservedAmount)) < 0.01 && Math.abs(num(o.values.executedAmount) - 8000) < 0.01;
  }, 'Office ledger executedAmount == 8000 after Payment Request APPROVED');

  recordScenario('S06', '采购申请与对公付款预算全闭环（SUBMITTED预占 -> APPROVED释放并计入执行）', {
    purchaseSubmissionId: poSub.id,
    paymentSubmissionId: paySub.id,
  });

  // =========================================================================
  // SCENARIO 7: Employee Loan Disbursement -> Repayment (Over-Repay Block + Loan Auto-Settled + Bank Inflow + Bank Tx)
  // =========================================================================
  const allWfsResp = await call('/workflow/definitions?page=0&size=200');
  const allWfs = allWfsResp?.content || allWfsResp || [];
  let loanWf = null;
  for (const w of allWfs) {
    if ((w.key || w.definitionKey || '').includes('loan') && !(w.key || w.definitionKey || '').includes('repayment')) {
      const wd = await call(`/workflow/definitions/${w.id}`);
      const ver = wd.versions?.[0]?.version ?? wd.definition?.publishedVersion ?? 1;
      loanWf = {definitionId: w.id, definitionVersion: ver};
      break;
    }
  }
  assert(loanWf, 'Existing loan approval workflow not found');
  const loanSub = await submitWorkflow(
    call,
    appId,
    targets.fin_loan_requests,
    loanWf,
    `备用金借款申请(${runTag})`,
    {
      loanSubject: `备用金测试借款(${runTag})`,
      borrowerId: currentUserId,
      departmentId: deptId,
      projectId: proj.id,
      loanAmount: '4000.00',
      expectedRepayDate: '2026-12-30',
      payeeBank: '招商银行北京分行',
      payeeAccount: '6225880100001111',
      remark: '用于员工借款放款与还款全链路核销测试',
    },
  );
  await completeAllTasks(call, loanSub.processInstanceId, 'APPROVE', '批准员工备用金借款并放款');
  const disbursedLoanId = loanSub.recordId;
  await waitForCondition(async () => {
    const l = await getRecord(call, appId, targets.fin_loan_requests, disbursedLoanId);
    return l.values.loanStatus === 'DISBURSED' ? l : null;
  }, 'Loan request approved and transitioned to DISBURSED');

  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_loan_repayments,
      workflows.fin_loan_repayments,
      {
        accountingPeriodId: periodDecId,
        loanId: disbursedLoanId,
        bankAccountId: bankA.id,
        repaymentAmount: '5000.00',
        repaymentDate: '2026-12-16',
        payerName: '赵一帆',
      },
      '不能超过借款单待核销余额',
      '员工还款超借款余额拦截',
    ),
  );

  const bankABeforeRepay = num((await getRecord(call, appId, targets.fin_bank_accounts, bankA.id)).values.currentBalance);
  const repaySub = await submitWorkflow(
    call,
    appId,
    targets.fin_loan_repayments,
    workflows.fin_loan_repayments,
    `备用金全额还款核销(${runTag})`,
    {
      accountingPeriodId: periodDecId,
      loanId: disbursedLoanId,
      bankAccountId: bankA.id,
      repaymentAmount: '4000.00',
      repaymentDate: '2026-12-16',
      payerName: '赵一帆',
      bankReceiptRef: `RCPT-${runTag}`,
      remark: '备用金全额退回公司基本户',
    },
    {repaymentAmount: '4000.00'},
  );
  await completeAllTasks(call, repaySub.processInstanceId, 'APPROVE', '出纳核实银行已收款，准予结清借款');

  await waitForCondition(async () => {
    const l = await getRecord(call, appId, targets.fin_loan_requests, disbursedLoanId);
    const a = await getRecord(call, appId, targets.fin_bank_accounts, bankA.id);
    return (
      l.values.loanStatus === 'SETTLED' &&
      Math.abs(num(l.values.unsettledBalance)) < 0.01 &&
      Math.abs(num(a.values.currentBalance) - (bankABeforeRepay + 4000)) < 0.01
    );
  }, 'Loan auto-SETTLED and bankA credited +4000');

  recordScenario('S07', '员工还款核销闭环（超额拦截 + 借款自动结清 + 对公账户入账 + 银行流水）', {
    loanId: disbursedLoanId,
    repaymentSubmissionId: repaySub.id,
  });

  // =========================================================================
  // SCENARIO 8: Internal Fund Transfer (Same-Account Block + Over-Balance Block + Dual Account Atomic Move + 2 Bank Txs)
  // =========================================================================
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_fund_transfers,
      workflows.fin_fund_transfers,
      {
        transferPurpose: '同账户自转负向测试',
        accountingPeriodId: periodDecId,
        fromAccountId: bankA.id,
        toAccountId: bankA.id,
        transferAmount: '1000.00',
        transferDate: '2026-12-16',
      },
      '转出账户与转入账户不能相同',
      '内部调拨同账户拦截',
    ),
  );
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_fund_transfers,
      workflows.fin_fund_transfers,
      {
        transferPurpose: '超余额调拨负向测试',
        accountingPeriodId: periodDecId,
        fromAccountId: bankA.id,
        toAccountId: bankB.id,
        transferAmount: '999999999.00',
        transferDate: '2026-12-16',
      },
      '不能超过转出账户当前可用余额',
      '内部调拨超余额拦截',
    ),
  );

  const aBeforeFtr = num((await getRecord(call, appId, targets.fin_bank_accounts, bankA.id)).values.currentBalance);
  const bBeforeFtr = num((await getRecord(call, appId, targets.fin_bank_accounts, bankB.id)).values.currentBalance);
  const ftrSub = await submitWorkflow(
    call,
    appId,
    targets.fin_fund_transfers,
    workflows.fin_fund_transfers,
    `基本户向一般户内部调拨50000(${runTag})`,
    {
      transferPurpose: `备付年终薪酬及税款资金调拨(${runTag})`,
      accountingPeriodId: periodDecId,
      fromAccountId: bankA.id,
      toAccountId: bankB.id,
      transferAmount: '50000.00',
      transferDate: '2026-12-16',
      remark: '公司内部账户资金统筹调拨',
    },
    {transferAmount: '50000.00'},
  );
  await completeAllTasks(call, ftrSub.processInstanceId, 'APPROVE', '批准内部资金调拨');
  await waitForCondition(async () => {
    const a = await getRecord(call, appId, targets.fin_bank_accounts, bankA.id);
    const b = await getRecord(call, appId, targets.fin_bank_accounts, bankB.id);
    return (
      Math.abs(num(a.values.currentBalance) - (aBeforeFtr - 50000)) < 0.01 &&
      Math.abs(num(b.values.currentBalance) - (bBeforeFtr + 50000)) < 0.01
    );
  }, 'Internal fund transfer dual-account balance reconciliation');

  recordScenario('S08', '内部资金调拨闭环（同户拦截 + 超额拦截 + 双账户原子划转 + 一出一入流水）', {
    fundTransferSubmissionId: ftrSub.id,
    amount: 50000,
  });

  // =========================================================================
  // SCENARIO 9: Supplier Monthly Statement -> Auto-Create AP Bill
  // =========================================================================
  const sstTitle = `供应商12月对账单(${runTag})`;
  const sstSub = await submitWorkflow(
    call,
    appId,
    targets.fin_supplier_statements,
    workflows.fin_supplier_statements,
    sstTitle,
    {
      statementTitle: sstTitle,
      accountingPeriodId: periodDecId,
      supplierId: supplier.id,
      projectId: proj.id,
      dueDate: '2027-01-15',
      remark: '核对无误，审批后自动转应付账单',
      statementItems: [
        {values: {docRefNo: `GRN-${runTag}-1`, deliveryDate: '2026-12-05', itemSummary: '企业级交换机', lineAmount: '18000.00'}},
        {values: {docRefNo: `GRN-${runTag}-2`, deliveryDate: '2026-12-12', itemSummary: '光纤模块与布线服务', lineAmount: '7000.00'}},
      ],
    },
    {statementTotal: '25000.00'},
  );
  await completeAllTasks(call, sstSub.processInstanceId, 'APPROVE', '确认供应商对账单并自动生成应付账单');
  const createdAp = await waitForCondition(async () => {
    const rows = await queryRecords(call, appId, targets.fin_ap_bills, {
      operator: 'EQUALS',
      fieldId: 'title',
      values: [sstTitle],
      children: [],
    });
    return rows[0] || null;
  }, 'Auto-created AP bill from supplier statement');
  closeTo(createdAp.values.payableAmount, 25000, 'Created AP bill payableAmount');

  recordScenario('S09', '供应商月度对账单自动转应付账单', {
    statementSubmissionId: sstSub.id,
    createdApBillId: createdAp.id,
    payableAmount: createdAp.values.payableAmount,
  });

  // =========================================================================
  // SCENARIO 10: Fixed Asset Monthly Depreciation (Scrapped Asset Block + Over-NBV Block + Batch Asset Update + Auto GL Voucher Draft)
  // =========================================================================
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_asset_depreciations,
      workflows.fin_asset_depreciations,
      {
        depreciationTitle: '报废资产计提负向测试',
        accountingPeriodId: periodDecId,
        depreciationDate: '2026-12-31',
        depreciationItems: [
          {values: {assetId: assetScrappedId, currentDepreciation: '100.00', expenseAccountCode: '6602'}},
        ],
      },
      '在用计提',
      '报废固定资产禁止计提折旧拦截',
    ),
  );
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_asset_depreciations,
      workflows.fin_asset_depreciations,
      {
        depreciationTitle: '超净值计提负向测试',
        accountingPeriodId: periodDecId,
        depreciationDate: '2026-12-31',
        depreciationItems: [
          {values: {assetId: asset1Id, currentDepreciation: '999999.00', expenseAccountCode: '6602'}},
        ],
      },
      '不能超过固定资产当前账面净值',
      '超固定资产账面净值折旧拦截',
    ),
  );

  const depTitle = `2026年12月固定资产月度折旧(${runTag})`;
  const depSub = await submitWorkflow(
    call,
    appId,
    targets.fin_asset_depreciations,
    workflows.fin_asset_depreciations,
    depTitle,
    {
      depreciationTitle: depTitle,
      accountingPeriodId: periodDecId,
      depreciationDate: '2026-12-31',
      remark: '批量计提2项在用固定资产12月折旧',
      depreciationItems: [
        {values: {assetId: asset1Id, currentDepreciation: '3166.67', expenseAccountCode: '5301', note: 'GPU集群月折旧'}},
        {values: {assetId: asset2Id, currentDepreciation: '950.00', expenseAccountCode: '6602', note: '示波器月折旧'}},
      ],
    },
    {totalDepreciation: '4116.67'},
  );
  await completeAllTasks(call, depSub.processInstanceId, 'APPROVE', '复核折旧计提无误，批准批量更新资产卡片并生成凭证');

  const [a1After, a2After, depVoucherDraft] = await waitForCondition(async () => {
    const a1 = await getRecord(call, appId, targets.fin_fixed_assets, asset1Id);
    const a2 = await getRecord(call, appId, targets.fin_fixed_assets, asset2Id);
    const vchs = await queryRecords(call, appId, targets.fin_gl_vouchers, {
      operator: 'EQUALS',
      fieldId: 'voucherSummary',
      values: [depTitle],
      children: [],
    });
    if (
      Math.abs(num(a1.values.accumulatedDepreciation) - 3166.67) < 0.01 &&
      Math.abs(num(a2.values.accumulatedDepreciation) - 950.0) < 0.01 &&
      vchs[0]
    ) {
      return [a1, a2, vchs[0]];
    }
    return null;
  }, 'Batch fixed asset depreciation update + draft GL voucher creation');

  recordScenario('S10', '固定资产月度折旧（报废拦截 + 超净值拦截 + 批量回写累计折旧 + 自动生成凭证草稿）', {
    depreciationSubmissionId: depSub.id,
    asset1NetBookValue: a1After.values.netBookValue,
    asset2NetBookValue: a2After.values.netBookValue,
    generatedVoucherDraftId: depVoucherDraft.id,
  });

  // =========================================================================
  // SCENARIO 11: General Ledger Voucher (Unbalanced Debit != Credit Block + Balanced Voucher Approval -> POSTED)
  // =========================================================================
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_gl_vouchers,
      workflows.fin_gl_vouchers,
      {
        voucherWord: 'JI',
        voucherDate: '2026-12-16',
        accountingPeriodId: periodDecId,
        voucherSummary: '借贷不平负向测试凭证',
        entries: [
          {values: {accountCode: '6602', accountName: '管理费用-折旧费', entrySummary: '计提折旧', debitAmount: '4116.67', creditAmount: '0.00'}},
          {values: {accountCode: '1602', accountName: '累计折旧', entrySummary: '计提折旧', debitAmount: '0.00', creditAmount: '4000.00'}},
        ],
      },
      'Calculated aggregate violates its published validation rules',
      '记账凭证借贷不平硬拦',
    ),
  );

  const vchSub = await submitWorkflow(
    call,
    appId,
    targets.fin_gl_vouchers,
    workflows.fin_gl_vouchers,
    `计提12月固定资产折旧记账凭证(${runTag})`,
    {
      voucherWord: 'ZHUAN',
      voucherDate: '2026-12-31',
      accountingPeriodId: periodDecId,
      voucherSummary: `12月固定资产折旧过账凭证(${runTag})`,
      sourceBizNo: depSub.recordId,
      entries: [
        {values: {accountCode: '5301', accountName: '研发支出-折旧费', entrySummary: 'GPU服务器折旧', debitAmount: '3166.67', creditAmount: '0.00'}},
        {values: {accountCode: '6602', accountName: '管理费用-折旧费', entrySummary: '示波器折旧', debitAmount: '950.00', creditAmount: '0.00'}},
        {values: {accountCode: '1602', accountName: '累计折旧', entrySummary: '12月固定资产月度折旧', debitAmount: '0.00', creditAmount: '4116.67'}},
      ],
    },
    {totalDebit: '4116.67'},
  );
  await completeAllTasks(call, vchSub.processInstanceId, 'APPROVE', '借贷平衡且附件齐全，准予过账');
  await waitForCondition(async () => {
    const v = await getRecord(call, appId, targets.fin_gl_vouchers, vchSub.recordId);
    return v.values.voucherStatus === 'POSTED' ? v : null;
  }, 'GL voucher status == POSTED');

  recordScenario('S11', '总账记账凭证闭环（借贷不平硬拦 + 平衡凭证复核自动过账）', {
    voucherSubmissionId: vchSub.id,
    voucherRecordId: vchSub.recordId,
  });

  // =========================================================================
  // SCENARIO 12: Tax Filing & Payment (Bank Deduction + Tax Bank Tx + Auto Tax GL Voucher Draft)
  // =========================================================================
  const bankABeforeTax = num((await getRecord(call, appId, targets.fin_bank_accounts, bankA.id)).values.currentBalance);
  const taxTitle = `2026年12月增值税申报缴款(${runTag})`;
  const taxSub = await submitWorkflow(
    call,
    appId,
    targets.fin_tax_filings,
    workflows.fin_tax_filings,
    taxTitle,
    {
      filingTitle: taxTitle,
      accountingPeriodId: periodDecId,
      taxType: 'VAT',
      taxableRevenue: '300000.00',
      outputTax: '18000.00',
      inputTaxCredit: '5500.00',
      paidTax: '12500.00',
      bankAccountId: bankA.id,
      filingDate: '2026-12-16',
      taxAuthority: '国家税务总局北京市海淀区税务局',
      remark: '增值税申报缴款闭环',
    },
    {paidTax: '12500.00'},
  );
  await completeAllTasks(call, taxSub.processInstanceId, 'APPROVE', '批准增值税申报并扣款');
  const taxVoucherDraft = await waitForCondition(async () => {
    const a = await getRecord(call, appId, targets.fin_bank_accounts, bankA.id);
    const vchs = await queryRecords(call, appId, targets.fin_gl_vouchers, {
      operator: 'EQUALS',
      fieldId: 'voucherSummary',
      values: [taxTitle],
      children: [],
    });
    if (Math.abs(num(a.values.currentBalance) - (bankABeforeTax - 12500)) < 0.01 && vchs[0]) {
      return vchs[0];
    }
    return null;
  }, 'Tax filing bank deduction + draft GL voucher creation');

  recordScenario('S12', '税务申报与缴税闭环（扣减对公账户 + 生成缴税银行流水 + 生成缴税凭证草稿）', {
    taxSubmissionId: taxSub.id,
    paidTax: 12500,
    generatedTaxVoucherDraftId: taxVoucherDraft.id,
  });

  // =========================================================================
  // SCENARIO 13: Monthly Period Closing -> TRUE Accounting Period Lock Proof!
  // =========================================================================
  const closeSub = await submitWorkflow(
    call,
    appId,
    targets.fin_period_closings,
    workflows.fin_period_closings,
    `2026年11月财务月度结账锁期(${runTag})`,
    {
      periodMonth: `2026-11-${runTag.slice(-4)}`,
      accountingPeriodId: periodNovId,
      closingOwnerId: currentUserId,
      bankReconciled: 'YES',
      bankClosingBalance: '500000.00',
      arClosingBalance: '120000.00',
      apClosingBalance: '80000.00',
      netCashFlow: '40000.00',
      auditSummary: '银行、往来、预算与凭证全部核对平衡，申请锁期',
    },
  );
  await completeAllTasks(call, closeSub.processInstanceId, 'APPROVE', '同意2026-11月结账并自动锁定会计期间');
  await waitForCondition(async () => {
    const p = await getRecord(call, appId, targets.fin_accounting_periods, periodNovId);
    return p.values.periodStatus === 'CLOSED' ? p : null;
  }, 'Accounting period 2026-11 auto-flipped to CLOSED');

  // Negative Proof A: Expense claim into CLOSED period 2026-11 -> MUST HARD BLOCK!
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_expense_claims,
      workflows.fin_expense_claims,
      {
        expenseSubject: '向已锁期期间提交报销负向测试',
        claimantId: currentUserId,
        departmentId: deptId,
        projectId: proj.id,
        accountingPeriodId: periodNovId,
        expenseType: 'OFFICE',
        offsetLoanAmount: '0.00',
        payeeName: '赵一帆',
        payeeAccount: '6222020200001234567',
        expenseItems: [
          {values: {expenseDate: '2026-11-28', category: 'OFFICE', invoiceNo: 'INV-LOCK-1', lineAmount: '100.00', description: '补录已锁期费用', budgetLedgerId: ledgerOffice.id}},
        ],
      },
      '已结账锁期',
      '已锁期会计期间阻断费用报销提交',
    ),
  );

  // Negative Proof B: GL Voucher into CLOSED period 2026-11 -> MUST HARD BLOCK!
  recordGuard(
    await expectReject(
      call,
      request,
      appId,
      targets.fin_gl_vouchers,
      workflows.fin_gl_vouchers,
      {
        voucherWord: 'JI',
        voucherDate: '2026-11-29',
        accountingPeriodId: periodNovId,
        voucherSummary: '向已锁期期间补录记账凭证负向测试',
        entries: [
          {values: {accountCode: '6602', accountName: '管理费用', entrySummary: '测试', debitAmount: '100.00', creditAmount: '0.00'}},
          {values: {accountCode: '1002', accountName: '银行存款', entrySummary: '测试', debitAmount: '0.00', creditAmount: '100.00'}},
        ],
      },
      '已结账锁期',
      '已锁期会计期间阻断记账凭证提交',
    ),
  );

  recordScenario('S13', '月度结账真锁期验证（结账审批自动锁期 + 阻断已锁期报销与凭证提交）', {
    closingSubmissionId: closeSub.id,
    lockedPeriodId: periodNovId,
  });

  // =========================================================================
  // SCENARIO 14: Live Analytics Cockpit Evaluation
  // =========================================================================
  const evalResult = await call(`/app/analytics/dashboards/${cockpit.id}/evaluate`, 'POST', {dateRange: 'ALL'});
  const widgetSummary = (evalResult?.widgets || []).map((w) => ({
    widgetId: w.widgetId,
    title: w.title,
    value: w.value ?? null,
    seriesCount: w.items?.length ?? w.series?.length ?? 0,
    error: w.error || null,
  }));
  const failedWidgets = widgetSummary.filter((w) => w.error);
  assert.equal(failedWidgets.length, 0, `Cockpit widgets had errors: ${JSON.stringify(failedWidgets)}`);
  evidence.cockpitEvaluation = {
    dashboardId: cockpit.id,
    code: cockpit.code,
    widgetCount: widgetSummary.length,
    widgets: widgetSummary,
  };
  recordScenario('S14', '全面预算与财务闭环分析驾驶舱实时聚合核验', {
    dashboardId: cockpit.id,
    widgetCount: widgetSummary.length,
  });

  evidence.completedAt = new Date().toISOString();
  evidence.passed = true;

  mkdirSync('doc/verification', {recursive: true});
  writeFileSync(REPORT_JSON, JSON.stringify(evidence, null, 2));
  const md = [
    `# 全面预算与财务全闭环端到端实测验证报告（${runTag}）`,
    '',
    `- **执行时间**：${evidence.startedAt} ~ ${evidence.completedAt}`,
    `- **目标租户**：\`${evidence.tenantId}\``,
    `- **财务应用**：\`${evidence.applicationId}\``,
    `- **通过场景数**：${evidence.scenarios.length} / ${evidence.scenarios.length}`,
    `- **服务端负向硬拦截验证**：${evidence.negativeGuards.length} 项全部拦截生效`,
    '',
    '## 一、端到端留痕业务闭环场景',
    '',
    '| 编号 | 验证场景 | 结果 | 关键留痕记录 |',
    '| --- | --- | --- | --- |',
    ...evidence.scenarios.map(
      (s) => `| ${s.id} | ${s.name} | PASS | \`${JSON.stringify(Object.fromEntries(Object.entries(s).filter(([k]) => !['id', 'name', 'passed'].includes(k))))}\` |`,
    ),
    '',
    '## 二、服务端负向防穿透拦截验证',
    '',
    '| 拦截项 | HTTP 状态 | 错误码 | 服务端提示 |',
    '| --- | --- | --- | --- |',
    ...evidence.negativeGuards.map((g) => `| ${g.label} | ${g.status} | \`${g.code || ''}\` | ${g.message || ''} |`),
    '',
    '## 三、全面预算与财务闭环分析驾驶舱实时指标',
    '',
    '| 卡片ID | 标题 | 指标值 | 分组数 |',
    '| --- | --- | --- | --- |',
    ...widgetSummary.map((w) => `| \`${w.widgetId}\` | ${w.title} | ${w.value ?? '-'} | ${w.seriesCount} |`),
    '',
  ].join('\n');
  writeFileSync(REPORT_MD, md);
  console.log(`\nALL 14 FINANCE SCENARIOS + ${evidence.negativeGuards.length} NEGATIVE GUARDS PASSED!`);
  console.log(`Reports written to ${REPORT_JSON} and ${REPORT_MD}`);
  return evidence;
  } finally {
    for (const origOrg of tempOrgBackups) {
      await client0
        .call('/common/organizations', 'PUT', origOrg)
        .catch((err) => console.warn(`Warning: failed to restore org ${origOrg.name} leaderId: ${err.message}`));
    }
    if (tempOrgBackups.length) {
      console.log(`Restored original leaderId on ${tempOrgBackups.length} organization(s).`);
    }
    if (tempAddedRoleIds.length) {
      await client0
        .call('/common/users/unauthorized', 'POST', {
          userId: currentUserId,
          roleIds: tempAddedRoleIds,
        })
        .catch((err) => console.warn(`Warning: failed to revoke temporary walkthrough roles: ${err.message}`));
      console.log(`Restored original role assignment for ${email} (revoked ${tempAddedRoleIds.length} temporary role(s)).`);
    }
  }
}

if (import.meta.url === `file://${process.argv[1]}`) {
  await runFinanceWalkthrough();
}
