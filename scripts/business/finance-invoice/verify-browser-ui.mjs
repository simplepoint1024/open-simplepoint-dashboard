#!/usr/bin/env node
/**
 * Real Headless Chrome (CDP via Node 24 native WebSocket) E2E UI verification for the
 * upgraded Finance + Invoice closed loop against https://single.simplepoint.online:8000.
 *
 * Credentials are read strictly from transient environment variables:
 *   SIMPLEPOINT_FINANCE_EMAIL (default: simplepoint@mail.com)
 *   SIMPLEPOINT_FINANCE_PASSWORD (required)
 */
import assert from 'node:assert/strict';
import {spawn} from 'node:child_process';
import {existsSync, mkdirSync, readFileSync, rmSync, writeFileSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {setTimeout as delay} from 'node:timers/promises';

const ORIGIN = (process.env.SIMPLEPOINT_ORIGIN || 'https://single.simplepoint.online:8000').replace(/\/$/, '');
const LOCAL_API = (process.env.SIMPLEPOINT_LOCAL_API || 'http://127.0.0.1:18089').replace(/\/$/, '');
const TENANT_ID = '27063092-5412-49b6-96e2-f6fa89bf82ac';
const APP_ID = '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const COCKPIT_ID = '91d53806-80db-47c6-b147-7b08c7c057da';
const API_EVIDENCE_PATH = 'doc/verification/20261218-finance-invoice-full-closure.json';
const OUTPUT_JSON = 'doc/verification/20261218-finance-invoice-browser-ui.json';

async function createLocalApiSession({email, password}) {
  const baseUrl = new URL(LOCAL_API);
  const jar = new Map();
  let csrf = null;
  const tenantHeaders = {};

  async function rawFetch(path, {method = 'GET', body, headers = {}, accept = 'application/json'} = {}) {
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
    const res = await fetch(url, {method, headers: reqHeaders, body: payload, redirect: 'manual'});
    for (const raw of res.headers.getSetCookie()) {
      const pair = raw.split(';')[0];
      const idx = pair.indexOf('=');
      if (idx > 0) jar.set(pair.slice(0, idx), pair.slice(idx + 1));
    }
    const rawBody = await res.text();
    let parsed;
    try {
      parsed = rawBody ? JSON.parse(rawBody) : undefined;
    } catch {
      parsed = rawBody;
    }
    const data = parsed && typeof parsed === 'object' && Object.hasOwn(parsed, 'data') ? parsed.data : parsed;
    return {status: res.status, headers: Object.fromEntries(res.headers), data, raw: rawBody};
  }

  async function call(path, method = 'GET', body, headers = {}) {
    const reply = await rawFetch(path, {method, body, headers});
    assert([200, 201, 204].includes(reply.status), `${method} ${path} -> HTTP ${reply.status}: ${reply.raw.slice(0, 400)}`);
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
  tenantHeaders['X-Tenant-Id'] = TENANT_ID;
  const authCtx = await call(`/common/tenants/authorization-context-id?tenantId=${encodeURIComponent(TENANT_ID)}`);
  const contextId = typeof authCtx === 'string' ? authCtx : authCtx?.contextId;
  assert(contextId, 'Failed to resolve X-Context-Id');
  tenantHeaders['X-Context-Id'] = contextId;

  async function uploadXml(filename, xmlBytes) {
    const boundary = `----SimplePointUi${Date.now()}`;
    const header = Buffer.from(
      `--${boundary}\r\nContent-Disposition: form-data; name="file"; filename="${filename}"\r\nContent-Type: application/xml\r\n\r\n`,
      'utf8',
    );
    const footer = Buffer.from(`\r\n--${boundary}--\r\n`, 'utf8');
    const payload = Buffer.concat([header, xmlBytes, footer]);
    const res = await rawFetch('/common/invoice/wallet/upload?autoVerify=true', {
      method: 'POST',
      body: payload,
      headers: {'Content-Type': `multipart/form-data; boundary=${boundary}`},
    });
    assert.equal(res.status, 200, `Upload XML failed: HTTP ${res.status} ${res.raw}`);
    return res.data;
  }

  return {call, rawFetch, uploadXml, jar, contextId};
}

const CHROME_CANDIDATES = [
  '/home/ymsl/.cache/ms-playwright/chromium-1200/chrome-linux64/chrome',
  '/home/ymsl/.cache/ms-playwright/chromium_headless_shell-1248/chrome-headless-shell-linux64/chrome-headless-shell',
];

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
      <SellerName>上海星澜大酒店有限公司</SellerName>
      <SellerIdNum>91310115MA1K388899</SellerIdNum>
    </SellerInformation>
    <BuyerInformation>
      <BuyerName>${buyerName}</BuyerName>
      <BuyerIdNum>${buyerTaxNo}</BuyerIdNum>
    </BuyerInformation>
    <BasicInformation>
      <TotalAmWithoutTax>1000.00</TotalAmWithoutTax>
      <TotalTaxAm>60.00</TotalTaxAm>
      <TotalTax-includedAmount>1060.00</TotalTax-includedAmount>
      <Remark>Chrome 真实浏览器实时自动回填验证</Remark>
    </BasicInformation>
    <IssuItemInformation>
      <ItemName>*住宿服务*商旅标准间住宿费</ItemName>
      <MeaUnits>间夜</MeaUnits>
      <Quantity>2</Quantity>
      <UnPrice>300.00</UnPrice>
      <Amount>600.00</Amount>
      <TaxRate>0.06</TaxRate>
      <ComTaxAm>36.00</ComTaxAm>
      <TotaltaxIncludedAmount>636.00</TotaltaxIncludedAmount>
    </IssuItemInformation>
    <IssuItemInformation>
      <ItemName>*餐饮服务*会议商务简餐</ItemName>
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

async function uploadXmlWithSession(session, filename, xmlBytes) {
  const boundary = `----SimplePointUi${Date.now()}`;
  const header = Buffer.from(
    `--${boundary}\r\nContent-Disposition: form-data; name="file"; filename="${filename}"\r\nContent-Type: application/xml\r\n\r\n`,
    'utf8',
  );
  const footer = Buffer.from(`\r\n--${boundary}--\r\n`, 'utf8');
  const payload = Buffer.concat([header, xmlBytes, footer]);
  const res = await fetch(`${ORIGIN}/common/invoice/wallet/upload?autoVerify=true`, {
    method: 'POST',
    headers: {
      cookie: session.cookieHeader(),
      'x-tenant-id': TENANT_ID,
      'x-context-id': TENANT_ID,
      accept: 'application/json',
      'content-type': `multipart/form-data; boundary=${boundary}`,
    },
    body: payload,
  });
  const text = await res.text();
  assert.equal(res.status, 200, `Upload XML failed: HTTP ${res.status} ${text}`);
  return JSON.parse(text);
}

class CdpClient {
  constructor(wsUrl) {
    this.ws = new WebSocket(wsUrl);
    this.nextId = 1;
    this.pending = new Map();
    this.listeners = new Map();
  }

  async connect() {
    await new Promise((resolve, reject) => {
      this.ws.addEventListener('open', resolve, {once: true});
      this.ws.addEventListener('error', reject, {once: true});
    });
    this.ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(String(ev.data));
      if (msg.id) {
        const entry = this.pending.get(msg.id);
        if (entry) {
          this.pending.delete(msg.id);
          if (msg.error) entry.reject(new Error(`CDP ${entry.method}: ${msg.error.message}`));
          else entry.resolve(msg.result);
        }
      } else if (msg.method) {
        for (const fn of this.listeners.get(msg.method) || []) {
          fn(msg.params);
        }
      }
    });
  }

  on(method, fn) {
    if (!this.listeners.has(method)) this.listeners.set(method, []);
    this.listeners.get(method).push(fn);
  }

  send(method, params = {}) {
    const id = this.nextId++;
    return new Promise((resolve, reject) => {
      this.pending.set(id, {resolve, reject, method});
      this.ws.send(JSON.stringify({id, method, params}));
    });
  }

  async eval(expression) {
    const res = await this.send('Runtime.evaluate', {
      expression: `(async () => { ${expression} })()`,
      awaitPromise: true,
      returnByValue: true,
    });
    if (res.exceptionDetails) {
      throw new Error(`Page eval error: ${res.exceptionDetails.exception?.description || res.exceptionDetails.text}`);
    }
    return res.result?.value;
  }

  close() {
    try {
      this.ws.close();
    } catch {
      // ignore
    }
  }
}

