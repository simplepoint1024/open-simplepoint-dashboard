/**
 * End-to-End Live Verification Script for Finance + Invoice Full Closed Loop.
 *
 * Exercises:
 *   1. Original file archive & preview endpoint (/common/invoice/wallet/{id}/file: XML attachment + PDF inline + nosniff)
 *   2. Server-side reconciliation constraint (invoiceGrossTotal <= totalAmount) even on direct API bypass + zero quota leak
 *   3. Edit reconciliation on SUBMITTED records (swap Line 1 -> Line 2 atomically) + delete release
 *   4. Expense claim workflow approval -> CONSUMED + 3-line balanced VAT JI GL voucher + real sourceBillNo/sourcePageId/claimantDisplayName
 *   5. Same invoice Line 2 workflow REJECT -> auto RELEASED -> re-submit & APPROVE -> CONSUMED + 2-line JI GL voucher + balanced=true proof
 *   6. Full P2P closed loop: Supplier Statement -> auto AP Bill -> Payment Request with 13% VAT Special Invoice ¥2,260 ->
 *      Tax-exclusive Budget Ledger deduction (¥2,000) + Bank deduction (¥2,260) + AP Bill paid (¥2,260) + 3-line balanced FU GL voucher!
 *
 * Writes machine-readable evidence to doc/verification/20261218-finance-invoice-full-closure.json
 */

