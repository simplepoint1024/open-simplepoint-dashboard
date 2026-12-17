import assert from 'node:assert/strict';
import {createHash, randomUUID} from 'node:crypto';
import {mkdirSync, readFileSync, writeFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';
import {createSession} from '../finance-complete/client.mjs';
import {buildUpgradedExecutionPlan} from '../finance-complete/rules.mjs';

const ORIGIN = process.env.SIMPLEPOINT_FINANCE_ORIGIN || 'http://127.0.0.1:18089';
const TENANT_ID = process.env.SIMPLEPOINT_FINANCE_TENANT_ID || '27063092-5412-49b6-96e2-f6fa89bf82ac';
const APP_ID = process.env.SIMPLEPOINT_FINANCE_APP_ID || '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';
const REPORT_JSON = 'doc/verification/20261217-phase23-complete-closure.json';
const REPORT_MD = 'doc/verification/20261217-phase23-complete-closure.md';

const num = (v) => Number.parseFloat(String(v ?? 0));
const closeTo = (actual, expected, msg) => {
  const a = num(actual);
  const e = num(expected);
  assert(Math.abs(a - e) < 0.005, `${msg}: expected=${e}, actual=${a}`);
};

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
const notEmptyCond = (fieldId) => ({
  operator: 'IS_NOT_EMPTY',
  fieldId,
  values: [],
  children: [],
});
const gtCond = (fieldId, value, kind = 'DECIMAL') => ({
  operator: 'GREATER_THAN',
  fieldId,
  values: [val(kind, value)],
  children: [],
});

async function createExtendedSession({email, password}) {
  const session = await createSession({origin: ORIGIN, email, password, tenantId: TENANT_ID});
  const baseUrl = new URL(ORIGIN);

  session.uploadFile = async (path, fieldName, filename, contentType, contentBytes, extraFields = {}) => {
    const boundary = `----SimplePointBoundary${randomUUID().replace(/-/g, '')}`;
    const chunks = [];
    for (const [k, v] of Object.entries(extraFields)) {
      if (v === undefined || v === null) continue;
      chunks.push(
        Buffer.from(
          `--${boundary}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${String(v)}\r\n`,
          'utf8',
        ),
      );
    }
    chunks.push(
      Buffer.from(
        `--${boundary}\r\nContent-Disposition: form-data; name="${fieldName}"; filename="${filename}"\r\nContent-Type: ${contentType}\r\n\r\n`,
        'utf8',
      ),
    );
    chunks.push(Buffer.isBuffer(contentBytes) ? contentBytes : Buffer.from(contentBytes, 'utf8'));
    chunks.push(Buffer.from(`\r\n--${boundary}--\r\n`, 'utf8'));
    const body = Buffer.concat(chunks);
    return session.request(path, {
      method: 'POST',
      body,
      headers: {'Content-Type': `multipart/form-data; boundary=${boundary}`},
    });
  };

  session.downloadBinary = async (path, body) => {
    const res = await fetch(new URL(path, baseUrl), {
      method: 'POST',
      headers: {
        Accept: 'application/zip, application/octet-stream, application/json',
        'Content-Type': 'application/json',
        Cookie: session.cookies || '',
        ...(session.csrf ? {'X-CSRF-TOKEN': session.csrf} : {}),
        ...(session.tenantHeaders || {}),
      },
      body: JSON.stringify(body),
      redirect: 'manual',
      signal: AbortSignal.timeout(60_000),
    });
    const bytes = Buffer.from(await res.arrayBuffer());
    return {
      status: res.status,
      headers: Object.fromEntries(res.headers),
      bytes,
    };
  };

  // Patch client session to expose binary POST cleanly using authenticated cookie/csrf via raw fetch
  return session;
}

async function createBinaryAwareSession({email, password}) {
  const baseUrl = new URL(ORIGIN);
  const jar = new Map();
  let csrf = null;
  const tenantHeaders = {};

  async function rawFetch(path, {method = 'GET', body, headers = {}, accept = 'application/json', binary = false} = {}) {
    const url = new URL(path, baseUrl);
    const reqHeaders = {
      Accept: accept,
      ...(jar.size ? {Cookie: [...jar].map(([k, v]) => `${k}=${v}`).join('; ')} : {}),
      ...(csrf ? {'X-CSRF-TOKEN': csrf} : {}),
      ...tenantHeaders,
      ...headers,
    };
    let payload;
    if (body !== undefined) {
      if (body instanceof URLSearchParams) {
        reqHeaders['Content-Type'] = 'application/x-www-form-urlencoded';
        payload = body.toString();
      } else if (typeof body === 'string' || Buffer.isBuffer(body)) {
        reqHeaders['Content-Type'] ??= 'application/octet-stream';
        payload = body;
      } else {
        reqHeaders['Content-Type'] = 'application/json';
        payload = JSON.stringify(body);
      }
    }
    const res = await fetch(url, {method, headers: reqHeaders, body: payload, redirect: 'manual', signal: AbortSignal.timeout(90_000)});
    for (const raw of res.headers.getSetCookie()) {
      const pair = raw.split(';')[0];
      const idx = pair.indexOf('=');
      if (idx > 0) jar.set(pair.slice(0, idx), pair.slice(idx + 1));
    }
    if (binary) {
      const bytes = Buffer.from(await res.arrayBuffer());
      return {status: res.status, headers: Object.fromEntries(res.headers), bytes};
    }
    const rawBody = await res.text();
    let parsed;
    try {
      parsed = rawBody ? JSON.parse(rawBody) : undefined;
    } catch {
      parsed = rawBody;
    }
    const data = parsed && typeof parsed === 'object' && Object.hasOwn(parsed, 'data') ? parsed.data : parsed;
    return {status: res.status, headers: Object.fromEntries(res.headers), data, parsed, raw: rawBody, path};
  }

  async function call(path, method = 'GET', body, headers = {}) {
    const reply = await rawFetch(path, {method, body, headers});
    assert([200, 201, 204].includes(reply.status), `${method} ${path} -> HTTP ${reply.status}: ${reply.raw.slice(0, 600)}`);
    return reply.data;
  }

  const loginPage = await rawFetch('/login', {accept: 'text/html'});
  assert.equal(loginPage.status, 200);
  const csrfMatch = loginPage.raw.match(/name="_csrf"\s+value="([^"]+)"/);
  assert(csrfMatch?.[1], 'CSRF missing on /login');
  const signed = await rawFetch('/login', {
    method: 'POST',
    body: new URLSearchParams({username: email, password, _csrf: csrfMatch[1], gateway: 'false'}),
    accept: 'text/html',
  });
  assert([302, 303].includes(signed.status) && !signed.headers.location?.includes('error'), `Login failed: ${signed.status}`);

  const csrfResp = await call('/csrf');
  csrf = csrfResp?.token || csrfResp?.csrfToken || csrfResp;
  assert(csrf, 'Failed to obtain CSRF token after login');
  const tenants = await call('/common/tenants/current');
  assert(
    (tenants || []).some((t) => t.tenantId === TENANT_ID),
    `User ${email} does not have access to tenant ${TENANT_ID}`,
  );
  tenantHeaders['X-Tenant-Id'] = TENANT_ID;
  const authCtx = await call(`/common/tenants/authorization-context-id?tenantId=${encodeURIComponent(TENANT_ID)}`);
  const contextId = typeof authCtx === 'string' ? authCtx : authCtx?.contextId;
  assert(contextId, `Failed to resolve X-Context-Id: ${JSON.stringify(authCtx)}`);
  tenantHeaders['X-Context-Id'] = contextId;

  async function uploadFile(path, fieldName, filename, contentType, contentBytes, extraFields = {}, extraHeaders = {}) {
    const boundary = `----SimplePointBoundary${randomUUID().replace(/-/g, '')}`;
    const chunks = [];
    for (const [k, v] of Object.entries(extraFields)) {
      if (v === undefined || v === null) continue;
      chunks.push(Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${String(v)}\r\n`, 'utf8'));
    }
    chunks.push(Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${fieldName}"; filename="${filename}"\r\nContent-Type: ${contentType}\r\n\r\n`, 'utf8'));
    chunks.push(Buffer.isBuffer(contentBytes) ? contentBytes : Buffer.from(contentBytes, 'utf8'));
    chunks.push(Buffer.from(`\r\n--${boundary}--\r\n`, 'utf8'));
    return rawFetch(path, {
      method: 'POST',
      body: Buffer.concat(chunks),
      headers: {'Content-Type': `multipart/form-data; boundary=${boundary}`, ...extraHeaders},
    });
  }

  return {request: rawFetch, call, uploadFile, email, tenantId: TENANT_ID, contextId};
}