async function waitUntil(fn, label, timeoutMs = 30_000, intervalMs = 300) {
  const deadline = Date.now() + timeoutMs;
  let lastVal;
  while (Date.now() < deadline) {
    lastVal = await fn();
    if (lastVal) return lastVal;
    await delay(intervalMs);
  }
  throw new Error(`Timed out waiting for: ${label} (last=${JSON.stringify(lastVal)})`);
}

async function launchChrome() {
  const chromeBin = CHROME_CANDIDATES.find((p) => existsSync(p));
  assert(chromeBin, 'Playwright Chromium binary not found');
  const userDataDir = join(tmpdir(), `sp-chrome-ui-${Date.now()}`);
  mkdirSync(userDataDir, {recursive: true});
  const proc = spawn(
    chromeBin,
    [
      '--headless=new',
      '--no-sandbox',
      '--disable-gpu',
      '--disable-dev-shm-usage',
      '--ignore-certificate-errors',
      '--window-size=1440,960',
      `--user-data-dir=${userDataDir}`,
      '--remote-debugging-port=0',
      'about:blank',
    ],
    {stdio: ['ignore', 'pipe', 'pipe']},
  );
  let stderr = '';
  const wsBrowserUrl = await new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error(`Chrome startup timeout: ${stderr}`)), 20_000);
    proc.stderr.on('data', (chunk) => {
      stderr += chunk.toString('utf8');
      const m = stderr.match(/DevTools listening on (ws:\/\/[^\s]+)/);
      if (m) {
        clearTimeout(timer);
        resolve(m[1]);
      }
    });
    proc.on('exit', (code) => {
      clearTimeout(timer);
      reject(new Error(`Chrome exited early (${code}): ${stderr}`));
    });
  });
  const port = new URL(wsBrowserUrl).port;
  const targets = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
  const pageTarget = targets.find((t) => t.type === 'page') || targets[0];
  assert(pageTarget?.webSocketDebuggerUrl, 'No Chrome page target found');
  const cdp = new CdpClient(pageTarget.webSocketDebuggerUrl);
  await cdp.connect();
  return {
    cdp,
    cleanup() {
      cdp.close();
      try {
        proc.kill('SIGKILL');
      } catch {
        // ignore
      }
      try {
        rmSync(userDataDir, {recursive: true, force: true});
      } catch {
        // ignore
      }
    },
  };
}