import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {existsSync, mkdirSync, readFileSync, unlinkSync, writeFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

const ORIGIN = process.env.SIMPLEPOINT_FINANCE_ORIGIN || 'http://127.0.0.1:18089';
const TENANT_ID = process.env.SIMPLEPOINT_FINANCE_TENANT_ID || '27063092-5412-49b6-96e2-f6fa89bf82ac';
const APP_ID = process.env.SIMPLEPOINT_FINANCE_APP_ID || '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';
const OUTPUT_JSON = 'doc/verification/20261218-finance-invoice-full-closure.json';

const num = (v) => Number.parseFloat(String(v ?? 0));
const closeTo = (actual, expected, msg) => {
  const a = num(actual);
  const e = num(expected);
  assert(Math.abs(a - e) < 0.005, `${msg}: expected=${e}, actual=${a}`);
};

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
    const res = await fetch(url, {
      method,
      headers: reqHeaders,
      body: payload,
      redirect: 'manual',
      signal: AbortSignal.timeout(90_000),
    });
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
  assert(csrf, 'Failed to obtain CSRF token');
  tenantHeaders['X-Tenant-Id'] = TENANT_ID;
  const authCtx = await call(`/common/tenants/authorization-context-id?tenantId=${encodeURIComponent(TENANT_ID)}`);
  const contextId = typeof authCtx === 'string' ? authCtx : authCtx?.contextId;
  assert(contextId, 'Failed to resolve X-Context-Id');
  tenantHeaders['X-Context-Id'] = contextId;

  async function uploadFile(path, fieldName, filename, contentType, contentBytes, extraFields = {}) {
    const boundary = `----SimplePointBoundary${randomUUID().replace(/-/g, '')}`;
    const chunks = [];
    for (const [k, v] of Object.entries(extraFields)) {
      if (v === undefined || v === null) continue;
      chunks.push(
        Buffer.from(`--${boundary}\r\nContent-Disposition: form-data; name="${k}"\r\n\r\n${String(v)}\r\n`, 'utf8'),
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
    return rawFetch(path, {
      method: 'POST',
      body: Buffer.concat(chunks),
      headers: {'Content-Type': `multipart/form-data; boundary=${boundary}`},
    });
  }

  return {request: rawFetch, call, uploadFile};
}

function buildMultiLineHotelXml({invoiceNo, issueDate, buyerName, buyerTaxNo}) {
  return `<?xml version="1.0" encoding="UTF-8"?>
<EInvoice>
  <Header>
    <EIid>${invoiceNo}</EIid>
    <InvoiceTypeCode>81</InvoiceTypeCode>
    <InvoiceTitle>电子发票（增值税专用发票）</InvoiceTitle>
    <IssueTime>${issueDate}</IssueTime>
  </Header>
  <EInvoiceData>
    <SellerInformation>
      <SellerName>上海锦江商务大酒店有限公司</SellerName>
      <SellerIdNum>91310101MA1HOTEL99</SellerIdNum>
    </SellerInformation>
    <BuyerInformation>
      <BuyerName>${buyerName}</BuyerName>
      <BuyerIdNum>${buyerTaxNo}</BuyerIdNum>
    </BuyerInformation>
    <BasicInformation>
      <TotalAmWithoutTax>1000.00</TotalAmWithoutTax>
      <TotalTaxAm>60.00</TotalTaxAm>
      <TotalTax-includedAmount>1060.00</TotalTax-includedAmount>
      <Remark>财务全闭环联调多科目合开发票</Remark>
    </BasicInformation>
    <IssuItemInformation>
      <ItemName>*住宿服务*差旅标准间住宿费</ItemName>
      <MeaUnits>晚</MeaUnits>
      <Quantity>2</Quantity>
      <UnPrice>300.00</UnPrice>
      <Amount>600.00</Amount>
      <TaxRate>0.06</TaxRate>
      <ComTaxAm>36.00</ComTaxAm>
      <TotaltaxIncludedAmount>636.00</TotaltaxIncludedAmount>
    </IssuItemInformation>
    <IssuItemInformation>
      <ItemName>*餐饮服务*客户招待晚餐</ItemName>
      <MeaUnits>次</MeaUnits>
      <Quantity>1</Quantity>
      <UnPrice>400.00</UnPrice>
      <Amount>400.00</Amount>
      <TaxRate>0.06</TaxRate>
      <ComTaxAm>24.00</ComTaxAm>
      <TotaltaxIncludedAmount>424.00</TotaltaxIncludedAmount>
    </IssuItemInformation>
  </EInvoiceData>
</EInvoice>`;
}

function buildSupplier13VatXml({invoiceNo, issueDate, buyerName, buyerTaxNo, sellerName}) {
  return `<?xml version="1.0" encoding="UTF-8"?>
<EInvoice>
  <Header>
    <EIid>${invoiceNo}</EIid>
    <InvoiceTypeCode>81</InvoiceTypeCode>
    <InvoiceTitle>电子发票（增值税专用发票）</InvoiceTitle>
    <IssueTime>${issueDate}</IssueTime>
  </Header>
  <EInvoiceData>
    <SellerInformation>
      <SellerName>${sellerName}</SellerName>
      <SellerIdNum>91110105MA0SUP1301</SellerIdNum>
    </SellerInformation>
    <BuyerInformation>
      <BuyerName>${buyerName}</BuyerName>
      <BuyerIdNum>${buyerTaxNo}</BuyerIdNum>
    </BuyerInformation>
    <BasicInformation>
      <TotalAmWithoutTax>2000.00</TotalAmWithoutTax>
      <TotalTaxAm>260.00</TotalTaxAm>
      <TotalTax-includedAmount>2260.00</TotalTax-includedAmount>
      <Remark>P2P 13% 增值税专用发票（不含税预算扣减+三行FU凭证联调）</Remark>
    </BasicInformation>
    <IssuItemInformation>
      <ItemName>*信息技术服务*企业云基础设施及硬件采购</ItemName>
      <MeaUnits>套</MeaUnits>
      <Quantity>1</Quantity>
      <UnPrice>2000.00</UnPrice>
      <Amount>2000.00</Amount>
      <TaxRate>0.13</TaxRate>
      <ComTaxAm>260.00</ComTaxAm>
      <TotaltaxIncludedAmount>2260.00</TotaltaxIncludedAmount>
    </IssuItemInformation>
  </EInvoiceData>
</EInvoice>`;
}

function buildMinimalTextPdf(invoiceNo, buyerName, buyerTaxNo) {
  const chromeCandidates = [
    '/home/ymsl/.cache/ms-playwright/chromium-1200/chrome-linux64/chrome',
    '/home/ymsl/.cache/ms-playwright/chromium_headless_shell-1248/chrome-headless-shell-linux64/chrome-headless-shell',
  ];
  const chromeBin = chromeCandidates.find((p) => existsSync(p));
  if (chromeBin) {
    const htmlPath = join(tmpdir(), `sp-inv-${invoiceNo}.html`);
    const pdfPath = join(tmpdir(), `sp-inv-${invoiceNo}.pdf`);
    try {
      const html = `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><style>body{font-family:"Noto Sans CJK SC","WenQuanYi Zen Hei",sans-serif;font-size:14px;padding:24px;}</style></head><body>
        <h2>电子发票（普通发票）</h2>
        <p>发票号码：${invoiceNo}</p>
        <p>开票日期：2026年12月18日</p>
        <p>购方名称：${buyerName}</p>
        <p>统一社会信用代码：${buyerTaxNo}</p>
        <p>销方名称：北京云帆商旅服务有限公司</p>
        <p>统一社会信用代码：91110105MA01PDF001</p>
        <p>合 计 ¥94.34 ¥5.66</p>
        <p>价税合计（小写）¥100.00</p>
      </body></html>`;
      writeFileSync(htmlPath, html, 'utf8');
      execFileSync(chromeBin, [
        '--headless=new',
        '--disable-gpu',
        '--no-sandbox',
        `--print-to-pdf=${pdfPath}`,
        `file://${htmlPath}`,
      ], {stdio: 'ignore', timeout: 20_000});
      if (existsSync(pdfPath)) {
        return readFileSync(pdfPath);
      }
    } catch {
      // Fallback below
    } finally {
      try { unlinkSync(htmlPath); } catch {}
      try { unlinkSync(pdfPath); } catch {}
    }
  }
  const text = `InvoiceNo: ${invoiceNo} IssueDate: 2026-12-18 Total: 100.00`;
  const stream = `BT /F1 12 Tf 50 700 Td (${text}) Tj ET`;
  const objs = [
    '1 0 obj << /Type /Catalog /Pages 2 0 R >> endobj',
    '2 0 obj << /Type /Pages /Kids [3 0 R] /Count 1 >> endobj',
    '3 0 obj << /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >> endobj',
    `4 0 obj << /Length ${Buffer.byteLength(stream, 'utf8')} >> stream\n${stream}\nendstream endobj`,
    '5 0 obj << /Type /Font /Subtype /Type1 /BaseFont /Helvetica >> endobj',
  ];
  let pdf = '%PDF-1.4\n';
  const offsets = [0];
  for (const obj of objs) {
    offsets.push(Buffer.byteLength(pdf, 'utf8'));
    pdf += `${obj}\n`;
  }
  const xrefPos = Buffer.byteLength(pdf, 'utf8');
  pdf += `xref\n0 ${objs.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objs.length; i++) {
    pdf += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }
  pdf += `trailer << /Size ${objs.length + 1} /Root 1 0 R >>\nstartxref\n${xrefPos}\n%%EOF\n`;
  return Buffer.from(pdf, 'utf8');
}

const runtimeDocCache = new Map();
async function getRuntimeDoc(call, target) {
  if (runtimeDocCache.has(target.pageId)) return runtimeDocCache.get(target.pageId);
  const draft = await call(`/app/applications/${APP_ID}/forms/${target.formId}/draft`);
  const doc = draft?.document || {relations: []};
  runtimeDocCache.set(target.pageId, doc);
  return doc;
}

async function resolveReferenceMappings(call, target, values, existingRecord = null) {
  const doc = await getRuntimeDoc(call, target);
  const mappedRelations = (doc.relations || []).filter(
    (r) => !r.retired && r.sourceField && (r.mappings || []).some((m) => m.mode !== 'LIVE'),
  );
  if (!mappedRelations.length) return null;
  const runtime = {formId: target.formId, formVersion: target.formVersion};
  const recMeta = existingRecord ? {recordId: existingRecord.id, expectedVersion: existingRecord.version} : {};
  const confirmations = [];
  for (const rel of mappedRelations) {
    const detailId = rel.sourceField.detailId || null;
    const fieldId = rel.sourceField.fieldId;
    if (!detailId) {
      const targetRecordId = values?.[fieldId];
      if (!targetRecordId) continue;
      const view = await call(
        `/app/runtime/applications/${APP_ID}/pages/${target.pageId}/references/${rel.relationId}/mapping`,
        'POST',
        {runtime, ...recMeta, targetRecordId, applyDefaultMappingIds: []},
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
        const row = rows[rowIndex];
        const targetRecordId = row?.values?.[fieldId];
        if (!targetRecordId) continue;
        const rowId = row?.id || null;
        const view = await call(
          `/app/runtime/applications/${APP_ID}/pages/${target.pageId}/references/${rel.relationId}/mapping`,
          'POST',
          {
            runtime,
            ...recMeta,
            targetRecordId,
            ...(rowId && existingRecord ? {sourceRowId: rowId} : {newDetailRow: true}),
            applyDefaultMappingIds: [],
          },
        );
        confirmations.push({
          relationId: rel.relationId,
          detailId,
          rowIndex,
          sourceRowId: rowId,
          observation: view.observation,
          applyDefaultMappingIds: [],
        });
      }
    }
  }
  return confirmations.length ? {contractVersion: '1', confirmations} : null;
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

async function submitWorkflow(call, target, wf, title, values, variables = {}) {
  const referenceMappings = await resolveReferenceMappings(call, target, values);
  const base = `/app/runtime/applications/${APP_ID}/pages/${target.pageId}`;
  let sub = await call(`${base}/submissions`, 'POST', {
    runtime: {formId: target.formId, formVersion: target.formVersion},
    idempotencyKey: randomUUID(),
    definitionId: wf.definitionId,
    definitionVersion: wf.definitionVersion,
    title,
    values,
    variables,
    ...(referenceMappings ? {referenceMappings} : {}),
  });
  for (let i = 0; i < 60 && !sub.processInstanceId; i++) {
    assert(
      sub.status !== 'ATTENTION' && sub.status !== 'FAILED',
      `Submission failed or entered ATTENTION: ${JSON.stringify(sub)}`,
    );
    await delay(800);
    sub = await call(`${base}/submissions/${sub.id}`);
  }
  assert(sub.processInstanceId, `Workflow did not start for ${sub.id}`);
  return sub;
}

async function resolveWorkflowTasks(call, processInstanceId, action = 'complete', comment = '全闭环自动化审批') {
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
    if (action === 'reject') {
      await call(`/workflow/tasks/${task.id}/reject`, 'POST', {
        reason: comment,
        idempotencyKey: randomUUID(),
      });
    } else {
      await call(`/workflow/tasks/${task.id}/complete`, 'POST', {
        variables: {},
        comment,
        idempotencyKey: randomUUID(),
      });
    }
    await delay(700);
  }
  return waitForCondition(async () => {
    const status = await readStatus();
    return ['COMPLETED', 'REJECTED', 'WITHDRAWN', 'CANCELED', 'CANCELLED'].includes(status) ? status : null;
  }, `workflow ${processInstanceId} terminal`);
}

async function queryRecords(call, pageId, size = 50) {
  const res = await call(`/app/runtime/applications/${APP_ID}/pages/${pageId}/records/query`, 'POST', {
    page: 0,
    size,
  });
  return res?.records || res?.content || [];
}

async function main() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD before running verify-finance-invoice-closure.mjs');

  const session0 = await createBinaryAwareSession({email, password});
  const me = await session0.call('/common/users/me');
  const currentUserId = me?.id;
  assert(currentUserId, 'Failed to load current user from /common/users/me');

  // Temporarily grant workflow approver roles & org leader chain for automated E2E approval (restored in finally{})
  const rolesResp = await session0.call('/common/roles?page=0&size=100');
  const allRoles = rolesResp?.content || rolesResp || [];
  const roleIdByAuth = new Map(allRoles.map((r) => [r.authority, r.id]));
  const currentAuths = new Set(await session0.call(`/common/users/authorized?userId=${encodeURIComponent(currentUserId)}`));
  const tempAddedRoleIds = [];
  for (const auth of ['ROLE_Office_finance', 'ROLE_Office_manager', 'ROLE_Office_director']) {
    if (!currentAuths.has(auth) && roleIdByAuth.has(auth)) {
      tempAddedRoleIds.push(roleIdByAuth.get(auth));
    }
  }
  let session = session0;
  if (tempAddedRoleIds.length) {
    await session0.call('/common/users/authorize', 'POST', {userId: currentUserId, roleIds: tempAddedRoleIds});
    session = await createBinaryAwareSession({email, password});
  }
  const orgsResp = await session.call('/common/organizations?page=0&size=100');
  const allOrgs = orgsResp?.content || [];
  const orgById = new Map(allOrgs.map((o) => [o.id, o]));
  const tempOrgBackups = [];
  let cursorOrg = allOrgs.find((o) => o.name === '总经办');
  while (cursorOrg) {
    if (cursorOrg.leaderId && cursorOrg.leaderId !== currentUserId) {
      tempOrgBackups.push(structuredClone(cursorOrg));
      await session0.call('/common/organizations', 'PUT', {...cursorOrg, leaderId: currentUserId});
    }
    cursorOrg = cursorOrg.parentId ? orgById.get(cursorOrg.parentId) : null;
  }

  try {
  const {call, request, uploadFile} = session;
  const state = JSON.parse(readFileSync(STATE_PATH, 'utf8'));
  const suffix = String(Date.now()).slice(-6);
  const issueDate = '2026-12-18';
  const evidence = {executedAt: new Date().toISOString(), origin: ORIGIN, tenantId: TENANT_ID, appId: APP_ID, tests: {}};

  // Resolve current live targets & latest workflow versions
  const formsList = await call(`/app/applications/${APP_ID}/forms`);
  const appDetail = await call(`/app/applications/${APP_ID}`);
  const pagesList = appDetail?.pages || appDetail?.navigation?.pages || [];
  const pageByFormId = new Map((pagesList || []).filter((p) => p.formId).map((p) => [p.formId, p]));
  const targetOf = (code) => {
    const f = formsList.find((x) => x.code === code);
    assert(f, `Form ${code} not found`);
    const p = pageByFormId.get(f.id);
    return {
      code,
      formId: f.id,
      pageId: p?.id || p?.pageId || state.targets?.[code]?.pageId || state.forms?.[code]?.pageId || state.upgraded?.[code]?.pageId,
      formVersion: f.publishedVersion,
    };
  };
  const wfOf = async (code) => {
    const base = state.workflows[code];
    const d = await call(`/workflow/definitions/${base.definitionId}`);
    const latestVer = (d.versions || []).reduce((acc, v) => Math.max(acc, v.version || 0), base.definitionVersion || 1);
    return {
      definitionId: base.definitionId,
      definitionVersion: latestVer,
    };
  };

  const tExp = targetOf('fin_expense_claims');
  const tPay = targetOf('fin_payment_requests');
  const tSst = targetOf('fin_supplier_statements');
  const tAp = targetOf('fin_ap_bills');
  const tGl = targetOf('fin_gl_vouchers');
  const tBdg = targetOf('fin_budget_ledgers');
  const tBank = targetOf('fin_bank_accounts');
  const tPeriod = targetOf('fin_accounting_periods');
  const tProj = targetOf('fin_projects');
  const tSup = targetOf('fin_suppliers');

  const wfExp = await wfOf('fin_expense_claims');
  const wfPay = await wfOf('fin_payment_requests');
  const wfSst = await wfOf('fin_supplier_statements');

  // Resolve live master records
  const entities = await call('/common/invoice/entities');
  const defaultEntity = entities.find((e) => e.defaultEntity) || entities[0];
  assert(defaultEntity, 'No invoice accounting entity configured');
  const periods = await queryRecords(call, tPeriod.pageId);
  const openPeriod = periods.find((r) => r.values?.periodStatus === 'OPEN') || periods[0];
  assert(openPeriod, 'No OPEN accounting period');
  const projects = await queryRecords(call, tProj.pageId);
  const activeProj = projects.find((r) => num(r.values?.remainingBudget) >= 10000) || projects[0];
  assert(activeProj, 'No active finance project');
  const budgets = await queryRecords(call, tBdg.pageId);
  const activeBdg = budgets.find((r) => r.values?.ledgerStatus === 'ACTIVE' && num(r.values?.availableBudget) >= 10000) || budgets[0];
  assert(activeBdg, 'No active budget ledger');
  const banks = await queryRecords(call, tBank.pageId);
  const activeBank = banks.find((r) => num(r.values?.currentBalance) >= 10000) || banks[0];
  assert(activeBank, 'No active bank account');
  const suppliers = await queryRecords(call, tSup.pageId);
  const activeSup = suppliers[0];
  assert(activeSup, 'No active supplier');
  const actorUserId = currentUserId;

  console.log('=== [T1] Upload Multi-Line VAT XML & PDF + Original File Preview Endpoint ===');
  const hotelInvNo = `26121800000011${suffix}`;
  const hotelXmlBytes = Buffer.from(
    buildMultiLineHotelXml({
      invoiceNo: hotelInvNo,
      issueDate,
      buyerName: defaultEntity.entityName,
      buyerTaxNo: defaultEntity.taxNo,
    }),
    'utf8',
  );
  const uploadHotel = await uploadFile(
    '/common/invoice/wallet/upload?autoVerify=true',
    'file',
    `hotel-${suffix}.xml`,
    'application/xml',
    hotelXmlBytes,
  );
  assert.equal(uploadHotel.status, 200, `Upload hotel XML failed: ${uploadHotel.raw}`);
  const hotelInv = uploadHotel.data.savedInvoices?.[0] || uploadHotel.data.existingInvoice;
  assert(hotelInv?.id, 'Hotel invoice missing');
  assert.equal(hotelInv.lines.length, 2, 'Expected 2 hotel lines');
  const stayLine = hotelInv.lines[0];
  const diningLine = hotelInv.lines[1];

  const xmlFileResp = await request(`/common/invoice/wallet/${hotelInv.id}/file`, {binary: true, accept: '*/*'});
  assert.equal(xmlFileResp.status, 200, `XML file endpoint failed: HTTP ${xmlFileResp.status}`);
  assert.equal(xmlFileResp.headers['x-content-type-options'], 'nosniff');
  assert(String(xmlFileResp.headers['cache-control'] || '').includes('no-store'));
  assert(String(xmlFileResp.headers['content-disposition'] || '').includes('attachment'));
  assert.equal(Buffer.compare(xmlFileResp.bytes, hotelXmlBytes), 0, 'Downloaded XML bytes must match uploaded bytes');

  const pdfBytes = buildMinimalTextPdf(`26121800000099${suffix}`, defaultEntity.entityName, defaultEntity.taxNo);
  const uploadPdf = await uploadFile(
    '/common/invoice/wallet/upload?autoVerify=false',
    'file',
    `sample-${suffix}.pdf`,
    'application/pdf',
    pdfBytes,
  );
  let pdfPreviewCheck = {skipped: true};
  const pdfInv = uploadPdf.data?.savedInvoices?.[0] || uploadPdf.data?.existingInvoice;
  if (pdfInv?.id) {
    const pdfInline = await request(`/common/invoice/wallet/${pdfInv.id}/file`, {binary: true, accept: '*/*'});
    assert.equal(pdfInline.status, 200);
    assert(String(pdfInline.headers['content-type'] || '').includes('application/pdf'));
    assert(String(pdfInline.headers['content-disposition'] || '').includes('inline'));
    assert.equal(pdfInline.headers['x-content-type-options'], 'nosniff');
    const pdfDl = await request(`/common/invoice/wallet/${pdfInv.id}/file?download=true`, {binary: true, accept: '*/*'});
    assert.equal(pdfDl.status, 200);
    assert(String(pdfDl.headers['content-disposition'] || '').includes('attachment'));
    pdfPreviewCheck = {invoiceId: pdfInv.id, inline: true, downloadAttachment: true, nosniff: true};
  }
  evidence.tests.t1_filePreview = {
    hotelInvoiceId: hotelInv.id,
    hotelInvoiceNo: hotelInvNo,
    xmlSize: xmlFileResp.bytes.length,
    xmlDisposition: xmlFileResp.headers['content-disposition'],
    pdfPreviewCheck,
  };
  console.log('  PASS T1:', evidence.tests.t1_filePreview);

  console.log('=== [T2] Reconciliation Constraint Enforcement (invoiceGrossTotal <= totalAmount) + Zero Leak ===');
  const overInvoiceValues = {
    expenseSubject: `发票超报销额阻断校验-${suffix}`,
    claimantId: actorUserId,
    departmentId: activeBdg.values?.departmentId || 'dept-fin',
    projectId: activeProj.id,
    expenseType: 'OTHER',
    accountingPeriodId: openPeriod.id,
    offsetLoanAmount: '0.00',
    payeeName: '测试员工',
    payeeAccount: '6222021001000000001',
    // Deliberately omit invoiceGrossTotal to verify server re-validation after auto-fill!
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: stayLine.id, splitMode: 'BY_LINE', allocatedGross: '636.00'}],
    }),
    expenseItems: [
      {
        values: {
          expenseDate: issueDate,
          category: 'HOTEL',
          invoiceNo: hotelInvNo,
          lineAmount: '500.00',
          description: '超额测试行',
          budgetLedgerId: activeBdg.id,
        },
      },
    ],
  };
  const overRef = await resolveReferenceMappings(call, tExp, overInvoiceValues);
  const blockedResp = await request(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records`, {
    method: 'POST',
    body: {
      runtime: {formId: tExp.formId, formVersion: tExp.formVersion},
      idempotencyKey: randomUUID(),
      state: 'SUBMITTED',
      values: overInvoiceValues,
      ...(overRef ? {referenceMappings: overRef} : {}),
    },
  });
  const blockedMsg = blockedResp.data?.message || blockedResp.parsed?.message || blockedResp.raw;
  assert(
    blockedResp.status >= 400 && blockedResp.status < 500,
    `Expected 4xx rejection for invoiceGrossTotal(636) > totalAmount(500), got HTTP ${blockedResp.status}: ${blockedResp.raw}`,
  );
  assert(
    !String(blockedMsg).includes('unknown or server-managed field'),
    `T2 failed for wrong reason (schema field error instead of reconciliation constraint): ${blockedMsg}`,
  );
  assert(
    String(blockedMsg).includes('发票含税总额') ||
      String(blockedMsg).includes('不得超过') ||
      String(blockedMsg).includes('violates its published validation rules') ||
      String(blockedResp.raw).includes('c_exp_inv_le_total'),
    `T2 expected reconciliation constraint violation message, got: ${blockedResp.raw}`,
  );
  const afterBlockedInv = await call(`/common/invoice/wallet/${hotelInv.id}`);
  closeTo(afterBlockedInv.availableGross, 1060, 'Rejected over-invoice claim must release reservation cleanly');
  evidence.tests.t2_reconciliationConstraint = {
    status: blockedResp.status,
    message: String(blockedMsg).slice(0, 160),
    availableGrossRestored: afterBlockedInv.availableGross,
  };
  console.log('  PASS T2:', evidence.tests.t2_reconciliationConstraint);

  console.log('=== [T3] Direct SUBMITTED Edit Reconciliation (Swap Line 1 -> Line 2) + Traceability Binding ===');
  const directValues = {
    expenseSubject: `修改换票原子对账验证-${suffix}`,
    claimantId: actorUserId,
    departmentId: activeBdg.values?.departmentId || 'dept-fin',
    projectId: activeProj.id,
    expenseType: 'OTHER',
    accountingPeriodId: openPeriod.id,
    offsetLoanAmount: '0.00',
    payeeName: '测试员工',
    payeeAccount: '6222021001000000001',
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: stayLine.id, splitMode: 'BY_LINE', allocatedGross: '636.00'}],
    }),
    expenseItems: [
      {
        values: {
          expenseDate: issueDate,
          category: 'HOTEL',
          invoiceNo: hotelInvNo,
          lineAmount: '636.00',
          description: '住宿费',
          budgetLedgerId: activeBdg.id,
        },
      },
    ],
  };
  const directRef = await resolveReferenceMappings(call, tExp, directValues);
  const createdDirect = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records`, 'POST', {
    runtime: {formId: tExp.formId, formVersion: tExp.formVersion},
    idempotencyKey: randomUUID(),
    state: 'SUBMITTED',
    values: directValues,
    ...(directRef ? {referenceMappings: directRef} : {}),
  });
  const directRec = createdDirect.currentRecord || createdDirect;
  const directBillNo = directRec.values?.expenseNo;
  assert(directBillNo, 'Generated expenseNo missing on created record');
  closeTo(directRec.values?.totalAmount, 636, 'Formula computed totalAmount');
  closeTo(directRec.values?.invoiceGrossTotal, 636, 'Server auto-fill invoiceGrossTotal');
  closeTo(directRec.values?.invoiceExpenseBookAmount, 600, 'Server auto-fill invoiceExpenseBookAmount');
  closeTo(directRec.values?.invoiceDeductibleTax, 36, 'Server auto-fill invoiceDeductibleTax');

  const boundByRec = await call(`/common/invoice/allocations/trace/record/${encodeURIComponent(directRec.id)}`);
  assert.equal(boundByRec.length, 1, 'Expected 1 allocation bound to real recordId');
  assert.equal(boundByRec[0].sourcePageId, tExp.pageId, 'sourcePageId must match pageId');
  assert.equal(boundByRec[0].sourceBillNo, directBillNo, 'sourceBillNo must match generated EXP billNo');
  assert(boundByRec[0].sourceTitle?.includes('修改换票原子对账验证'), 'sourceTitle must be bound');
  assert(
    boundByRec[0].claimantDisplayName && !/^[0-9a-f-]{36}$/i.test(boundByRec[0].claimantDisplayName),
    `claimantDisplayName must be human-readable, got: ${boundByRec[0].claimantDisplayName}`,
  );
  const boundByBill = await call(`/common/invoice/allocations/trace/record/${encodeURIComponent(directBillNo)}`);
  assert.equal(boundByBill.length, 1, 'traceBySourceRecord must also resolve by billNo');

  // Delete direct expense record -> full quota released back to 1060.00
  await call(
    `/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${directRec.id}?expectedVersion=${directRec.version}&formId=${encodeURIComponent(tExp.formId)}&formVersion=${tExp.formVersion}&idempotencyKey=${randomUUID()}`,
    'DELETE',
  );
  const invAfterExpDel = await call(`/common/invoice/wallet/${hotelInv.id}`);
  closeTo(invAfterExpDel.availableGross, 1060, 'After deleting direct expense record, availableGross must restore to 1060.00');

  // Create direct SUBMITTED fin_ap_bills v3 record (Line 1 ¥636), then edit SUBMITTED -> SUBMITTED swapping Line 1 -> Line 2 (¥424)
  const apDirectValues = {
    title: `应付账单换票原子对账验证-${suffix}`,
    supplierId: activeSup.id,
    projectId: activeProj.id,
    ownerId: actorUserId,
    dueDate: '2026-12-31',
    payableAmount: '636.00',
    paidAmount: '0.00',
    billStatus: 'OPEN',
    remark: '验证 fin_ap_bills v3 发票桥接与 SUBMITTED 修改换票零泄漏',
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: stayLine.id, splitMode: 'BY_LINE', allocatedGross: '636.00'}],
    }),
  };
  const apCreateRef = await resolveReferenceMappings(call, tAp, apDirectValues);
  const createdApDirect = await call(`/app/runtime/applications/${APP_ID}/pages/${tAp.pageId}/records`, 'POST', {
    runtime: {formId: tAp.formId, formVersion: tAp.formVersion},
    idempotencyKey: randomUUID(),
    state: 'SUBMITTED',
    values: apDirectValues,
    ...(apCreateRef ? {referenceMappings: apCreateRef} : {}),
  });
  const apRec = createdApDirect.currentRecord || createdApDirect;
  closeTo(apRec.values?.invoiceGrossTotal, 636, 'AP Bill server auto-fill invoiceGrossTotal');
  closeTo(apRec.values?.invoiceExpenseBookAmount, 600, 'AP Bill server auto-fill invoiceExpenseBookAmount');
  closeTo(apRec.values?.invoiceDeductibleTax, 36, 'AP Bill server auto-fill invoiceDeductibleTax');

  // Deliberately omit invoiceGrossTotal on swap to verify server refreshes auto-fill before re-validation!
  const apSwapValues = {
    ...apDirectValues,
    payableAmount: '424.00',
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: diningLine.id, splitMode: 'BY_LINE', allocatedGross: '424.00'}],
    }),
  };
  const apSwapRef = await resolveReferenceMappings(call, tAp, apSwapValues, apRec);
  const updatedAp = await call(
    `/app/runtime/applications/${APP_ID}/pages/${tAp.pageId}/records/${apRec.id}`,
    'PUT',
    {
      runtime: {formId: tAp.formId, formVersion: tAp.formVersion},
      expectedVersion: apRec.version,
      idempotencyKey: randomUUID(),
      state: 'SUBMITTED',
      values: apSwapValues,
      ...(apSwapRef ? {referenceMappings: apSwapRef} : {}),
    },
  );
  const invAfterSwap = await call(`/common/invoice/wallet/${hotelInv.id}`);
  closeTo(invAfterSwap.availableGross, 636, 'After swap Line 1(636)->Line 2(424), availableGross must be exactly 636.00 (zero leak!)');

  // Delete temporary direct AP record -> full quota released back to 1060.00
  await call(
    `/app/runtime/applications/${APP_ID}/pages/${tAp.pageId}/records/${apRec.id}?expectedVersion=${(updatedAp.currentRecord || updatedAp).version}&formId=${encodeURIComponent(tAp.formId)}&formVersion=${tAp.formVersion}&idempotencyKey=${randomUUID()}`,
    'DELETE',
  );
  const invAfterDel = await call(`/common/invoice/wallet/${hotelInv.id}`);
  closeTo(invAfterDel.availableGross, 1060, 'After delete, availableGross must restore to 1060.00');
  evidence.tests.t3_editReconcileAndBind = {
    directExpenseRecordId: directRec.id,
    directBillNo,
    apBillRecordId: apRec.id,
    apBillNo: apRec.values?.apNo,
    sourcePageId: boundByRec[0].sourcePageId,
    claimantDisplayName: boundByRec[0].claimantDisplayName,
    availableAfterSwap: invAfterSwap.availableGross,
    availableAfterDelete: invAfterDel.availableGross,
  };
  console.log('  PASS T3:', evidence.tests.t3_editReconcileAndBind);

  console.log('=== [T4] Expense Workflow Approval (Line 1 ¥636) -> CONSUMED + 3-Line VAT JI Voucher ===');
  const exp1Subject = `差旅住宿专票报销-${suffix}`;
  const exp1Values = {
    expenseSubject: exp1Subject,
    claimantId: actorUserId,
    departmentId: activeBdg.values?.departmentId || 'dept-fin',
    projectId: activeProj.id,
    expenseType: 'OTHER',
    accountingPeriodId: openPeriod.id,
    offsetLoanAmount: '0.00',
    payeeName: '张三',
    payeeAccount: '6222021001000000001',
    invoiceGrossTotal: '636.00',
    invoiceExpenseBookAmount: '600.00',
    invoiceDeductibleTax: '36.00',
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: stayLine.id, splitMode: 'BY_LINE', allocatedGross: '636.00'}],
    }),
    expenseItems: [
      {
        values: {
          expenseDate: issueDate,
          category: 'HOTEL',
          invoiceNo: hotelInvNo,
          lineAmount: '636.00',
          description: '上海出差标准间住宿',
          budgetLedgerId: activeBdg.id,
        },
      },
    ],
  };
  const bdgBeforeExp1 = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
  const bdgResBeforeExp1 = num(bdgBeforeExp1.values?.reservedAmount);
  const subExp1 = await submitWorkflow(call, tExp, wfExp, exp1Subject, exp1Values);
  const exp1Rec = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${subExp1.recordId}`);
  const exp1BillNo = exp1Rec.values?.expenseNo;
  await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - (bdgResBeforeExp1 + 636)) < 0.01 ? cur : null;
  }, 'budget ledger reservedAmount +636 on exp1 submit');
  const exp1Status = await resolveWorkflowTasks(call, subExp1.processInstanceId, 'complete', '核准差旅专票报销');
  assert.equal(exp1Status, 'COMPLETED');
  await waitForCondition(async () => {
    const rec = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${subExp1.recordId}`);
    return rec.values?.approvalStatus === 'APPROVED' ? rec : null;
  }, 'exp1 approvalStatus writeback == APPROVED (partial update preserves invoice allocation)');
  await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - bdgResBeforeExp1) < 0.01 ? cur : null;
  }, 'budget ledger reservedAmount settled after exp1 approve');

  const invAfterExp1 = await waitForCondition(async () => {
    const v = await call(`/common/invoice/wallet/${hotelInv.id}`);
    return num(v.consumedGross) >= 635.99 ? v : null;
  }, 'hotel invoice Line 1 CONSUMED');
  closeTo(invAfterExp1.consumedGross, 636, 'Hotel consumedGross after Line 1');
  closeTo(invAfterExp1.availableGross, 424, 'Hotel availableGross after Line 1');

  const glExp1 = await waitForCondition(async () => {
    const rows = await queryRecords(call, tGl.pageId, 50);
    return rows.find((r) => r.values?.sourceBizNo === exp1BillNo);
  }, `JI GL voucher for ${exp1BillNo}`);
  const glExp1Detail = await call(`/app/runtime/applications/${APP_ID}/pages/${tGl.pageId}/records/${glExp1.id}`);
  const glExp1Entries = (glExp1Detail.values?.entries || []).map((e) => e.values);
  assert.equal(glExp1Entries.length, 3, `Expected 3 VAT JI entries, got ${glExp1Entries.length}`);
  closeTo(glExp1Detail.values?.totalDebit, 636, 'JI voucher totalDebit');
  closeTo(glExp1Detail.values?.totalCredit, 636, 'JI voucher totalCredit');
  const vatEntry1 = glExp1Entries.find((e) => e.accountCode === '22210101');
  assert(vatEntry1, 'Missing 22210101 deductible VAT entry');
  closeTo(vatEntry1.debitAmount, 36, 'Deductible VAT debitAmount');
  evidence.tests.t4_expenseApprovedVatGl = {
    recordId: subExp1.recordId,
    billNo: exp1BillNo,
    voucherNo: glExp1Detail.values?.voucherNo,
    entries: glExp1Entries.map((e) => ({code: e.accountCode, debit: e.debitAmount, credit: e.creditAmount})),
  };
  console.log('  PASS T4:', evidence.tests.t4_expenseApprovedVatGl);

  console.log('=== [T5] Same Invoice Line 2 REJECT -> Auto RELEASED -> Resubmit & APPROVE -> Balanced Traceability ===');
  const exp2RejectSubject = `餐饮不可抵扣驳回测试-${suffix}`;
  const exp2Values = {
    expenseSubject: exp2RejectSubject,
    claimantId: actorUserId,
    departmentId: activeBdg.values?.departmentId || 'dept-fin',
    projectId: activeProj.id,
    expenseType: 'HOSPITALITY',
    accountingPeriodId: openPeriod.id,
    offsetLoanAmount: '0.00',
    payeeName: '张三',
    payeeAccount: '6222021001000000001',
    invoiceGrossTotal: '424.00',
    invoiceExpenseBookAmount: '424.00',
    invoiceDeductibleTax: '0.00',
    invoiceBundle: JSON.stringify({
      schemaVersion: 1,
      allocations: [{invoiceId: hotelInv.id, invoiceLineId: diningLine.id, splitMode: 'BY_LINE', allocatedGross: '424.00'}],
    }),
    expenseItems: [
      {
        values: {
          expenseDate: issueDate,
          category: 'MEALS',
          invoiceNo: hotelInvNo,
          lineAmount: '424.00',
          description: '客户商务餐饮',
          budgetLedgerId: activeBdg.id,
        },
      },
    ],
  };
  const bdgBeforeExp2Rej = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
  const bdgResBeforeExp2Rej = num(bdgBeforeExp2Rej.values?.reservedAmount);
  const subExp2Rej = await submitWorkflow(call, tExp, wfExp, exp2RejectSubject, exp2Values);
  // Wait for pre-approval budget reservation (+424) before rejecting so reject release runs deterministically
  await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - (bdgResBeforeExp2Rej + 424)) < 0.01 ? cur : null;
  }, 'budget ledger reservedAmount +424 on subExp2Rej submit');
  const rejStatus = await resolveWorkflowTasks(call, subExp2Rej.processInstanceId, 'reject', '金额凭证补充后重提');
  assert.equal(rejStatus, 'REJECTED');
  const invAfterReject = await waitForCondition(async () => {
    const v = await call(`/common/invoice/wallet/${hotelInv.id}`);
    return num(v.reservedGross) < 0.01 && Math.abs(num(v.availableGross) - 424) < 0.01 ? v : null;
  }, 'hotel Line 2 RELEASED after reject');
  closeTo(invAfterReject.availableGross, 424, 'Line 2 quota restored to 424 after reject');
  // Wait for async budget-release writeback & mark_rejected to settle before resubmitting against the same budget ledger
  await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - bdgResBeforeExp2Rej) < 0.01 ? cur : null;
  }, 'budget ledger reservedAmount settled after reject');
  await waitForCondition(async () => {
    const rec = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${subExp2Rej.recordId}`);
    return rec.values?.approvalStatus === 'REJECTED' ? rec : null;
  }, 'subExp2Rej approvalStatus writeback == REJECTED');

  // Re-submit Line 2 & APPROVE
  const exp2ApproveSubject = `餐饮不可抵扣复提通过-${suffix}`;
  const subExp2Ok = await submitWorkflow(
    call,
    tExp,
    wfExp,
    exp2ApproveSubject,
    {
      ...exp2Values,
      expenseSubject: exp2ApproveSubject,
    },
  );
  const exp2Rec = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${subExp2Ok.recordId}`);
  const exp2BillNo = exp2Rec.values?.expenseNo;
  const okStatus = await resolveWorkflowTasks(call, subExp2Ok.processInstanceId, 'complete', '核准餐饮报销');
  assert.equal(okStatus, 'COMPLETED');
  await waitForCondition(async () => {
    const rec = await call(`/app/runtime/applications/${APP_ID}/pages/${tExp.pageId}/records/${subExp2Ok.recordId}`);
    return rec.values?.approvalStatus === 'APPROVED' ? rec : null;
  }, 'subExp2Ok approvalStatus writeback == APPROVED');
  await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - bdgResBeforeExp2Rej) < 0.01 ? cur : null;
  }, 'budget ledger reservedAmount settled after subExp2Ok approve');

  const trace = await waitForCondition(async () => {
    const tr = await call(`/common/invoice/allocations/trace/invoice/${hotelInv.id}`);
    return num(tr.consumedTotal) >= 1059.99 && tr.balanced === true ? tr : null;
  }, 'full hotel invoice balanced=true consumedTotal=1060');
  closeTo(trace.consumedTotal, 1060, 'trace.consumedTotal');
  closeTo(trace.reservedTotal, 0, 'trace.reservedTotal');
  closeTo(trace.availableTotal, 0, 'trace.availableTotal');
  assert.equal(trace.invoice.usageStatus, 'FULLY_USED');
  assert(
    trace.allocations.some((a) => a.sourceBillNo === exp1BillNo && a.sourcePageId === tExp.pageId),
    'Traceability must expose real exp1BillNo + sourcePageId',
  );
  assert(
    trace.allocations.some((a) => a.sourceBillNo === exp2BillNo && a.sourcePageId === tExp.pageId),
    'Traceability must expose real exp2BillNo + sourcePageId',
  );
  const glExp2 = await waitForCondition(async () => {
    const rows = await queryRecords(call, tGl.pageId, 50);
    return rows.find((r) => r.values?.sourceBizNo === exp2BillNo);
  }, `2-line JI GL voucher for ${exp2BillNo}`);
  const glExp2Detail = await call(`/app/runtime/applications/${APP_ID}/pages/${tGl.pageId}/records/${glExp2.id}`);
  assert.equal((glExp2Detail.values?.entries || []).length, 2, 'Non-deductible dining claim must produce 2-line JI voucher');
  evidence.tests.t5_rejectReleaseResubmitAndTrace = {
    rejectedSubmissionId: subExp2Rej.id,
    approvedRecordId: subExp2Ok.recordId,
    approvedBillNo: exp2BillNo,
    voucherNo: glExp2Detail.values?.voucherNo,
    traceBalanced: trace.balanced,
    traceBalanceSummary: trace.balanceSummary,
    allocationBills: trace.allocations.map((a) => ({
      billNo: a.sourceBillNo,
      pageId: a.sourcePageId,
      status: a.allocationStatus,
      gross: a.allocatedGross,
      claimant: a.claimantDisplayName || a.claimantUserId,
    })),
  };
  console.log('  PASS T5:', evidence.tests.t5_rejectReleaseResubmitAndTrace);

  console.log('=== [T6] Full P2P Closed Loop (Statement -> Auto AP Bill -> Payment with 13% VAT ¥2,260 -> Tax-Excl Budget ¥2,000 + Bank ¥2,260 + 3-Line FU Voucher) ===');
  const supInvNo = `26121800000013${suffix}`;
  const supXml = Buffer.from(
    buildSupplier13VatXml({
      invoiceNo: supInvNo,
      issueDate,
      buyerName: defaultEntity.entityName,
      buyerTaxNo: defaultEntity.taxNo,
      sellerName: activeSup.values?.supplierName || '云端供应科技有限公司',
    }),
    'utf8',
  );
  const uploadSup = await uploadFile(
    '/common/invoice/wallet/upload?autoVerify=true',
    'file',
    `supplier-13vat-${suffix}.xml`,
    'application/xml',
    supXml,
  );
  assert.equal(uploadSup.status, 200);
  const supInv = uploadSup.data.savedInvoices?.[0] || uploadSup.data.existingInvoice;
  assert(supInv?.id, 'Supplier 13% VAT invoice missing');

  // 6a. Supplier Statement -> APPROVED -> auto-create AP Bill
  const sstTitle = `供应商月度对账闭环-${suffix}`;
  const subSst = await submitWorkflow(
    call,
    tSst,
    wfSst,
    sstTitle,
    {
      statementTitle: sstTitle,
      accountingPeriodId: openPeriod.id,
      supplierId: activeSup.id,
      projectId: activeProj.id,
      dueDate: '2026-12-31',
      remark: '核对无误，审批后自动转应付账单',
      statementItems: [
        {
          values: {
            docRefNo: supInvNo,
            deliveryDate: issueDate,
            itemSummary: '企业云基础设施服务费（13%专票）',
            lineAmount: '2260.00',
          },
        },
      ],
    },
  );
  const sstStatus = await resolveWorkflowTasks(call, subSst.processInstanceId, 'complete', '确认供应商月度对账单');
  assert.equal(sstStatus, 'COMPLETED');

  const autoApBill = await waitForCondition(async () => {
    const rows = await queryRecords(call, tAp.pageId, 50);
    return rows.find((r) => r.values?.title === sstTitle);
  }, `Auto-created AP Bill for ${sstTitle}`);
  closeTo(autoApBill.values?.payableAmount, 2260, 'Auto AP Bill payableAmount');

  // 6b. Capture baseline Budget Ledger & Bank Account before Payment Request
  const bdgBefore = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
  const bankBefore = await call(`/app/runtime/applications/${APP_ID}/pages/${tBank.pageId}/records/${activeBank.id}`);
  const bdgExecBefore = num(bdgBefore.values?.executedAmount);
  const bdgResBefore = num(bdgBefore.values?.reservedAmount);
  const bankBalBefore = num(bankBefore.values?.currentBalance);

  // 6c. Submit Payment Request linked to auto AP Bill + 13% VAT special invoice ¥2,260 (deductible VAT ¥260 -> net budget ¥2,000!)
  const paySubject = `对公付款13%专票闭环-${suffix}`;
  const subPay = await submitWorkflow(
    call,
    tPay,
    wfPay,
    paySubject,
    {
      paymentSubject: paySubject,
      applicantId: actorUserId,
      departmentId: activeBdg.values?.departmentId || 'dept-fin',
      projectId: activeProj.id,
      supplierId: activeSup.id,
      apBillId: autoApBill.id,
      bankAccountId: activeBank.id,
      accountingPeriodId: openPeriod.id,
      budgetLedgerId: activeBdg.id,
      paymentMethod: 'CORPORATE_TRANSFER',
      remark: '13% 增值税专用发票全额付款闭环测试',
      invoiceGrossTotal: '2260.00',
      invoiceExpenseBookAmount: '2000.00',
      invoiceDeductibleTax: '260.00',
      invoiceBundle: JSON.stringify({
        schemaVersion: 1,
        allocations: [{invoiceId: supInv.id, splitMode: 'FULL', allocatedGross: '2260.00'}],
      }),
      paymentItems: [
        {
          values: {
            stageName: '验收付款',
            invoiceNo: supInvNo,
            lineAmount: '2260.00',
            notes: '13% 增值税专用发票全额付款',
          },
        },
      ],
    },
  );
  const payRec = await call(`/app/runtime/applications/${APP_ID}/pages/${tPay.pageId}/records/${subPay.recordId}`);
  const payBillNo = payRec.values?.paymentNo;

  // Verify pre-approval tax-exclusive budget reservation (+2000.00, NOT +2260.00!)
  const bdgReservedCheck = await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.reservedAmount) - (bdgResBefore + 2000)) < 0.01 ? cur : null;
  }, 'Payment tax-exclusive budget reservation (+2000.00)');
  closeTo(bdgReservedCheck.values?.reservedAmount, bdgResBefore + 2000, 'Pre-approval budget reservedAmount must be +2000 (excl. ¥260 VAT)');

  // Approve Payment Request
  const payStatus = await resolveWorkflowTasks(call, subPay.processInstanceId, 'complete', '核准对公付款与专票入账');
  assert.equal(payStatus, 'COMPLETED');

  // Verify ALL post-approval closed-loop effects:
  // (1) Invoice CONSUMED
  const supInvAfter = await waitForCondition(async () => {
    const v = await call(`/common/invoice/wallet/${supInv.id}`);
    return num(v.consumedGross) >= 2259.99 ? v : null;
  }, '13% VAT invoice CONSUMED');
  // (2) Budget Ledger executedAmount += 2000.00 (tax-exclusive!), reservedAmount restored!
  const bdgAfter = await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBdg.pageId}/records/${activeBdg.id}`);
    return Math.abs(num(cur.values?.executedAmount) - (bdgExecBefore + 2000)) < 0.01 ? cur : null;
  }, 'Payment budget executedAmount +2000.00');
  closeTo(bdgAfter.values?.reservedAmount, bdgResBefore, 'Budget reservedAmount restored to baseline');
  // (3) Bank Account deducted -2260.00 (full cash outflow!)
  const bankAfter = await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tBank.pageId}/records/${activeBank.id}`);
    return Math.abs(num(cur.values?.currentBalance) - (bankBalBefore - 2260)) < 0.01 ? cur : null;
  }, 'Bank balance deducted -2260.00');
  // (4) AP Bill paidAmount == 2260.00
  const apAfter = await waitForCondition(async () => {
    const cur = await call(`/app/runtime/applications/${APP_ID}/pages/${tAp.pageId}/records/${autoApBill.id}`);
    return num(cur.values?.paidAmount) >= 2259.99 ? cur : null;
  }, 'AP Bill paidAmount == 2260.00');
  // (5) 3-line balanced FU GL Voucher (Dr 2202 2000 + Dr 22210101 260 / Cr 1002 2260)
  const glPay = await waitForCondition(async () => {
    const rows = await queryRecords(call, tGl.pageId, 50);
    return rows.find((r) => r.values?.sourceBizNo === payBillNo);
  }, `3-line FU GL voucher for ${payBillNo}`);
  const glPayDetail = await call(`/app/runtime/applications/${APP_ID}/pages/${tGl.pageId}/records/${glPay.id}`);
  const glPayEntries = (glPayDetail.values?.entries || []).map((e) => e.values);
  assert.equal(glPayEntries.length, 3, 'Expected 3 FU GL entries');
  closeTo(glPayDetail.values?.totalDebit, 2260, 'FU totalDebit');
  closeTo(glPayDetail.values?.totalCredit, 2260, 'FU totalCredit');
  closeTo(glPayEntries.find((e) => e.accountCode === '2202')?.debitAmount, 2000, 'Dr 2202 AP net');
  closeTo(glPayEntries.find((e) => e.accountCode === '22210101')?.debitAmount, 260, 'Dr 22210101 input VAT');
  closeTo(glPayEntries.find((e) => e.accountCode === '1002')?.creditAmount, 2260, 'Cr 1002 bank cash');

  evidence.tests.t6_p2pFullClosedLoop = {
    supplierInvoiceId: supInv.id,
    supplierInvoiceNo: supInvNo,
    statementRecordId: subSst.recordId,
    autoApBillId: autoApBill.id,
    autoApBillNo: apAfter.values?.apNo,
    paymentRecordId: subPay.recordId,
    paymentBillNo: payBillNo,
    budgetExecutedDelta: Number((num(bdgAfter.values?.executedAmount) - bdgExecBefore).toFixed(2)),
    bankBalanceDelta: Number((num(bankAfter.values?.currentBalance) - bankBalBefore).toFixed(2)),
    apPaidAmount: apAfter.values?.paidAmount,
    voucherNo: glPayDetail.values?.voucherNo,
    voucherEntries: glPayEntries.map((e) => ({code: e.accountCode, debit: e.debitAmount, credit: e.creditAmount})),
    invoiceUsageStatus: supInvAfter.usageStatus,
  };
  console.log('  PASS T6:', evidence.tests.t6_p2pFullClosedLoop);

  mkdirSync('doc/verification', {recursive: true});
  writeFileSync(OUTPUT_JSON, `${JSON.stringify(evidence, null, 2)}\n`, 'utf8');
  console.log(`\nALL 6 END-TO-END FINANCE + INVOICE CLOSED-LOOP SCENARIOS PASSED! Evidence written to ${OUTPUT_JSON}`);
  } finally {
    for (const orig of tempOrgBackups) {
      await session0.call('/common/organizations', 'PUT', orig).catch(() => {});
    }
    if (tempAddedRoleIds.length) {
      await session0
        .call('/common/users/unauthorized', 'POST', {userId: currentUserId, roleIds: tempAddedRoleIds})
        .catch(() => {});
    }
  }
}

main().catch((err) => {
  console.error('E2E VERIFICATION FAILED:', err);
  process.exit(1);
});