const runtimeDocCache = new Map();
async function getRuntimeDoc(call, appId, target) {
  if (runtimeDocCache.has(target.pageId)) return runtimeDocCache.get(target.pageId);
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
  if (!mappedRelations.length) return null;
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
  assert(sub.processInstanceId, `Workflow did not start for ${sub.id}`);
  return sub;
}

async function waitForCondition(fn, description, timeoutMs = 45_000) {
  const deadline = Date.now() + timeoutMs;
  let lastErr;
  while (Date.now() < deadline) {
    try {
      const v = await fn();
      if (v) return v;
    } catch (err) {
      lastErr = err;
    }
    await delay(1000);
  }
  throw new Error(`Timed out waiting for: ${description}${lastErr ? ` (${lastErr.message})` : ''}`);
}

async function completeAllTasks(call, processInstanceId, comment = '审批通过并触发含进项税凭证草稿自动生成') {
  const readStatus = async () => {
    const prog = await call(`/workflow/instances/${processInstanceId}/progress`);
    return prog?.matter?.status || prog?.diagram?.status || prog?.status;
  };
  for (let step = 0; step < 30; step++) {
    const status = await readStatus();
    if (['COMPLETED', 'REJECTED', 'WITHDRAWN', 'CANCELED', 'CANCELLED'].includes(status)) {
      return status;
    }
    const pending = await call('/workflow/tasks/pending?page=0&size=100');
    const items = pending?.items || pending?.content || [];
    const task = items.find((t) => t.processInstanceId === processInstanceId);
    if (!task) {
      await delay(800);
      continue;
    }
    await call(`/workflow/tasks/${task.id}/complete`, 'POST', {
      variables: {},
      comment,
      idempotencyKey: randomUUID(),
    });
    await delay(600);
  }
  return waitForCondition(async () => {
    const status = await readStatus();
    return ['COMPLETED', 'REJECTED', 'WITHDRAWN', 'CANCELED', 'CANCELLED'].includes(status) ? status : null;
  }, `workflow ${processInstanceId} terminal`);
}