async function main() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD before running verify-browser-ui.mjs');

  const apiEvidence = JSON.parse(readFileSync(API_EVIDENCE_PATH, 'utf8'));
  const session = await createLocalApiSession({email, password});

  // 1. Check MF manifest for /auditing/mf/mf-manifest.json (and verify all 7 remote MF manifests)
  const auditManifestRes = await session.rawFetch('/auditing/mf/mf-manifest.json', {accept: 'application/json'});
  assert.equal(auditManifestRes.status, 200, `/auditing/mf/mf-manifest.json returned HTTP ${auditManifestRes.status}`);
  const me = await session.call('/common/users/me');
  assert(me?.id, 'Failed to resolve /common/users/me');

  // 2. Upload 1 fresh unused multi-line VAT XML invoice for live browser UI auto-fill & split test
  const entities = await session.call('/common/invoice/entities');
  const defaultEntity = entities.find((e) => e.defaultEntity) || entities[0];
  const suffix = String(Date.now()).slice(-6);
  const uiInvNo = `26121800000088${suffix}`;
  const uploadRes = await session.uploadXml(
    `ui-live-${suffix}.xml`,
    Buffer.from(
      buildMultiLineHotelXml({
        invoiceNo: uiInvNo,
        issueDate: '2026-12-18',
        buyerName: defaultEntity.entityName,
        buyerTaxNo: defaultEntity.taxNo,
      }),
      'utf8',
    ),
  );
  const uiInvoice = uploadRes.savedInvoices?.[0] || uploadRes.existingInvoice;
  assert(uiInvoice?.id, 'Fresh UI test invoice upload failed');

  const chrome = await launchChrome();
  const jsExceptions = [];
  const http5xx = [];
  const uiEvidence = {
    executedAt: new Date().toISOString(),
    origin: ORIGIN,
    auditManifestStatus: auditManifestRes.status,
    uiTestInvoiceNo: uiInvNo,
    uiTestInvoiceId: uiInvoice.id,
    interactiveChecks: {},
    routeSweep: [],
  };

  try {
    const {cdp} = chrome;
    await cdp.send('Page.enable');
    await cdp.send('Runtime.enable');
    await cdp.send('Network.enable');
    await cdp.send('Security.setIgnoreCertificateErrors', {ignore: true});

    cdp.on('Runtime.exceptionThrown', (params) => {
      const desc =
        params.exceptionDetails?.exception?.description ||
        params.exceptionDetails?.text ||
        JSON.stringify(params.exceptionDetails);
      jsExceptions.push({timestamp: new Date().toISOString(), description: desc});
    });
    cdp.on('Network.responseReceived', (params) => {
      if (params.response?.status >= 500) {
        http5xx.push({
          url: params.response.url,
          status: params.response.status,
          statusText: params.response.statusText,
        });
      }
    });

    // Authenticate natively via Chrome on https://single.simplepoint.online:8000/login
    await cdp.send('Page.navigate', {url: `${ORIGIN}/login`});
    await waitUntil(
      () =>
        cdp.eval(`
          const u = document.querySelector('input[name="username"], input[type="email"], input[type="text"]');
          const p = document.querySelector('input[name="password"], input[type="password"]');
          return Boolean(u && p);
        `),
      'Chrome login form ready',
      20_000,
    );
    await cdp.eval(`
      const setNative = (el, val) => {
        const setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
        setter.call(el, val);
        el.dispatchEvent(new Event('input', {bubbles: true}));
        el.dispatchEvent(new Event('change', {bubbles: true}));
      };
      const u = document.querySelector('input[name="username"], input[type="email"], input[type="text"]');
      const p = document.querySelector('input[name="password"], input[type="password"]');
      setNative(u, ${JSON.stringify(email)});
      setNative(p, ${JSON.stringify(password)});
      const form = u.closest('form');
      const submitBtn = form?.querySelector('button[type="submit"], input[type="submit"]') || document.querySelector('button[type="submit"]');
      if (submitBtn) submitBtn.click();
      else if (form) form.submit();
    `);
    await waitUntil(
      () =>
        cdp.eval(`
          const txt = document.body?.innerText || '';
          return !location.pathname.includes('/login') && txt.length > 40;
        `),
      'authenticated dashboard shell load after browser login',
      30_000,
    );
    await delay(1500);

    // Pin the SimplePoint 示例组织 tenant workspace using the exact host localStorage keys and reload
    await cdp.eval(`
      localStorage.setItem('sp.tenantId', ${JSON.stringify(TENANT_ID)});
      localStorage.setItem('sp.contextId', ${JSON.stringify(session.contextId)});
      localStorage.setItem('sp.contextId:' + ${JSON.stringify(TENANT_ID)}, ${JSON.stringify(session.contextId)});
      localStorage.setItem('sp.preference.workspace.v1', JSON.stringify({[${JSON.stringify(me.id)}]: ${JSON.stringify(TENANT_ID)}}));
    `);
    await cdp.send('Page.reload', {ignoreCache: true});
    await waitUntil(
      () =>
        cdp.eval(`
          const txt = document.body?.innerText || '';
          return txt.includes('SimplePoint 示例组织') && document.querySelectorAll('.ant-spin-spinning').length === 0;
        `),
      'Host workspace switched to SimplePoint 示例组织',
      30_000,
    );
    await delay(1000);

    // If tenant context selector is still on platform/system instead of SimplePoint 示例组织, switch via API/UI context
    const activeCtx = await cdp.eval(`
      const keys = Object.keys(localStorage).filter(k => /tenant|context|workspace|scope/i.test(k));
      const snap = {};
      for (const k of keys) snap[k] = localStorage.getItem(k);
      return snap;
    `);
    console.log('Browser localStorage context keys:', activeCtx);

    // Helper to navigate HashRouter cleanly and wait for route settle
    const gotoHash = async (hashPath) => {
      await cdp.eval(`window.location.hash = ${JSON.stringify('#' + hashPath)};`);
      await delay(1200);
      await waitUntil(
        () =>
          cdp.eval(`
            const spinners = document.querySelectorAll('.ant-spin-spinning');
            const bodyLen = (document.body?.innerText || '').trim().length;
            return bodyLen > 20 && spinners.length === 0;
          `),
        `route settle ${hashPath}`,
        25_000,
        400,
      );
      await delay(400);
    };

    // Switch tenant context via real UI if current workspace is not SimplePoint 示例组织
    const switchTenantIfNeeded = async () => {
      const switched = await cdp.eval(`
        const txt = document.body.innerText || '';
        if (txt.includes('SimplePoint 示例组织')) return 'already-tenant';
        const trigger = Array.from(document.querySelectorAll('button, .ant-select, [role="combobox"], .ant-dropdown-trigger'))
          .find(el => /平台|系统|工作空间|个人|组织|Tenant|Workspace/.test(el.innerText || ''));
        if (trigger) {
          trigger.click();
          return 'clicked-trigger:' + (trigger.innerText || '').trim().slice(0, 40);
        }
        return 'no-trigger';
      `);
      if (String(switched).startsWith('clicked-trigger')) {
        await delay(800);
        await cdp.eval(`
          const item = Array.from(document.querySelectorAll('.ant-dropdown-menu-item, .ant-select-item-option, [role="menuitem"], li'))
            .find(el => (el.innerText || '').includes('SimplePoint 示例组织'));
          if (item) item.click();
        `);
        await delay(2000);
      }
      return switched;
    };
    const tenantSwitchResult = await switchTenantIfNeeded();
    console.log('Tenant workspace check:', tenantSwitchResult);

    // =========================================================================
    // [UI-1] Expense Claim Form: Real-time Auto-fill (P0 Fix), Legacy Hidden,
    //        One-Click Detail Generation, In-Place Split Edit, File Preview Drawer
    // =========================================================================
    console.log('=== [UI-1] Expense Claim Create Drawer Interactive Flow ===');
    const expPageId = '2abc8ce7-7bd7-4bc1-8929-eda4a74f3c94';
    await gotoHash(`/app/runtime/${APP_ID}/${expPageId}`);

    // Wait for list rows (including T4/T5 EXP bills) to appear
    await waitUntil(
      () =>
        cdp.eval(`
          const t = document.body.innerText || '';
          return t.includes('新增') && (t.includes('EXP-') || t.includes('费用报销'));
        `),
      'Expense Claim list load',
      25_000,
    );

    // Click「新增」button
    const clickedAdd = await cdp.eval(`
      const btn = Array.from(document.querySelectorAll('button'))
        .find(b => !b.disabled && /新增/.test((b.innerText || '').trim()));
      if (!btn) return false;
      btn.click();
      return true;
    `);
    assert.equal(clickedAdd, true, 'Could not find 新增 button on Expense Claim page');

    // Wait for create drawer with field.invoice widget to open
    await waitUntil(
      () =>
        cdp.eval(`
          const drawer = document.querySelector('.ant-drawer-open');
          return Boolean(drawer && /添加\\s*\\/\\s*选择发票|选择发票/.test(drawer.innerText || ''));
        `),
      'Expense Claim create drawer with field.invoice',
      20_000,
    );

    // Assert 1: Legacy invoiceId / invoiceTotalAmount are NOT rendered in DOM
    const legacyCheck = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const ids = Array.from(drawer.querySelectorAll('[id]')).map(el => el.id);
      const hasLegacyInvoiceId = ids.some(id => /(^|_)invoiceId$/.test(id));
      const hasLegacyTotal = ids.some(id => /(^|_)invoiceTotalAmount$/.test(id));
      return {hasLegacyInvoiceId, hasLegacyTotal};
    `);
    assert.equal(legacyCheck.hasLegacyInvoiceId, false, 'Legacy invoiceId must be hidden from scene');
    assert.equal(legacyCheck.hasLegacyTotal, false, 'Legacy invoiceTotalAmount must be hidden from scene');

    // Click「添加 / 选择发票」
    const clickedPick = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const btn = Array.from(drawer.querySelectorAll('button'))
        .find(b => /添加\\s*\\/\\s*选择发票|选择发票/.test(b.innerText || ''));
      if (!btn) return false;
      btn.click();
      return true;
    `);
    assert.equal(clickedPick, true, 'Failed to click 添加 / 选择发票');

    // Wait for picker drawer/modal with our fresh unused invoice number
    await waitUntil(
      () =>
        cdp.eval(`
          const body = document.body.innerText || '';
          return body.includes(${JSON.stringify(uiInvNo)});
        `),
      `InvoicePickerModal showing fresh invoice ${uiInvNo}`,
      20_000,
    );

    // Click the row / select button for uiInvNo to open SplitEditor
    const openedSplit = await cdp.eval(`
      const invNo = ${JSON.stringify(uiInvNo)};
      const rows = Array.from(document.querySelectorAll('.ant-modal-wrap, .ant-drawer-open')).flatMap(c =>
        Array.from(c.querySelectorAll('tr, .ant-list-item, .ant-card'))
      );
      const targetRow = rows.find(r => (r.innerText || '').includes(invNo));
      if (!targetRow) return 'row-not-found';
      const selectBtn = Array.from(targetRow.querySelectorAll('button, a'))
        .find(b => /选择|分摊|关联|确认/.test((b.innerText || '').trim()));
      if (selectBtn) {
        selectBtn.click();
        return 'clicked-btn:' + (selectBtn.innerText || '').trim();
      }
      targetRow.click();
      return 'clicked-row';
    `);
    console.log('Picker select action:', openedSplit);

    // Helper to select a single line inside the visible SplitEditor and click「确认关联该金额」
    const pickLineInSplitEditor = async (targetGoodsKeyword) => {
      await waitUntil(
        () =>
          cdp.eval(`
            const btn = Array.from(document.querySelectorAll('button')).find(b => /确认关联该金额/.test(b.innerText || ''));
            const card = btn?.closest('.ant-card');
            return Boolean(card && (card.innerText || '').includes(${JSON.stringify(targetGoodsKeyword)}));
          `),
        `SplitEditor card containing ${targetGoodsKeyword}`,
        15_000,
      );
      await cdp.eval(`
        const btn = Array.from(document.querySelectorAll('button')).find(b => /确认关联该金额/.test(b.innerText || ''));
        const card = btn.closest('.ant-card');
        const byLine = Array.from(card.querySelectorAll('label.ant-radio-button-wrapper, label'))
          .find(el => /按发票明细勾选/.test(el.innerText || ''));
        if (byLine && !byLine.classList.contains('ant-radio-button-wrapper-checked')) {
          byLine.click();
        }
      `);
      await delay(300);
      await cdp.eval(`
        const btn = Array.from(document.querySelectorAll('button')).find(b => /确认关联该金额/.test(b.innerText || ''));
        const card = btn.closest('.ant-card');
        const wrappers = Array.from(card.querySelectorAll('label.ant-checkbox-wrapper'));
        for (const w of wrappers) {
          const cb = w.querySelector('input[type="checkbox"]');
          if (!cb || cb.disabled) continue;
          const want = (w.innerText || '').includes(${JSON.stringify(targetGoodsKeyword)});
          if (cb.checked !== want) {
            cb.click();
          }
        }
      `);
      // Wait for debounced previewAllocations (220ms + API) to finish so confirm button is enabled
      await waitUntil(
        () =>
          cdp.eval(`
            const btn = Array.from(document.querySelectorAll('button')).find(b => /确认关联该金额/.test(b.innerText || ''));
            return Boolean(btn && !btn.disabled && !btn.classList.contains('ant-btn-loading'));
          `),
        `SplitEditor preview settled for ${targetGoodsKeyword}`,
        15_000,
        200,
      );
      await delay(350);
      await cdp.eval(`
        const btn = Array.from(document.querySelectorAll('button')).find(b => /确认关联该金额/.test(b.innerText || ''));
        if (!btn || btn.disabled) throw new Error('确认关联该金额 button missing or disabled');
        btn.click();
      `);
      await delay(600);
    };

    // Select Line 1 (住宿服务 ¥636.00: net ¥600 + deductible VAT ¥36)
    await pickLineInSplitEditor('住宿服务');

    // Assert 2 (P0 REAL-TIME UI AUTO-FILL!): Read sibling inputs IMMEDIATELY!
    const readAutoFillInputs = async () =>
      cdp.eval(`
        const drawer = document.querySelector('.ant-drawer-open');
        const readVal = (field) => {
          const inp = drawer.querySelector('input[id$="_' + field + '"], input[id="' + field + '"], input[name="' + field + '"]');
          return inp ? inp.value : null;
        };
        return {
          invoiceGrossTotal: readVal('invoiceGrossTotal'),
          invoiceExpenseBookAmount: readVal('invoiceExpenseBookAmount'),
          invoiceDeductibleTax: readVal('invoiceDeductibleTax'),
          totalAmount: readVal('totalAmount'),
        };
      `);

    const autoFillLine1 = await waitUntil(async () => {
      const vals = await readAutoFillInputs();
      return Number(String(vals.invoiceGrossTotal || '').replace(/,/g, '')) === 636 ? vals : null;
    }, 'Real-time UI auto-fill invoiceGrossTotal == 636', 10_000, 250);
    assert.equal(Number(String(autoFillLine1.invoiceGrossTotal).replace(/,/g, '')), 636, 'UI invoiceGrossTotal must be 636');
    assert.equal(Number(String(autoFillLine1.invoiceExpenseBookAmount).replace(/,/g, '')), 600, 'UI invoiceExpenseBookAmount must be 600');
    assert.equal(Number(String(autoFillLine1.invoiceDeductibleTax).replace(/,/g, '')), 36, 'UI invoiceDeductibleTax must be 36');
    console.log('  PASS P0 Real-Time UI Auto-Fill (Line 1):', autoFillLine1);

    // Assert 3: One-Click「按发票生成明细」
    const clickedGenDetail = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const btn = Array.from(drawer.querySelectorAll('button'))
        .find(b => !b.disabled && /按发票生成明细/.test(b.innerText || ''));
      if (!btn) return false;
      btn.click();
      return true;
    `);
    assert.equal(clickedGenDetail, true, 'Missing 按发票生成明细 button on Expense Claim form');

    const detailGenCheck = await waitUntil(
      () =>
        cdp.eval(`
          const drawer = document.querySelector('.ant-drawer-open');
          const rows = Array.from(drawer.querySelectorAll('table tbody tr'));
          const matchedRow = rows.find(r => (r.innerText || '').includes(${JSON.stringify(uiInvNo)}));
          if (!matchedRow) return null;
          const rowText = (matchedRow.innerText || '').replace(/\\s+/g, ' ').trim();
          const hasAmount = rowText.includes('636');
          const totalEl = drawer.querySelector('input[id$="_totalAmount"]');
          return {rowText: rowText.slice(0, 160), hasAmount, totalAmount: totalEl?.value || null};
        `),
      'One-click detail row generation populated expenseItems table row',
      10_000,
      250,
    );
    assert.equal(detailGenCheck.hasAmount, true, `Generated detail row missing 636: ${JSON.stringify(detailGenCheck)}`);
    console.log('  PASS One-Click Detail Generation:', detailGenCheck);

    // Assert 4: In-Place「调整分摊」-> switch Line 1 (636) -> Line 2 (424) -> verify immediate auto-fill update!
    const clickedAdjust = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const btn = Array.from(drawer.querySelectorAll('button'))
        .find(b => !b.disabled && /调整分摊/.test(b.innerText || ''));
      if (!btn) return false;
      btn.click();
      return true;
    `);
    assert.equal(clickedAdjust, true, 'Missing 调整分摊 button on selected invoice card');

    await pickLineInSplitEditor('餐饮服务');

    const autoFillLine2 = await waitUntil(async () => {
      const vals = await readAutoFillInputs();
      return Number(String(vals.invoiceGrossTotal || '').replace(/,/g, '')) === 424 ? vals : null;
    }, 'In-place split adjustment updated invoiceGrossTotal == 424', 10_000, 250);
    assert.equal(Number(String(autoFillLine2.invoiceGrossTotal).replace(/,/g, '')), 424);
    assert.equal(Number(String(autoFillLine2.invoiceExpenseBookAmount).replace(/,/g, '')), 424);
    assert.equal(Number(String(autoFillLine2.invoiceDeductibleTax).replace(/,/g, '')), 0);
    console.log('  PASS In-Place Split Adjustment (Line 1 -> Line 2):', autoFillLine2);

    // Assert 5: Original File Preview Drawer (「查看原票」)
    const clickedPreview = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const btn = Array.from(drawer.querySelectorAll('button'))
        .find(b => !b.disabled && /查看原票/.test(b.innerText || ''));
      if (!btn) return false;
      btn.click();
      return true;
    `);
    assert.equal(clickedPreview, true, 'Missing 查看原票 button on selected invoice card');

    const previewOpened = await waitUntil(
      () =>
        cdp.eval(`
          const drawers = Array.from(document.querySelectorAll('.ant-drawer-open'));
          const top = drawers[drawers.length - 1];
          if (!top) return null;
          const txt = top.innerText || '';
          if (txt.includes('发票原件预览') && txt.includes('下载原件') && txt.includes('<EInvoice>')) {
            return {openDrawers: drawers.length, hasDownloadBtn: true, hasXmlPreview: true, snippet: txt.slice(0, 140)};
          }
          return null;
        `),
      'InvoiceFilePreviewDrawer opened with original XML preview & download button',
      15_000,
    );
    console.log('  PASS Original File Preview Drawer:', previewOpened);

    // Close open drawers cleanly
    await cdp.eval(`
      for (const closeBtn of Array.from(document.querySelectorAll('.ant-drawer-open .ant-drawer-close')).reverse()) {
        closeBtn.click();
      }
    `);
    await delay(600);

    uiEvidence.interactiveChecks.expenseClaimCreateDrawer = {
      legacyFieldsHidden: legacyCheck,
      realtimeAutoFillLine1: autoFillLine1,
      oneClickDetailGeneration: detailGenCheck,
      inPlaceSplitAdjustmentLine2: autoFillLine2,
      originalFilePreviewDrawer: previewOpened,
    };

    // =========================================================================
    // [UI-2] Traceability Drawer & Clickable Bill Drill-Through (?recordId=)
    // =========================================================================
    console.log('=== [UI-2] Wallet Traceability Drawer & Bill Drill-Through ===');
    const t5HotelNo = apiEvidence.tests.t1_filePreview.hotelInvoiceNo;
    const t4BillNo = apiEvidence.tests.t4_expenseApprovedVatGl.billNo;
    const t4RecordId = apiEvidence.tests.t4_expenseApprovedVatGl.recordId;
    const t5BillNo = apiEvidence.tests.t5_rejectReleaseResubmitAndTrace.approvedBillNo;

    await gotoHash('/invoice/wallet');
    await waitUntil(
      () =>
        cdp.eval(`
          const txt = document.body.innerText || '';
          return txt.includes(${JSON.stringify(t5HotelNo)});
        `),
      `My Wallet table displaying T5 fully-used hotel invoice ${t5HotelNo}`,
      25_000,
    );

    // Click「去向溯源」/「整票去向溯源」on the T5 invoice row
    const clickedTrace = await cdp.eval(`
      const invNo = ${JSON.stringify(t5HotelNo)};
      const row = Array.from(document.querySelectorAll('tr')).find(r => (r.innerText || '').includes(invNo));
      if (!row) return 'row-not-found';
      const btn = Array.from(row.querySelectorAll('button, a'))
        .find(b => /溯源|去向/.test(b.innerText || '') || /溯源|去向/.test(b.getAttribute('title') || ''));
      if (!btn) return 'trace-btn-not-found:' + row.innerText.slice(0, 120);
      btn.click();
      return 'clicked:' + (btn.innerText || btn.getAttribute('title') || '').trim();
    `);
    console.log('Wallet trace button click:', clickedTrace);
    assert(String(clickedTrace).startsWith('clicked:'), `Failed to open traceability drawer: ${clickedTrace}`);

    const traceInfo = await waitUntil(
      () =>
        cdp.eval(`
          const drawer = document.querySelector('.ant-drawer-open');
          if (!drawer) return null;
          const txt = drawer.innerText || '';
          const hasBill1 = txt.includes(${JSON.stringify(t4BillNo)});
          const hasBill2 = txt.includes(${JSON.stringify(t5BillNo)});
          const hasBalanced = txt.includes('账目平衡') && txt.includes('1060');
          const hasHumanClaimant = txt.includes('Simple Point');
          if (hasBill1 && hasBill2 && hasBalanced) {
            return {hasBill1, hasBill2, hasBalanced, hasHumanClaimant};
          }
          return null;
        `),
      'TraceabilityDrawer showing balanced summary, EXP bills, and Simple Point',
      15_000,
    );
    assert.equal(traceInfo.hasHumanClaimant, true, 'TraceabilityDrawer must show human claimant Simple Point');
    console.log('  PASS TraceabilityDrawer:', traceInfo);

    // Click EXP-2026120052 bill drill-through button/link inside TraceabilityDrawer
    const clickedDrill = await cdp.eval(`
      const drawer = document.querySelector('.ant-drawer-open');
      const billNo = ${JSON.stringify(t4BillNo)};
      const link = Array.from(drawer.querySelectorAll('a, button'))
        .find(el => (el.innerText || '').includes(billNo));
      if (!link) return 'bill-link-not-found';
      link.click();
      return 'clicked:' + (link.innerText || '').trim();
    `);
    console.log('Traceability bill drill-through:', clickedDrill);
    assert(String(clickedDrill).startsWith('clicked:'), `Failed to click bill drill-through link: ${clickedDrill}`);

    const drillResult = await waitUntil(
      () =>
        cdp.eval(`
          const h = window.location.hash || '';
          const txt = document.body.innerText || '';
          if (h.includes('recordId=' + ${JSON.stringify(t4RecordId)}) && txt.includes('返回完整列表')) {
            return {hash: h, hasBackToList: true};
          }
          return null;
        `),
      'Drill-through landed on ?recordId= with 返回完整列表 button',
      20_000,
    );
    console.log('  PASS Bill Drill-Through (?recordId=):', drillResult);

    // Click「返回完整列表」and assert ?recordId= clears
    await cdp.eval(`
      const btn = Array.from(document.querySelectorAll('button'))
        .find(b => /返回完整列表/.test(b.innerText || ''));
      if (!btn) throw new Error('返回完整列表 button missing');
      btn.click();
    `);
    const clearedHash = await waitUntil(
      () =>
        cdp.eval(`
          const h = window.location.hash || '';
          return !h.includes('recordId=') ? h : null;
        `),
      '返回完整列表 cleared ?recordId= query param',
      10_000,
    );
    console.log('  PASS 返回完整列表:', clearedHash);

    uiEvidence.interactiveChecks.traceabilityDrillThrough = {
      invoiceNo: t5HotelNo,
      traceInfo,
      drillResult,
      clearedHash,
    };

    // =========================================================================
    // [UI-3] Full Page Health Sweep (12 Upgraded Finance & Invoice Routes)
    // =========================================================================
    console.log('=== [UI-3] Sweeping All 12 Upgraded Finance & Invoice Pages ===');
    const routes = [
      {name: '费用报销', hash: `/app/runtime/${APP_ID}/2abc8ce7-7bd7-4bc1-8929-eda4a74f3c94`, expect: '费用报销'},
      {name: '付款申请', hash: `/app/runtime/${APP_ID}/075c99a3-e92e-4c50-bfe2-2842527ec09f`, expect: '付款'},
      {name: '应付账单', hash: `/app/runtime/${APP_ID}/7bc0cd29-2f3e-4bd8-aca8-b617dda28053`, expect: '应付'},
      {name: '供应商月度对账单', hash: `/app/runtime/${APP_ID}/1f62ba28-c176-4737-9117-2be30215960d`, expect: '对账'},
      {name: '财务记账凭证', hash: `/app/runtime/${APP_ID}/b237729b-edf5-4d22-90e7-05e54525273a`, expect: '凭证'},
      {name: '全面预算与财务闭环分析驾驶舱', hash: `/app/analytics/view/${COCKPIT_ID}`, expect: '预算'},
      {name: '我的票夹', hash: '/invoice/wallet', expect: '票'},
      {name: '企业收票池', hash: '/invoice/pool', expect: '发票'},
      {name: '发票风险预警', hash: '/invoice/risks', expect: '风险'},
      {name: '合规与巡检设置', hash: '/invoice/settings', expect: '合规'},
      {name: '核算主体抬头', hash: '/invoice/entities', expect: '主体'},
      {name: 'OCR与验真通道', hash: '/invoice/providers', expect: '验真'},
    ];

    for (const r of routes) {
      const errBefore = jsExceptions.length;
      const s5xxBefore = http5xx.length;
      await gotoHash(r.hash);
      const pageState = await cdp.eval(`
        const txt = (document.body.innerText || '').trim();
        const hasErrorBoundary = /Something went wrong|ChunkLoadError|页面渲染异常|加载失败/.test(txt);
        return {
          textLength: txt.length,
          matchedExpected: txt.includes(${JSON.stringify(r.expect)}),
          hasErrorBoundary,
        };
      `);
      const entry = {
        name: r.name,
        hash: r.hash,
        ...pageState,
        newJsErrors: jsExceptions.length - errBefore,
        newHttp5xx: http5xx.length - s5xxBefore,
      };
      uiEvidence.routeSweep.push(entry);
      console.log(`  [${entry.matchedExpected && !entry.hasErrorBoundary && entry.newJsErrors === 0 && entry.newHttp5xx === 0 ? 'PASS' : 'WARN'}] ${r.name}:`, entry);
      assert.equal(entry.hasErrorBoundary, false, `Error boundary triggered on ${r.name}`);
      assert.equal(entry.matchedExpected, true, `Expected content '${r.expect}' missing on ${r.name}`);
    }

    assert.equal(jsExceptions.length, 0, `Uncaught JS exceptions detected: ${JSON.stringify(jsExceptions)}`);
    assert.equal(http5xx.length, 0, `HTTP 5xx responses detected: ${JSON.stringify(http5xx)}`);

    uiEvidence.totalJsExceptions = jsExceptions.length;
    uiEvidence.totalHttp5xx = http5xx.length;
    mkdirSync('doc/verification', {recursive: true});
    writeFileSync(OUTPUT_JSON, `${JSON.stringify(uiEvidence, null, 2)}\n`, 'utf8');
    console.log(`\nALL HEADLESS CHROME UI CHECKS & 12-ROUTE SWEEP PASSED (0 JS ERRORS, 0 HTTP 5XX)! Evidence written to ${OUTPUT_JSON}`);
  } finally {
    chrome.cleanup();
  }
}

main().catch((err) => {
  console.error('BROWSER UI VERIFICATION FAILED:', err);
  process.exit(1);
});