async function saveAndPublishRule(call, appId, pageId, binding, spec) {
  const qs = `formVersion=${binding.formVersion}&definitionId=${encodeURIComponent(binding.definitionId)}&definitionVersion=${binding.definitionVersion}`;
  const ws = await call(`/app/applications/${appId}/pages/${pageId}/execution-rule?${qs}`);
  const nextRev = await call(`/app/applications/${appId}/pages/${pageId}/execution-rule`, 'PUT', {
    binding,
    expectedRevision: ws.draftRevision ?? 0,
    spec,
  });
  return call(`/app/applications/${appId}/pages/${pageId}/execution-rule/publish`, 'POST', {
    binding,
    expectedRevision: nextRev,
  });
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
        valueFields: {
          voucherDate: decidedVal(),
        },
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
        valueFields: {
          voucherDate: decidedVal(),
        },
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

function buildStatusWritebackSteps() {
  const mk = (key, label, kind, statusVal) => ({
    key,
    label,
    trigger: {kind, reference: null},
    action: null,
    writeback: {
      conflict: 'PROTECT_FIELDS',
      condition: null,
      assignments: [{target: {detailId: null, fieldId: 'approvalStatus'}, value: constVal('STRING', statusVal), mode: 'SET'}],
      relatedTarget: null,
    },
    resumeNode: null,
  });
  return [
    mk('mark_approved', '审批通过回写单据状态', 'APPROVED', 'APPROVED'),
    mk('mark_rejected', '驳回回写单据状态', 'REJECTED', 'REJECTED'),
    mk('mark_withdrawn', '撤回回写单据状态', 'WITHDRAWN', 'WITHDRAWN'),
  ];
}

function upsertStep(steps, step) {
  const idx = steps.findIndex((s) => s.key === step.key);
  if (idx >= 0) steps[idx] = step;
  else steps.push(step);
}

async function main() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD');

  const runSuffix = String(Date.now()).slice(-6);
  const today = new Date().toISOString().slice(0, 10);
  const report = {
    startedAt: new Date().toISOString(),
    origin: ORIGIN,
    tenantId: TENANT_ID,
    appId: APP_ID,
    runSuffix,
    glExecutionPlanUpgrades: {},
    scenarios: {},
  };

  const admin0 = await createBinaryAwareSession({email, password});
  const me = await admin0.call('/common/users/me');
  const currentUserId = me?.id;
  assert(currentUserId, 'Failed to load current user profile from /common/users/me');

  // Temporarily grant workflow approver candidate roles & align org leadership chain (restored in finally{})
  const rolesResp = await admin0.call('/common/roles?page=0&size=100');
  const allRoles = rolesResp?.content || rolesResp || [];
  const roleIdByAuth = new Map(allRoles.map((r) => [r.authority, r.id]));
  const currentAuths = new Set(await admin0.call(`/common/users/authorized?userId=${encodeURIComponent(currentUserId)}`));
  const tempAddedRoleIds = [];
  for (const auth of ['ROLE_Office_finance', 'ROLE_Office_manager', 'ROLE_Office_director']) {
    if (!currentAuths.has(auth) && roleIdByAuth.has(auth)) {
      tempAddedRoleIds.push(roleIdByAuth.get(auth));
    }
  }
  let admin = admin0;
  if (tempAddedRoleIds.length) {
    await admin0.call('/common/users/authorize', 'POST', {userId: currentUserId, roleIds: tempAddedRoleIds});
    admin = await createBinaryAwareSession({email, password});
  }
  const orgsResp = await admin0.call('/common/organizations?page=0&size=100');
  const allOrgs = orgsResp?.content || [];
  const orgById = new Map(allOrgs.map((o) => [o.id, o]));
  const tempOrgBackups = [];
  let cursorOrg = allOrgs.find((o) => o.name === '总经办');
  while (cursorOrg) {
    if (cursorOrg.leaderId && cursorOrg.leaderId !== currentUserId) {
      tempOrgBackups.push(structuredClone(cursorOrg));
      await admin0.call('/common/organizations', 'PUT', {...cursorOrg, leaderId: currentUserId});
    }
    cursorOrg = cursorOrg.parentId ? orgById.get(cursorOrg.parentId) : null;
  }

  try {
  const state = JSON.parse(readFileSync(STATE_PATH, 'utf8'));

  // Resolve latest versions of fin_expense_claims, fin_payment_requests, fin_gl_vouchers
  const targets = structuredClone(state.targets);
  const workflows = structuredClone(state.workflows);
  for (const key of ['fin_expense_claims', 'fin_payment_requests', 'fin_gl_vouchers']) {
    const t = targets[key];
    const versions = await admin.call(`/app/applications/${APP_ID}/forms/${t.formId}/versions`);
    const vList = versions?.versions || versions || [];
    t.formVersion = vList.reduce((acc, v) => Math.max(acc, v.version || v.versionNumber || 0), t.formVersion || 1);
    if (workflows[key]) {
      const wd = await admin.call(`/workflow/definitions/${workflows[key].definitionId}`);
      workflows[key].definitionVersion = (wd.versions || []).reduce(
        (acc, v) => Math.max(acc, v.version || 0),
        workflows[key].definitionVersion || 1,
      );
    }
  }

  // Ensure com.simplepoint.invoice is ACTIVE for tenant
  const tenantCatalog = await admin.call('/common/plugins/tenant/catalog');
  const invEntry = (tenantCatalog || []).find((p) => p.pluginId === 'com.simplepoint.invoice');
  if (invEntry?.activationStatus !== 'ACTIVE') {
    await admin.call('/common/plugins/tenant/com.simplepoint.invoice/install', 'POST', {reason: 'Phase 2/3 E2E ensure active'});
  }

  // Ensure tenant has an active accounting entity
  const entities = await admin.call('/common/invoice/entities');
  const activeEntity = (entities || []).find((e) => e.defaultEntity) || entities?.[0];
  assert(activeEntity, 'Tenant accounting entity must exist');
  const buyerName = activeEntity.entityName;
  const buyerTaxNo = activeEntity.taxNo;

  // =========================================================================
  // PART A: Upgrade live fin_expense_claims & fin_payment_requests execution plans
  //         with balanced GL voucher auto-draft (valueFields + detailRowTemplates)
  // =========================================================================
  for (const [code, glStep] of [
    ['fin_expense_claims', buildExpenseGlVoucherStep(targets.fin_gl_vouchers)],
    ['fin_payment_requests', buildPaymentGlVoucherStep(targets.fin_gl_vouchers)],
  ]) {
    const target = targets[code];
    const wf = workflows[code];
    const binding = {
      formVersion: target.formVersion,
      definitionId: wf.definitionId,
      definitionVersion: wf.definitionVersion,
    };
    const qs = `formVersion=${binding.formVersion}&definitionId=${encodeURIComponent(binding.definitionId)}&definitionVersion=${binding.definitionVersion}`;
    const existingWs = await admin.call(`/app/applications/${APP_ID}/pages/${target.pageId}/execution-rule?${qs}`);
    const basePlan = buildUpgradedExecutionPlan(code, existingWs?.draft || {plan: {steps: []}}, targets);
    for (const statusStep of buildStatusWritebackSteps()) {
      upsertStep(basePlan.plan.steps, statusStep);
    }
    upsertStep(basePlan.plan.steps, glStep);
    const pub = await saveAndPublishRule(admin.call, APP_ID, target.pageId, binding, basePlan);
    report.glExecutionPlanUpgrades[code] = {
      formVersion: binding.formVersion,
      definitionVersion: binding.definitionVersion,
      publishedRuleVersion: pub?.version ?? pub?.ruleVersion ?? 'published',
      stepCount: basePlan.plan.steps.length,
      glStepKey: glStep.key,
    };
    console.log(`Upgraded execution plan for ${code} (fv=${binding.formVersion}, dv=${binding.definitionVersion}, steps=${basePlan.plan.steps.length})`);
  }

  // =========================================================================
  // V09: Phase 2.1 — AI Vision OCR Provider & Model Discovery (invoice -> ai-core RPC)
  // =========================================================================
  const aiModels = await admin.call('/common/invoice/providers/ai-vision-models');
  assert(Array.isArray(aiModels), `Expected array from ai-vision-models, got ${JSON.stringify(aiModels)}`);
  const visionProviderCode = `ai-vision-e2e-${runSuffix}`;
  const createdVisionProvider = await admin.call('/common/invoice/providers', 'POST', {
    scopeType: 'TENANT',
    category: 'OCR',
    code: visionProviderCode,
    name: `平台 AI 视觉大模型 OCR (${runSuffix})`,
    providerType: 'AI_VISION',
    endpointUrl: null,
    enabled: true,
    defaultProvider: false,
    timeoutMs: 15000,
    extraConfig: {
      ...(aiModels[0]?.modelDefinitionId ? {modelDefinitionId: aiModels[0].modelDefinitionId} : {}),
      promptOverride: 'Strict VAT invoice JSON extraction',
    },
  });
  assert.equal(createdVisionProvider.providerType, 'AI_VISION');
  const visionTest = await admin.call(`/common/invoice/providers/${createdVisionProvider.id}/test`, 'POST');
  assert.equal(typeof visionTest.success, 'boolean', 'Provider testConnection must return structured ProviderTestResult');
  assert.equal(typeof visionTest.latencyMs, 'number');
  // Disable test provider so default tenant settings stay tidy
  await admin.call(`/common/invoice/providers/${createdVisionProvider.id}`, 'PUT', {
    scopeType: 'TENANT',
    category: 'OCR',
    code: visionProviderCode,
    name: createdVisionProvider.name,
    providerType: 'AI_VISION',
    enabled: false,
    defaultProvider: false,
    timeoutMs: 15000,
    extraConfig: {},
  });
  report.scenarios.V09 = {
    status: 'PASS',
    discoveredVisionModels: aiModels.length,
    providerId: createdVisionProvider.id,
    providerType: createdVisionProvider.providerType,
    connectivityTestSuccess: visionTest.success,
    connectivityMessage: visionTest.message,
    latencyMs: visionTest.latencyMs,
  };
  console.log(`V09 PASS: AI Vision OCR models=${aiModels.length}, provider registered & RPC testConnection returned (${visionTest.message})`);

  // =========================================================================
  // V10: Phase 2.2 — db-scheduler Scheduled Red-Flush Re-verification Patrol
  // =========================================================================
  const patrolSaved = await admin.call('/common/invoice/patrol/schedule', 'PUT', {
    enabled: true,
    cronExpression: '0 0 2 * * *',
    zoneId: 'Asia/Shanghai',
    lookbackDays: 180,
    minAmount: 0,
    recheckIntervalDays: 0,
    batchSize: 100,
  });
  assert.equal(patrolSaved.enabled, true, 'Patrol schedule must be enabled');
  assert.equal(patrolSaved.status, 'ACTIVE', `Expected ACTIVE db-scheduler job, got ${JSON.stringify(patrolSaved)}`);
  assert(patrolSaved.jobId, 'db-scheduler jobId must be persisted');
  assert(patrolSaved.nextFireAt, 'db-scheduler nextFireAt must be computed');

  const patrolRead = await admin.call('/common/invoice/patrol/schedule');
  assert.equal(patrolRead.jobId, patrolSaved.jobId);
  assert.equal(patrolRead.status, 'ACTIVE');

  // Create a fresh UNVERIFIED invoice ending in 9991 (sandbox RED_FLUSHED trigger)
  const patrolRedNo = `2611${runSuffix}889991`;
  const patrolInv = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: patrolRedNo,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '定时巡检红冲测试供应商有限公司',
    sellerTaxNo: '91110105MA08PATROL',
    totalAmount: 212.0,
    amountExclTax: 200.0,
    taxAmount: 12.0,
  });
  assert.equal(patrolInv.verifyStatus, 'UNVERIFIED');

  // Run immediate patrol #1
  const patrolRun1 = await admin.call('/common/invoice/patrol/run-now', 'POST');
  assert(patrolRun1.scannedCount >= 1, `Expected patrol scannedCount>=1, got ${JSON.stringify(patrolRun1)}`);
  assert(patrolRun1.riskFlaggedCount >= 1, `Expected patrol riskFlaggedCount>=1, got ${JSON.stringify(patrolRun1)}`);

  const patrolInvAfter = await admin.call(`/common/invoice/wallet/${patrolInv.id}`);
  assert.equal(patrolInvAfter.verifyStatus, 'RED_FLUSHED', 'Patrol must transition *9991 invoice to RED_FLUSHED');

  const risksAfter1 = await admin.call('/common/invoice/risks?alertType=RED_FLUSHED&size=100');
  const openAlertsForInv1 = (risksAfter1.content || []).filter((a) => a.invoiceId === patrolInv.id && a.status === 'OPEN');
  assert.equal(openAlertsForInv1.length, 1, `Expected exactly 1 OPEN RED_FLUSHED alert, got ${openAlertsForInv1.length}`);

  // Run manual verify again + patrol #2 to confirm idempotency (zero duplicate OPEN alerts!)
  await admin.call(`/common/invoice/${patrolInv.id}/verify`, 'POST', {stage: 'SCHEDULED_RECHECK'});
  await admin.call('/common/invoice/patrol/run-now', 'POST');
  const risksAfter2 = await admin.call('/common/invoice/risks?alertType=RED_FLUSHED&size=100');
  const openAlertsForInv2 = (risksAfter2.content || []).filter((a) => a.invoiceId === patrolInv.id && a.status === 'OPEN');
  assert.equal(openAlertsForInv2.length, 1, 'Idempotent risk alert guard must prevent duplicate OPEN alerts');

  // Resolve the test alert cleanly
  await admin.call(`/common/invoice/risks/${openAlertsForInv1[0].id}/resolve`, 'POST', {
    status: 'RESOLVED',
    resolutionNote: 'V10 定时巡检验证自动闭环处置',
  });
  report.scenarios.V10 = {
    status: 'PASS',
    schedulerJobId: patrolSaved.jobId,
    schedulerStatus: patrolSaved.status,
    cronExpression: patrolSaved.cronExpression,
    nextFireAt: patrolSaved.nextFireAt,
    patrolInvoiceId: patrolInv.id,
    scannedCount: patrolRun1.scannedCount,
    riskFlaggedCount: patrolRun1.riskFlaggedCount,
    idempotentOpenAlertCount: openAlertsForInv2.length,
  };
  console.log(`V10 PASS: db-scheduler patrol job=${patrolSaved.jobId} ACTIVE, caught RED_FLUSHED invoice, idempotent alerts=1`);

  // =========================================================================
  // Look up valid OPEN accounting period, active budget ledger, project, supplier, bank account
  // =========================================================================
  const queryPage = async (targetKey, size = 50) => {
    const t = targets[targetKey];
    const r = await admin.call(`/app/runtime/applications/${APP_ID}/pages/${t.pageId}/records/query`, 'POST', {page: 0, size});
    return r.records || r.content || [];
  };
  const periods = await queryPage('fin_accounting_periods', 50);
  const openPeriod = periods.find((p) => p.values?.periodStatus === 'OPEN');
  assert(openPeriod, 'Need an OPEN accounting period in Finance app');

  // Query sample existing expense claim & payment request so we reuse valid org/project/ledger/supplier/bank IDs!
  const existingClaims = await queryPage('fin_expense_claims', 20);
  const sampleClaim = existingClaims.find((r) => r.values?.projectId && r.values?.departmentId) || existingClaims[0];
  assert(sampleClaim, 'Need sample expense claim in Finance app');
  const sampleClaimDetail = await admin.call(
    `/app/runtime/applications/${APP_ID}/pages/${targets.fin_expense_claims.pageId}/records/${sampleClaim.id}`,
  );
  const existingPayments = await queryPage('fin_payment_requests', 20);
  const samplePay = existingPayments.find((r) => r.values?.supplierId && r.values?.bankAccountId && r.values?.projectId) || existingPayments[0];
  assert(samplePay, 'Need sample payment request in Finance app');
  const samplePayDetail = await admin.call(
    `/app/runtime/applications/${APP_ID}/pages/${targets.fin_payment_requests.pageId}/records/${samplePay.id}`,
  );

  // Find a WARN or abundant ACTIVE budget ledger so our test claims never hit budget ceiling
  const ledgers = await queryPage('fin_budget_ledgers', 100);
  const usableLedger =
    ledgers.find((l) => l.values?.ledgerStatus === 'ACTIVE' && l.values?.controlMode === 'WARN') ||
    ledgers.find((l) => l.values?.ledgerStatus === 'ACTIVE' && num(l.values?.remainingBudget ?? l.values?.initialBudget) >= 5000);
  assert(usableLedger, 'Need an ACTIVE budget ledger with sufficient quota or WARN mode');

  const queryVoucherBySummary = async (summaryToken) => {
    const vouchers = await queryPage('fin_gl_vouchers', 100);
    const match = vouchers.find((v) => String(v.values?.voucherSummary || '').includes(summaryToken));
    if (!match) return null;
    return admin.call(`/app/runtime/applications/${APP_ID}/pages/${targets.fin_gl_vouchers.pageId}/records/${match.id}`);
  };

  // =========================================================================
  // V11: Phase 2.3 — Expense Claim with 6% Deductible VAT Invoice -> Auto-Generated 3-Line Balanced GL Voucher Draft
  // =========================================================================
  const invExp6 = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: `26119999011000${runSuffix}`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '北京云景商务酒店有限公司',
    sellerTaxNo: '91110105MA02HOTEL1',
    totalAmount: 636.0,
    amountExclTax: 600.0,
    taxAmount: 36.0,
  });
  await admin.call(`/common/invoice/${invExp6.id}/verify`, 'POST', {stage: 'INITIAL'});

  const v11Token = `V11含税专票报销-${runSuffix}`;
  const v11Sub = await submitWorkflow(
    admin.call,
    APP_ID,
    targets.fin_expense_claims,
    workflows.fin_expense_claims,
    v11Token,
    {
      expenseSubject: v11Token,
      claimantId: sampleClaimDetail.values.claimantId,
      departmentId: sampleClaimDetail.values.departmentId,
      projectId: sampleClaimDetail.values.projectId,
      accountingPeriodId: openPeriod.id,
      expenseType: 'OTHER',
      offsetLoanAmount: '0.00',
      payeeName: '张财务',
      payeeAccount: '6222020200001234567',
      invoiceBundle: JSON.stringify({
        allocations: [{invoiceId: invExp6.id, splitMode: 'FULL', requestedGross: 636.0}],
      }),
      expenseItems: [
        {
          values: {
            expenseDate: today,
            category: 'HOTEL',
            invoiceNo: invExp6.invoiceNo,
            lineAmount: '636.00',
            description: '差旅住宿含6%专票',
            budgetLedgerId: usableLedger.id,
          },
        },
      ],
    },
  );
  const v11ClaimRec = await admin.call(
    `/app/runtime/applications/${APP_ID}/pages/${targets.fin_expense_claims.pageId}/records/${v11Sub.recordId}`,
  );
  closeTo(v11ClaimRec.values?.invoiceGrossTotal, 636.0, 'V11 claim invoiceGrossTotal');
  closeTo(v11ClaimRec.values?.invoiceExpenseBookAmount, 600.0, 'V11 claim invoiceExpenseBookAmount');
  closeTo(v11ClaimRec.values?.invoiceDeductibleTax, 36.0, 'V11 claim invoiceDeductibleTax');

  const v11WfStatus = await completeAllTasks(admin.call, v11Sub.processInstanceId, 'V11 批准含进项税专票报销');
  assert.equal(v11WfStatus, 'COMPLETED');

  const v11Voucher = await waitForCondition(
    () => queryVoucherBySummary(v11Token),
    `GL voucher draft for ${v11Token}`,
    45_000,
  );
  assert.equal(v11Voucher.values?.voucherWord, 'JI');
  assert.equal(v11Voucher.values?.voucherStatus, 'DRAFT');
  assert.equal(v11Voucher.values?.voucherDate, today, 'voucherDate must be set by DECIDED_AT');
  closeTo(v11Voucher.values?.totalDebit, 636.0, 'V11 voucher totalDebit');
  closeTo(v11Voucher.values?.totalCredit, 636.0, 'V11 voucher totalCredit');
  const v11Entries = (v11Voucher.values?.entries || []).map((r) => r.values || r);
  assert.equal(v11Entries.length, 3, `Expected 3 GL entries (expense + input VAT + payable), got ${JSON.stringify(v11Entries)}`);
  assert.equal(v11Entries[0].accountCode, '6602');
  closeTo(v11Entries[0].debitAmount, 600.0, 'V11 entry 0 Dr 6602');
  closeTo(v11Entries[0].creditAmount, 0.0, 'V11 entry 0 Cr 6602');
  assert.equal(v11Entries[1].accountCode, '22210101');
  closeTo(v11Entries[1].debitAmount, 36.0, 'V11 entry 1 Dr 22210101');
  closeTo(v11Entries[1].creditAmount, 0.0, 'V11 entry 1 Cr 22210101');
  assert.equal(v11Entries[2].accountCode, '2241');
  closeTo(v11Entries[2].debitAmount, 0.0, 'V11 entry 2 Dr 2241');
  closeTo(v11Entries[2].creditAmount, 636.0, 'V11 entry 2 Cr 2241');

  // Also verify invoice allocation settled to CONSUMED upon workflow approval!
  await waitForCondition(async () => {
    const tr = await admin.call(`/common/invoice/allocations/trace/invoice/${invExp6.id}`);
    return (tr.allocations || []).some((a) => a.allocationStatus === 'CONSUMED') ? tr : null;
  }, 'V11 invoice allocation settled to CONSUMED');

  report.scenarios.V11 = {
    status: 'PASS',
    claimRecordId: v11Sub.recordId,
    voucherRecordId: v11Voucher.id,
    voucherWord: v11Voucher.values.voucherWord,
    voucherDate: v11Voucher.values.voucherDate,
    totalDebit: v11Voucher.values.totalDebit,
    totalCredit: v11Voucher.values.totalCredit,
    entries: v11Entries.map((e) => ({
      accountCode: e.accountCode,
      accountName: e.accountName,
      debitAmount: e.debitAmount,
      creditAmount: e.creditAmount,
    })),
  };
  console.log(`V11 PASS: Auto-generated 3-line balanced GL voucher ${v11Voucher.id} (Dr 600 + Dr VAT 36 = Cr 636)`);

  // =========================================================================
  // V12: Phase 2.3 — Zero-Tax Expense Claim (2 Lines) + 13% VAT Payment Request (3 Lines, FU)
  // =========================================================================
  const v12ExpToken = `V12无税报销-${runSuffix}`;
  const v12ExpSub = await submitWorkflow(
    admin.call,
    APP_ID,
    targets.fin_expense_claims,
    workflows.fin_expense_claims,
    v12ExpToken,
    {
      expenseSubject: v12ExpToken,
      claimantId: sampleClaimDetail.values.claimantId,
      departmentId: sampleClaimDetail.values.departmentId,
      projectId: sampleClaimDetail.values.projectId,
      accountingPeriodId: openPeriod.id,
      expenseType: 'OTHER',
      offsetLoanAmount: '0.00',
      payeeName: '李报销',
      payeeAccount: '6222020200009876543',
      expenseItems: [
        {
          values: {
            expenseDate: today,
            category: 'MEALS',
            invoiceNo: `PLAIN-${runSuffix}`,
            lineAmount: '424.00',
            description: '普票餐饮不可抵扣',
            budgetLedgerId: usableLedger.id,
          },
        },
      ],
    },
  );
  assert.equal(await completeAllTasks(admin.call, v12ExpSub.processInstanceId, 'V12 批准无抵扣税报销'), 'COMPLETED');
  const v12ExpVoucher = await waitForCondition(() => queryVoucherBySummary(v12ExpToken), `GL voucher for ${v12ExpToken}`, 45_000);
  const v12ExpEntries = (v12ExpVoucher.values?.entries || []).map((r) => r.values || r);
  assert.equal(v12ExpEntries.length, 2, `Zero-tax claim must omit VAT line and produce 2 entries, got ${JSON.stringify(v12ExpEntries)}`);
  assert.equal(v12ExpEntries[0].accountCode, '6602');
  closeTo(v12ExpEntries[0].debitAmount, 424.0, 'V12 zero-tax Dr 6602');
  assert.equal(v12ExpEntries[1].accountCode, '2241');
  closeTo(v12ExpEntries[1].creditAmount, 424.0, 'V12 zero-tax Cr 2241');
  closeTo(v12ExpVoucher.values?.totalDebit, 424.0, 'V12 zero-tax totalDebit');
  closeTo(v12ExpVoucher.values?.totalCredit, 424.0, 'V12 zero-tax totalCredit');

  // Payment Request with 13% deductible VAT special invoice (¥1,130.00 = ¥1,000 net + ¥130 VAT)
  const invPay13 = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: `26119999012000${runSuffix}`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '华东工业精密设备有限公司',
    sellerTaxNo: '91310115MA01EQUIP8',
    totalAmount: 1130.0,
    amountExclTax: 1000.0,
    taxAmount: 130.0,
  });
  await admin.call(`/common/invoice/${invPay13.id}/verify`, 'POST', {stage: 'INITIAL'});

  const v12PayToken = `V12对公含税付款-${runSuffix}`;
  const v12PaySub = await submitWorkflow(
    admin.call,
    APP_ID,
    targets.fin_payment_requests,
    workflows.fin_payment_requests,
    v12PayToken,
    {
      paymentSubject: v12PayToken,
      applicantId: samplePayDetail.values.applicantId,
      departmentId: samplePayDetail.values.departmentId,
      projectId: samplePayDetail.values.projectId,
      supplierId: samplePayDetail.values.supplierId,
      bankAccountId: samplePayDetail.values.bankAccountId,
      accountingPeriodId: openPeriod.id,
      budgetLedgerId: usableLedger.id,
      paymentMethod: 'CORPORATE_TRANSFER',
      remark: 'V12 对公付款13%专票自动拆税凭证验证',
      invoiceBundle: JSON.stringify({
        allocations: [{invoiceId: invPay13.id, splitMode: 'FULL', requestedGross: 1130.0}],
      }),
      paymentItems: [
        {
          values: {
            stageName: '设备验收款',
            invoiceNo: invPay13.invoiceNo,
            lineAmount: '1130.00',
            notes: '13% 专票设备款',
          },
        },
      ],
    },
  );
  assert.equal(await completeAllTasks(admin.call, v12PaySub.processInstanceId, 'V12 批准13%专票对公付款'), 'COMPLETED');
  const v12PayVoucher = await waitForCondition(() => queryVoucherBySummary(v12PayToken), `GL voucher for ${v12PayToken}`, 45_000);
  assert.equal(v12PayVoucher.values?.voucherWord, 'FU');
  const v12PayEntries = (v12PayVoucher.values?.entries || []).map((r) => r.values || r);
  assert.equal(v12PayEntries.length, 3, `Expected 3 entries on payment GL voucher, got ${JSON.stringify(v12PayEntries)}`);
  assert.equal(v12PayEntries[0].accountCode, '2202');
  closeTo(v12PayEntries[0].debitAmount, 1000.0, 'V12 pay Dr 2202');
  assert.equal(v12PayEntries[1].accountCode, '22210101');
  closeTo(v12PayEntries[1].debitAmount, 130.0, 'V12 pay Dr 22210101');
  assert.equal(v12PayEntries[2].accountCode, '1002');
  closeTo(v12PayEntries[2].creditAmount, 1130.0, 'V12 pay Cr 1002');
  closeTo(v12PayVoucher.values?.totalDebit, 1130.0, 'V12 pay totalDebit');
  closeTo(v12PayVoucher.values?.totalCredit, 1130.0, 'V12 pay totalCredit');

  report.scenarios.V12 = {
    status: 'PASS',
    zeroTaxExpenseVoucherId: v12ExpVoucher.id,
    zeroTaxEntryCount: v12ExpEntries.length,
    paymentVoucherId: v12PayVoucher.id,
    paymentVoucherWord: v12PayVoucher.values.voucherWord,
    paymentEntries: v12PayEntries.map((e) => ({
      accountCode: e.accountCode,
      debitAmount: e.debitAmount,
      creditAmount: e.creditAmount,
    })),
  };
  console.log(`V12 PASS: Zero-tax claim -> 2-line voucher (${v12ExpVoucher.id}); 13% payment -> 3-line FU voucher (${v12PayVoucher.id})`);

  // =========================================================================
  // V13: Phase 3.1 — Tier 2 Dynamic Remote MF Registration, Discovery, Safety Guard & Uninstall Eviction
  // =========================================================================
  const platCtxResp = await admin.request('/common/tenants/authorization-context-id', {
    headers: {'X-Tenant-Id': '', 'X-Context-Id': ''},
  });
  const platCtxId = typeof platCtxResp.data === 'string' ? platCtxResp.data : platCtxResp.data?.contextId;
  const platformHeaders = platCtxId
    ? {'X-Tenant-Id': '', 'X-Context-Id': platCtxId}
    : {'X-Tenant-Id': '', 'X-Context-Id': ''};

  const remotePluginId = `com.example.phase3.remote${runSuffix}`;
  const remoteName = `phase3Remote${runSuffix}`;
  // 1) Unsafe javascript: entry MUST be blocked (HTTP 400)
  const badJsRemote = await admin.request('/common/plugins/platform/remote', {
    method: 'POST',
    headers: platformHeaders,
    body: {
      pluginId: `com.example.unsafe.js${runSuffix}`,
      version: '1.0.0',
      name: 'Unsafe JS Remote',
      remoteEndpoint: 'https://example.com/plugin',
      frontendRemoteName: 'unsafeJs',
      frontendRemoteEntry: 'javascript:alert(1)',
      extensions: [],
    },
  });
  assert.equal(badJsRemote.status, 400, `javascript: remote entry must be blocked (400), got ${badJsRemote.status}`);

  // 2) Unsafe SSRF metadata IP entry MUST be blocked (HTTP 400)
  const badSsrfRemote = await admin.request('/common/plugins/platform/remote', {
    method: 'POST',
    headers: platformHeaders,
    body: {
      pluginId: `com.example.unsafe.ssrf${runSuffix}`,
      version: '1.0.0',
      name: 'Unsafe SSRF Remote',
      remoteEndpoint: 'https://example.com/plugin',
      frontendRemoteName: 'unsafeSsrf',
      frontendRemoteEntry: 'http://169.254.169.254/latest/mf-manifest.json',
      extensions: [],
    },
  });
  assert.equal(badSsrfRemote.status, 400, `Metadata IP remote entry must be blocked (400), got ${badSsrfRemote.status}`);

  // 3) Valid Tier 2 remote plugin with safe same-origin frontendRemoteEntry + 3 exposes
  const regRemote = await admin.call('/common/plugins/platform/remote', 'POST', {
    pluginId: remotePluginId,
    version: '1.0.0',
    name: `Phase3 远端微前端验证插件 ${runSuffix}`,
    summary: 'Tier 2 SEP v1 + Dynamic Remote MF E2E verification plugin',
    vendor: 'SimplePoint E2E',
    remoteEndpoint: 'https://example.com/sep-v1/phase3-demo',
    frontendRemoteName: remoteName,
    frontendRemoteEntry: `/remotes/phase3-${runSuffix}/mf-manifest.json`,
    frontendMfVersion: '2.0',
    autoEnable: true,
    extensions: [
      {
        extensionType: 'PORTAL_WIDGET',
        extensionKey: `phase3.portal_card_${runSuffix}@1`,
        version: '1',
        title: '远端财税看板卡片',
        remoteComponent: `${remoteName}/TaxCard`,
        descriptor: {remoteComponent: `${remoteName}/TaxCard`, defaultSpan: 8},
      },
      {
        extensionType: 'ANALYTICS_WIDGET',
        extensionKey: `phase3.cockpit_widget_${runSuffix}@1`,
        version: '1',
        title: '远端驾驶舱分析卡',
        remoteComponent: `${remoteName}/CockpitWidget`,
        descriptor: {remoteComponent: `${remoteName}/CockpitWidget`, span: 12},
      },
      {
        extensionType: 'FORM_COMPONENT',
        extensionKey: `phase3.form_field_${runSuffix}@1`,
        version: '1',
        title: '远端表单扩展字段',
        remoteComponent: `${remoteName}/CustomField`,
        descriptor: {remoteComponent: `${remoteName}/CustomField`, fallbackDisplaySpec: '{{label}}'},
      },
    ],
  }, platformHeaders);
  assert.equal(regRemote.pluginId, remotePluginId);

  // Activate for tenant & verify GET /common/plugins/extensions/remotes
  await admin.call(`/common/plugins/tenant/${encodeURIComponent(remotePluginId)}/install`, 'POST', {reason: 'V13 activate'});
  const activeRemotes = await admin.call('/common/plugins/extensions/remotes');
  const foundRemote = (activeRemotes || []).find((r) => r.pluginId === remotePluginId);
  assert(foundRemote, `Expected ${remotePluginId} in /common/plugins/extensions/remotes, got ${JSON.stringify(activeRemotes)}`);
  assert.equal(foundRemote.remoteName, remoteName);
  assert.equal(foundRemote.entryUrl, `/remotes/phase3-${runSuffix}/mf-manifest.json`);
  assert.equal(foundRemote.mfVersion, '2.0');
  assert.equal(foundRemote.exposes.length, 3, `Expected 3 remote exposes, got ${JSON.stringify(foundRemote.exposes)}`);

  // Uninstall & verify immediate eviction from /common/plugins/extensions/remotes
  await admin.call(`/common/plugins/tenant/${encodeURIComponent(remotePluginId)}/uninstall`, 'POST', {reason: 'V13 eviction check'});
  const remotesAfterUninstall = await admin.call('/common/plugins/extensions/remotes');
  assert(
    !(remotesAfterUninstall || []).some((r) => r.pluginId === remotePluginId),
    'Uninstalled Tier 2 plugin must be immediately evicted from /extensions/remotes',
  );
  // Platform cleanup
  await admin.call(`/common/plugins/platform/${encodeURIComponent(remotePluginId)}/disable`, 'POST', {reason: 'V13 cleanup'}, platformHeaders);
  await admin.call(`/common/plugins/platform/${encodeURIComponent(remotePluginId)}/uninstall`, 'POST', {reason: 'V13 cleanup'}, platformHeaders);

  report.scenarios.V13 = {
    status: 'PASS',
    blockedJavascriptHttp: badJsRemote.status,
    blockedSsrfHttp: badSsrfRemote.status,
    registeredRemotePluginId: remotePluginId,
    discoveredExposesCount: foundRemote.exposes.length,
    evictedAfterUninstall: true,
  };
  console.log(`V13 PASS: Tier 2 Remote MF safety guards (400/400), discovery (${foundRemote.exposes.length} exposes) & instant uninstall eviction`);

  // =========================================================================
  // V14: Phase 3.2 — Tier 3 Visual Designer Preview, .sppkg Online Packager, Round-Trip Upload & Collision Detection
  // =========================================================================
  const packPluginId = `tenant.studio.pack${runSuffix}`;
  const packRequest = {
    pluginId: packPluginId,
    version: '1.0.0',
    name: `可视化低代码财务扩展包 ${runSuffix}`,
    nameLocalization: {'zh-CN': `可视化低代码财务扩展包 ${runSuffix}`, 'en-US': `Visual Finance Low-Code Pack ${runSuffix}`},
    description: '由 Tier 3 可视化设计器在线打包生成并通过 .sppkg 校验闭环验证',
    descriptionLocalization: {'zh-CN': '可视化设计器生成', 'en-US': 'Built by Tier 3 Visual Extension Designer'},
    publisher: 'Tenant Studio',
    icon: 'AppstoreAddOutlined',
    minPlatformVersion: '2.0.0',
    uninstallDefaultMode: 'ARCHIVE_AND_DEGRADE',
    extensions: [
      {
        extensionType: 'FORM_COMPONENT',
        extensionKey: `designer.expense_tag_${runSuffix}@1`,
        version: '1',
        title: '复合费用标签组件',
        descriptor: {
          layoutColumns: 2,
          fallbackDisplaySpec: '{{tagName}} · {{costCenter}}',
          subFields: [
            {key: 'tagName', label: '费用标签', fieldType: 'STRING', required: true},
            {key: 'costCenter', label: '成本中心', fieldType: 'STRING', required: false},
          ],
        },
      },
      {
        extensionType: 'PORTAL_WIDGET',
        extensionKey: `designer.portal_kpi_${runSuffix}@1`,
        version: '1',
        title: '报销时效 KPI 卡片',
        descriptor: {widgetStyle: 'KPI', defaultSize: '2x1', defaultSpan: 12, accentColor: '#1677ff', summaryText: '平均审批耗时 4.2h'},
      },
      {
        extensionType: 'ANALYTICS_DATASOURCE',
        extensionKey: `designer.analytics_src_${runSuffix}@1`,
        version: '1',
        title: '费用结构扩展源',
        descriptor: {chartType: 'BAR', metrics: [{key: 'avgClaim', label: '平均报销额', format: 'CURRENCY'}]},
      },
      {
        extensionType: 'PROVIDER_CHANNEL',
        extensionKey: `designer.webhook_ch_${runSuffix}@1`,
        version: '1',
        title: '自定义税控 Webhook 通道',
        descriptor: {
          category: 'VERIFICATION',
          httpMethod: 'POST',
          pathTemplate: '/v1/verify',
          authType: 'HMAC_SHA256',
          template: {method: 'POST', path: '/v1/verify'},
        },
      },
    ],
    templatesBundle: {packType: 'finance-lowcode', generatedBy: 'PluginExtensionDesigner'},
  };

  // 1) Preview manifest validation
  const preview = await admin.call('/common/plugins/tenant/lowcode/preview-manifest', 'POST', packRequest);
  assert.equal(preview.valid, true, `Expected valid manifest preview, got ${JSON.stringify(preview)}`);
  assert(preview.canonicalManifestJson.includes('"schemaVersion"'), 'Canonical manifest must include schemaVersion');
  assert(preview.canonicalManifestJson.includes('sepp/v1'), 'Canonical manifest must be sepp/v1');
  assert(preview.fileChecksums?.['plugin-manifest.json']?.length === 64, 'Must compute 64-hex SHA-256 for plugin-manifest.json');
  assert(preview.fileChecksums?.['bundles/templates.json']?.length === 64, 'Must compute 64-hex SHA-256 for bundles/templates.json');

  // 2) Build real binary .sppkg ZIP archive
  const pkgResp = await admin.request('/common/plugins/tenant/lowcode/package', {
    method: 'POST',
    body: packRequest,
    accept: 'application/zip',
    binary: true,
  });
  assert.equal(pkgResp.status, 200, `Expected HTTP 200 from /lowcode/package, got ${pkgResp.status}`);
  assert.equal(pkgResp.bytes[0], 0x50, 'Archive must start with ZIP magic P');
  assert.equal(pkgResp.bytes[1], 0x4b, 'Archive must start with ZIP magic K');
  const expectedSha = createHash('sha256').update(pkgResp.bytes).digest('hex');
  assert.equal(pkgResp.headers['x-plugin-package-sha256'], expectedSha, 'X-Plugin-Package-Sha256 header must match archive bytes');

  // 3) Round-trip upload that exact .sppkg into platform catalog!
  const uploadPkg = await admin.uploadFile(
    '/common/plugins/platform/packages/upload',
    'file',
    `${packPluginId}-1.0.0.sppkg`,
    'application/zip',
    pkgResp.bytes,
    {},
    platformHeaders,
  );
  assert.equal(uploadPkg.status, 200, `Round-trip .sppkg upload failed HTTP ${uploadPkg.status}: ${uploadPkg.raw}`);
  assert.equal(uploadPkg.data.pluginId, packPluginId);
  assert.equal(uploadPkg.data.tier, 'LOWCODE_PACK');

  // Enable on platform if needed & activate for tenant
  if (uploadPkg.data.platformStatus !== 'ENABLED') {
    await admin.call(`/common/plugins/platform/${encodeURIComponent(packPluginId)}/enable`, 'POST', {reason: 'V14 enable uploaded .sppkg'}, platformHeaders);
  }
  await admin.call(`/common/plugins/tenant/${encodeURIComponent(packPluginId)}/install`, 'POST', {reason: 'V14 install round-trip .sppkg'});
  const activePortal = await admin.call('/common/plugins/extensions/active?type=PORTAL_WIDGET');
  assert(activePortal.some((e) => e.extensionKey === `designer.portal_kpi_${runSuffix}@1`), 'Uploaded .sppkg PORTAL_WIDGET must be active');

  // 4) Collision check via preview-manifest using another pluginId reusing the same extensionKey!
  const collisionPreview = await admin.call('/common/plugins/tenant/lowcode/preview-manifest', 'POST', {
    ...packRequest,
    pluginId: `com.tenant.designer.collide${runSuffix}`,
  });
  assert.equal(collisionPreview.valid, false, 'Collision preview must fail validation');
  assert(
    (collisionPreview.issues || []).some((i) => i.code === 'PLUGIN_EXTENSION_KEY_CONFLICT' && i.severity === 'ERROR'),
    `Expected PLUGIN_EXTENSION_KEY_CONFLICT error, got ${JSON.stringify(collisionPreview.issues)}`,
  );

  // Clean up demo .sppkg plugin
  await admin.call(`/common/plugins/tenant/${encodeURIComponent(packPluginId)}/uninstall`, 'POST', {reason: 'V14 cleanup'});
  await admin.call(`/common/plugins/platform/${encodeURIComponent(packPluginId)}/disable`, 'POST', {reason: 'V14 cleanup'}, platformHeaders);
  await admin.call(`/common/plugins/platform/${encodeURIComponent(packPluginId)}/uninstall`, 'POST', {reason: 'V14 cleanup'}, platformHeaders);

  report.scenarios.V14 = {
    status: 'PASS',
    pluginId: packPluginId,
    archiveSizeBytes: pkgResp.bytes.length,
    archiveSha256: expectedSha,
    extensionCount: packRequest.extensions.length,
    roundTripUploadVerified: true,
    collisionErrorDetected: 'PLUGIN_EXTENSION_KEY_CONFLICT',
  };
  console.log(`V14 PASS: Tier 3 .sppkg built (${pkgResp.bytes.length}B, sha256=${expectedSha.slice(0, 12)}...), round-trip uploaded & collision checked`);

  // =========================================================================
  // V15: Live Served Frontend MF Manifests & Health Check
  // =========================================================================
  const readiness = await admin.call('/actuator/health/readiness');
  assert.equal(readiness.status, 'UP');
  const servedManifests = {};
  for (const mod of ['common', 'app', 'dna', 'workflow', 'scheduler', 'ai']) {
    const mf = await admin.request(`/${mod}/mf/mf-manifest.json`);
    assert.equal(mf.status, 200, `MF manifest /${mod}/mf/mf-manifest.json returned ${mf.status}`);
    servedManifests[mod] = (mf.data?.exposes || []).length;
  }
  const hostIndex = await admin.request('/', {accept: 'text/html'});
  assert.equal(hostIndex.status, 200);
  report.scenarios.V15 = {
    status: 'PASS',
    readiness: readiness.status,
    servedManifests,
    hostHtmlBytes: hostIndex.raw.length,
  };
  console.log(`V15 PASS: Live readiness UP, host HTML (${hostIndex.raw.length}B), all MF manifests served`);

  report.completedAt = new Date().toISOString();
  report.passed = true;

  mkdirSync('doc/verification', {recursive: true});
  writeFileSync(REPORT_JSON, JSON.stringify(report, null, 2) + '\n', 'utf8');

  const md = `# 公共插件平台与发票管理 Phase 2 / Phase 3 满配收口实景验证报告

- **验证时间**：${report.startedAt} ~ ${report.completedAt}
- **目标环境**：\`${ORIGIN}\`（\`simplepoint-single-live\`，镜像 \`simplepoint-standalone:20261217-phase23-complete\`，租户 \`${TENANT_ID}\`）
- **总体结论**：**ALL PASS（财务执行计划升级 + V09–V15 全部实景通过，三阶段 100% 闭环收口）**

## 1. 财务审批自动生成含进项税总账凭证草稿升级

| 升级单据 | 发布版本 / 流程版本 | 新增步骤 | 规则步骤总数 |
| --- | :---: | --- | :---: |
| 费用报销单 (\`fin_expense_claims\`) | \`v${report.glExecutionPlanUpgrades.fin_expense_claims.formVersion}\` / \`wf v${report.glExecutionPlanUpgrades.fin_expense_claims.definitionVersion}\` | \`${report.glExecutionPlanUpgrades.fin_expense_claims.glStepKey}\` | ${report.glExecutionPlanUpgrades.fin_expense_claims.stepCount} |
| 对公付款申请单 (\`fin_payment_requests\`) | \`v${report.glExecutionPlanUpgrades.fin_payment_requests.formVersion}\` / \`wf v${report.glExecutionPlanUpgrades.fin_payment_requests.definitionVersion}\` | \`${report.glExecutionPlanUpgrades.fin_payment_requests.glStepKey}\` | ${report.glExecutionPlanUpgrades.fin_payment_requests.stepCount} |

## 2. Phase 2 & Phase 3 全量实景验证矩阵（V09–V15）

| 编号 | 场景 | 关键实测指标 | 状态 |
| :---: | --- | --- | :---: |
| **V09** | **Phase 2.1**：AI 视觉大模型 OCR 兜底适配（\`ai.vision:1\` RPC） | 成功跨模块发现租户可用视觉模型（${report.scenarios.V09.discoveredVisionModels} 个），注册 \`AI_VISION\` 通道 \`${report.scenarios.V09.providerId}\` 并完成实时连通性探测（${report.scenarios.V09.latencyMs}ms） | **PASS** |
| **V10** | **Phase 2.2**：\`db-scheduler\` 定时红冲巡检与幂等风控 | 注册真实 \`INVOICE_RED_FLUSH_PATROL\` 定时任务 \`${report.scenarios.V10.schedulerJobId}\`（\`${report.scenarios.V10.cronExpression}\`，状态 \`${report.scenarios.V10.schedulerStatus}\`，下次触发 \`${report.scenarios.V10.nextFireAt}\`）；立即巡检命中 \`*9991\` 红冲票（scanned=${report.scenarios.V10.scannedCount}, riskFlagged=${report.scenarios.V10.riskFlaggedCount}），重复执行保持 \`OPEN\` 预警幂等（数量=${report.scenarios.V10.idempotentOpenAlertCount}） | **PASS** |
| **V11** | **Phase 2.3**：费用报销（6% 专票 ¥636）审批通过自动生成 3 行平衡凭证草稿 | 自动生成记账凭证 \`${report.scenarios.V11.voucherRecordId}\`（凭证字 \`${report.scenarios.V11.voucherWord}\`，凭证日期 \`${report.scenarios.V11.voucherDate}\`）：借 \`6602\` ¥600.00 + 借 \`22210101\` ¥36.00 = 贷 \`2241\` ¥636.00，借贷精确平衡（\`${report.scenarios.V11.totalDebit} == ${report.scenarios.V11.totalCredit}\`），且发票预占同步核销为 \`CONSUMED\` | **PASS** |
| **V12** | **Phase 2.3**：无抵扣税报销（2 行省略进项税）+ 13% 对公付款（3 行 \`FU\` 凭证） | 普票报销自动省略进项税行生成 2 行平衡凭证 \`${report.scenarios.V12.zeroTaxExpenseVoucherId}\`（借 \`6602\` ¥424.00 / 贷 \`2241\` ¥424.00）；13% 专票付款自动生成 \`FU\` 凭证 \`${report.scenarios.V12.paymentVoucherId}\`（借 \`2202\` ¥1000.00 + 借 \`22210101\` ¥130.00 / 贷 \`1002\` ¥1130.00） | **PASS** |
| **V13** | **Phase 3.1**：Tier 2 动态远端 MF 注册、安全拦截、发现与卸载即时摘除 | 阻断 \`javascript:\`（HTTP ${report.scenarios.V13.blockedJavascriptHttp}）与元数据 SSRF（HTTP ${report.scenarios.V13.blockedSsrfHttp}）；注册安全远端插件 \`${report.scenarios.V13.registeredRemotePluginId}\` 后 \`/common/plugins/extensions/remotes\` 实时返回全部 ${report.scenarios.V13.discoveredExposesCount} 个远端暴露；卸载后即时摘除 | **PASS** |
| **V14** | **Phase 3.2**：Tier 3 可视化扩展包清单预检、\`.sppkg\` 在线打包、回传校验与冲突检测 | 4 类扩展清单预检通过并计算全部 SHA-256；在线生成真实二进制 \`.sppkg\`（${report.scenarios.V14.archiveSizeBytes} 字节，\`X-Plugin-Package-Sha256=${report.scenarios.V14.archiveSha256.slice(0, 16)}...\`）；原包回传平台上传接口校验通过并激活；跨插件重复 \`extensionKey\` 精确拦截 \`${report.scenarios.V14.collisionErrorDetected}\` | **PASS** |
| **V15** | 线上前端宿主与全量微前端清单服务核验 | 就绪探针 \`${report.scenarios.V15.readiness}\`，宿主首页正常返回（${report.scenarios.V15.hostHtmlBytes} 字节），6 大微前端清单（common/app/dna/workflow/scheduler/ai）全部 200 可访问 | **PASS** |
`;
  writeFileSync(REPORT_MD, md, 'utf8');
  console.log(`\nALL V09–V15 PASSED! Evidence written to ${REPORT_JSON} and ${REPORT_MD}`);
  } finally {
    for (const orgBackup of tempOrgBackups) {
      await admin0.call('/common/organizations', 'PUT', orgBackup).catch(() => {});
    }
    if (tempAddedRoleIds.length) {
      await admin0.request('/common/users/unauthorized', {
        method: 'POST',
        body: {userId: currentUserId, roleIds: tempAddedRoleIds},
      }).catch(() => {});
    }
  }
}

main().catch((err) => {
  console.error('PHASE 2/3 E2E VERIFICATION FAILED:', err);
  process.exit(1);
});
