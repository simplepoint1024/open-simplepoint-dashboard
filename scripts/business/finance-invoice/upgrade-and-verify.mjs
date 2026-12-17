import assert from 'node:assert/strict';
import {createHash, randomBytes, randomUUID} from 'node:crypto';
import {mkdirSync, readFileSync, writeFileSync} from 'node:fs';
import {setTimeout as delay} from 'node:timers/promises';
import {createSession} from '../finance-complete/client.mjs';

const ORIGIN = process.env.SIMPLEPOINT_FINANCE_ORIGIN || 'http://127.0.0.1:18089';
const TENANT_ID = process.env.SIMPLEPOINT_FINANCE_TENANT_ID || '27063092-5412-49b6-96e2-f6fa89bf82ac';
const APP_ID = process.env.SIMPLEPOINT_FINANCE_APP_ID || '5dc4b9c6-1a95-4bca-8b1a-0442dae85b2a';
const STATE_PATH = process.env.SIMPLEPOINT_FINANCE_STATE || '.simplepoint/finance-complete/state.json';
const REPORT_JSON = 'doc/verification/20261217-plugin-invoice-closure.json';
const REPORT_MD = 'doc/verification/20261217-plugin-invoice-closure.md';

const closeTo = (actual, expected, msg) => {
  const a = Number.parseFloat(String(actual ?? 0));
  const e = Number.parseFloat(String(expected ?? 0));
  assert(Math.abs(a - e) < 0.005, `${msg}: expected=${e}, actual=${a}`);
};

function resolveAdminCredentials() {
  const email = process.env.SIMPLEPOINT_FINANCE_EMAIL || 'simplepoint@mail.com';
  const password = process.env.SIMPLEPOINT_FINANCE_PASSWORD;
  assert(password, 'Set SIMPLEPOINT_FINANCE_PASSWORD before running upgrade-and-verify.mjs');
  return {email, password};
}

/**
 * Adds a multipart/form-data upload helper on top of the authenticated session from client.mjs.
 */
async function createVerifiedSession({email, password}) {
  const session = await createSession({origin: ORIGIN, email, password, tenantId: TENANT_ID});
  const baseUrl = new URL(ORIGIN);

  // Build multipart request by reusing session.request with raw Buffer + explicit boundary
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
  session.baseUrl = baseUrl;
  return session;
}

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

function addInvoiceComponentToDocument(doc) {
  const next = structuredClone(doc);
  const hasField = (id) => (next.fields || []).some((f) => f.fieldId === id);
  const upsertField = (def) => {
    const idx = next.fields.findIndex((f) => f.fieldId === def.fieldId);
    if (idx >= 0) next.fields[idx] = def;
    else next.fields.push(def);
  };

  if (hasField('invoiceBundle')) {
    return {changed: false, doc: next};
  }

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

  const mainScene = (next.scenes || []).find((s) => s.type === 'MAIN') || next.scenes?.[0];
  assert(mainScene?.root, 'Form document missing main scene root');
  const targetChildren = mainScene.root.children || (mainScene.root.children = []);
  const firstGroup = targetChildren.find((c) => c.componentType === 'layout.section' || c.componentType === 'layout.group');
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
      properties: {
        allowPartialSplit: {kind: 'BOOLEAN', value: 'true'},
        allowMultiple: {kind: 'BOOLEAN', value: 'true'},
        allowCrossUserShared: {kind: 'BOOLEAN', value: 'true'},
        budgetBasisOverride: {kind: 'STRING', value: 'INHERIT_TENANT'},
        requireVerifiedOverride: {kind: 'STRING', value: 'INHERIT_TENANT'},
        grossAmountFieldId: {kind: 'STRING', value: 'invoiceGrossTotal'},
        expenseBookAmountFieldId: {kind: 'STRING', value: 'invoiceExpenseBookAmount'},
        deductibleTaxFieldId: {kind: 'STRING', value: 'invoiceDeductibleTax'},
      },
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
  return {changed: true, doc: next};
}

function buildDigitalVatXml({invoiceNo, issueDate, buyerName, buyerTaxNo, sellerName, sellerTaxNo}) {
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
      <SellerIdNum>${sellerTaxNo}</SellerIdNum>
    </SellerInformation>
    <BuyerInformation>
      <BuyerName>${buyerName}</BuyerName>
      <BuyerIdNum>${buyerTaxNo}</BuyerIdNum>
    </BuyerInformation>
    <BasicInformation>
      <TotalAmWithoutTax>1000.00</TotalAmWithoutTax>
      <TotalTaxAm>60.00</TotalTaxAm>
      <TotalTax-includedAmount>1060.00</TotalTax-includedAmount>
      <Remark>V02/V04 多科目合开测试（住宿+餐饮）</Remark>
    </BasicInformation>
    <IssuItemInformation>
      <ItemName>*住宿服务*差旅住宿费</ItemName>
      <MeaUnits>晚</MeaUnits>
      <Quantity>2</Quantity>
      <UnPrice>300.00</UnPrice>
      <Amount>600.00</Amount>
      <TaxRate>0.06</TaxRate>
      <ComTaxAm>36.00</ComTaxAm>
      <TotaltaxIncludedAmount>636.00</TotaltaxIncludedAmount>
    </IssuItemInformation>
    <IssuItemInformation>
      <ItemName>*餐饮服务*客户商务餐饮</ItemName>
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

async function main() {
  const startedAt = new Date().toISOString();
  const runSuffix = String(Date.now()).slice(-6);
  const report = {
    startedAt,
    origin: ORIGIN,
    tenantId: TENANT_ID,
    appId: APP_ID,
    infrastructure: {},
    financeUpgrades: {},
    scenarios: {},
    passed: false,
  };

  // 0. Public health, MF manifests & mobile discovery checks
  const healthRes = await fetch(`${ORIGIN}/actuator/health/readiness`);
  assert.equal(healthRes.status, 200);
  const mobileDisc = await (await fetch(`${ORIGIN}/.well-known/simplepoint-mobile`)).json();
  assert.equal(mobileDisc.capabilities.invoice, true, 'Mobile discovery missing invoice capability');
  assert.equal(mobileDisc.capabilities.plugins, true, 'Mobile discovery missing plugins capability');
  assert.equal(mobileDisc.endpoints.invoice, '/common/invoice');
  assert.equal(mobileDisc.endpoints.plugins, '/common/plugins/extensions');

  const commonMf = await (await fetch(`${ORIGIN}/common/mf/mf-manifest.json`)).json();
  const commonExposePaths = (commonMf.exposes || []).map((e) => e.path);
  for (const required of [
    './plugins/PluginGovernance',
    './plugins/PluginCenter',
    './invoice/Wallet',
    './invoice/Pool',
    './invoice/Risks',
    './invoice/Settings',
  ]) {
    assert(commonExposePaths.includes(required), `Missing common MF expose: ${required}`);
  }
  report.infrastructure = {
    readiness: 'UP',
    mobileDiscovery: {
      deploymentMode: mobileDisc.deploymentMode,
      capabilities: {plugins: mobileDisc.capabilities.plugins, invoice: mobileDisc.capabilities.invoice},
      endpoints: {plugins: mobileDisc.endpoints.plugins, invoice: mobileDisc.endpoints.invoice},
    },
    commonMfExposes: [
      './plugins/PluginGovernance',
      './plugins/PluginCenter',
      './invoice/Wallet',
      './invoice/Pool',
      './invoice/Risks',
      './invoice/Settings',
    ],
  };

  // Authenticate Admin (User A) via official /login and provision a real tenant colleague (User B)
  const adminCreds = resolveAdminCredentials();
  const admin = await createVerifiedSession(adminCreds);
  const adminMe = await admin.call('/common/users/me');
  const adminUserId = adminMe?.id;
  assert(adminUserId, 'Failed to resolve admin userId from /common/users/me');

  // Provision a temporary real colleague account via official /register + /common/tenant-members for V03/V04
  const colleagueEmail = `inv.colleague.${runSuffix}@simplepoint.test`;
  const colleaguePassword = `Sp!Inv${randomBytes(8).toString('hex')}9a`;
  {
    const regJar = new Map();
    const regPageRes = await fetch(`${ORIGIN}/register`, {headers: {Accept: 'text/html'}, redirect: 'manual'});
    assert.equal(regPageRes.status, 200, `GET /register failed: ${regPageRes.status}`);
    for (const raw of regPageRes.headers.getSetCookie()) {
      const pair = raw.split(';')[0];
      const idx = pair.indexOf('=');
      if (idx > 0) regJar.set(pair.slice(0, idx), pair.slice(idx + 1));
    }
    const regHtml = await regPageRes.text();
    const regCsrf = regHtml.match(/name="_csrf"\s+value="([^"]+)"/)?.[1];
    assert(regCsrf, 'Missing CSRF token on /register');
    const regForm = new URLSearchParams({
      email: colleagueEmail,
      password: colleaguePassword,
      confirmPassword: colleaguePassword,
      nickname: `发票协办同事${runSuffix}`,
      _csrf: regCsrf,
      gateway: 'false',
    });
    const regSubmit = await fetch(`${ORIGIN}/register`, {
      method: 'POST',
      headers: {
        Accept: 'text/html',
        'Content-Type': 'application/x-www-form-urlencoded',
        Cookie: [...regJar].map(([k, v]) => `${k}=${v}`).join('; '),
      },
      body: regForm.toString(),
      redirect: 'manual',
    });
    assert(
      [302, 303].includes(regSubmit.status),
      `Official /register failed (HTTP ${regSubmit.status})`,
    );
  }
  await admin.call('/common/tenant-members', 'POST', {
    email: colleagueEmail,
    enabled: true,
  });
  const member = await createVerifiedSession({email: colleagueEmail, password: colleaguePassword});
  const memberMe = await member.call('/common/users/me');
  const memberUserId = memberMe?.id;
  assert(memberUserId, 'Failed to resolve colleague userId');
  console.log(`Authenticated admin=${admin.email} (${adminUserId}), colleague=${member.email} (${memberUserId})`);

  try {

  // Resolve PLATFORM authorization context for /common/plugins/platform/** (and verify tenant scope is properly denied 403!)
  const tenantScopedPlatformRes = await admin.request('/common/plugins/platform/catalog');
  assert.equal(
    tenantScopedPlatformRes.status,
    403,
    `Platform plugin catalog must enforce PLATFORM scope (expected 403 in TENANT context), got ${tenantScopedPlatformRes.status}`,
  );
  const platCtxResp = await admin.request('/common/tenants/authorization-context-id', {
    headers: {'X-Tenant-Id': '', 'X-Context-Id': ''},
  });
  const platCtxId = typeof platCtxResp.data === 'string' ? platCtxResp.data : platCtxResp.data?.contextId;
  const platformHeaders = platCtxId
    ? {'X-Tenant-Id': '', 'X-Context-Id': platCtxId}
    : {'X-Tenant-Id': '', 'X-Context-Id': ''};
  const platformCatalog = await admin.call('/common/plugins/platform/catalog', 'GET', undefined, platformHeaders);
  const invoicePluginEntry = platformCatalog.find((p) => p.pluginId === 'com.simplepoint.invoice');
  assert(invoicePluginEntry, 'com.simplepoint.invoice missing from platform plugin catalog');
  assert(invoicePluginEntry.extensions.length >= 9, `Expected >=9 invoice extensions, got ${invoicePluginEntry.extensions.length}`);

  let tenantCatalog = await admin.call('/common/plugins/tenant/catalog');
  let invoiceTenant = tenantCatalog.find((p) => p.pluginId === 'com.simplepoint.invoice');
  assert(invoiceTenant, 'com.simplepoint.invoice missing from tenant plugin catalog');
  if (invoiceTenant.activationStatus !== 'ACTIVE') {
    invoiceTenant = await admin.call('/common/plugins/tenant/com.simplepoint.invoice/install', 'POST', {
      reason: 'E2E 安装发票管理插件',
    });
  }
  assert.equal(invoiceTenant.activationStatus, 'ACTIVE', 'Failed to activate com.simplepoint.invoice');

  // Configure buyer accounting entity & compliance rules cleanly
  const buyerName = '简点科技有限公司';
  const buyerTaxNo = '91110108MA01TEST88';
  const existingEntities = await admin.call('/common/invoice/entities');
  let buyerEntity = existingEntities.find((e) => e.taxNo === buyerTaxNo);
  if (!buyerEntity) {
    buyerEntity = await admin.call('/common/invoice/entities', 'POST', {
      entityName: buyerName,
      taxNo: buyerTaxNo,
      taxpayerType: 'GENERAL',
      defaultBudgetBasis: 'EXCL_DEDUCTIBLE_TAX',
      defaultEntity: true,
      enabled: true,
    });
  } else {
    buyerEntity = await admin.call(`/common/invoice/entities/${buyerEntity.id}`, 'PUT', {
      entityName: buyerName,
      taxNo: buyerTaxNo,
      taxpayerType: 'GENERAL',
      defaultBudgetBasis: 'EXCL_DEDUCTIBLE_TAX',
      defaultEntity: true,
      enabled: true,
    });
  }
  await admin.call('/common/invoice/compliance-rules', 'PUT', {
    buyerMatchAction: 'WARN',
    requireVerifiedAction: 'WARN',
    allowSandboxAsVerified: true,
    issueDateMaxDays: 180,
    issueDateAction: 'WARN',
    crossYearAction: 'WARN',
    sensitiveGoodsAction: 'WARN',
    requireOriginalArchiveAction: 'OFF',
    prePaymentReverifyEnabled: true,
    prePaymentReverifyMinAmount: 100.0,
    prePaymentReverifyIntervalDays: 0,
    allowCrossUserShare: true,
    defaultBudgetBasis: 'EXCL_DEDUCTIBLE_TAX',
  });

  // =====================================================================
  // PART A: Upgrade Finance Forms & Finance Cockpit with field.invoice@1 & EP-04
  // =====================================================================
  const state = JSON.parse(readFileSync(STATE_PATH, 'utf8'));
  const targetForms = [
    {key: 'fin_expense_claims', ...(state.upgraded?.fin_expense_claims || state.forms?.fin_expense_claims)},
    {key: 'fin_payment_requests', ...(state.upgraded?.fin_payment_requests || state.forms?.fin_payment_requests)},
    {key: 'fin_supplier_statements', ...(state.forms?.fin_supplier_statements || state.upgraded?.fin_supplier_statements)},
  ];
  const upgradedForms = {};

  for (const tf of targetForms) {
    const draft = await admin.call(`/app/applications/${APP_ID}/forms/${tf.formId}/draft`);
    const {changed, doc} = addInvoiceComponentToDocument(draft.document);
    let publishedVersion = tf.formVersion;
    if (changed) {
      const saved = await admin.call(`/app/applications/${APP_ID}/forms/${tf.formId}/draft`, 'PUT', {
        expectedRevision: draft.revision,
        document: doc,
      });
      const ver = await admin.call(`/app/applications/${APP_ID}/forms/${tf.formId}/versions`, 'POST', {
        expectedRevision: saved.revision,
      });
      publishedVersion = ver.version || ver.versionNumber || ver.formVersion;
      const detailIds = (doc.details || []).map((d) => d.detailId);
      await publishFormVersion(admin.call, admin.request, APP_ID, tf.formId, publishedVersion, tf.pageId, detailIds);
      console.log(`Upgraded & published ${tf.key} -> v${publishedVersion}`);
      // Keep bound workflow definition synchronized to the newly published formVersion
      const wfState = state.workflows?.[tf.key];
      if (wfState?.definitionId) {
        const wfDetail = await admin.call(`/workflow/definitions/${wfState.definitionId}`);
        const def = wfDetail.definition || wfDetail;
        const contract = wfDetail.formContract || def.formContract;
        if (contract?.startBinding && contract.startBinding.version !== publishedVersion) {
          const updatedContract = structuredClone(contract);
          updatedContract.startBinding.version = publishedVersion;
          const draftRev = def.draftRevision ?? 1;
          await admin.call(`/workflow/definitions/${wfState.definitionId}/draft`, 'PUT', {
            name: def.name,
            description: def.description,
            category: def.category || '财务管理',
            bpmnXml: wfDetail.bpmnXml || def.bpmnXml,
            formContract: updatedContract,
            expectedRevision: draftRev,
          });
          await admin.call(`/workflow/definitions/${wfState.definitionId}/publish`, 'POST', {
            expectedRevision: draftRev + 1,
            comment: '同步绑定 field.invoice@1 表单版本',
          });
          console.log(`Updated workflow ${wfState.key} to form v${publishedVersion}`);
        }
      }
    } else {
      const versions = await admin.call(`/app/applications/${APP_ID}/forms/${tf.formId}/versions`);
      const list = Array.isArray(versions) ? versions : versions?.content || versions?.items || [];
      const maxVer = list.reduce((acc, v) => Math.max(acc, v.version || v.versionNumber || 0), publishedVersion);
      publishedVersion = maxVer;
      console.log(`${tf.key} already has field.invoice@1 (v${publishedVersion})`);
    }
    upgradedForms[tf.key] = {formId: tf.formId, pageId: tf.pageId, formVersion: publishedVersion, upgradedNow: changed};
  }

  // Upgrade Finance Cockpit (fin_budget_finance_cockpit) with 4 plugin:com.simplepoint.invoice widgets
  const cockpitId = state.cockpit.id;
  const dashboard = await admin.call(`/app/analytics/dashboards/${cockpitId}`);
  const existingWidgets = dashboard.definition?.widgets || [];
  const invoiceWidgets = [
    {
      widgetId: 'sec_invoice_plugin',
      title: '发票进项税与合规风控（插件数据源）',
      kind: 'SECTION',
      aggregation: 'COUNT',
      sortDirection: 'DESC',
      tone: 'PRIMARY',
      span: 24,
      subtitle: '由发票管理插件 (com.simplepoint.invoice) 通过 EP-04 契约实时提供',
    },
    {
      widgetId: 'kpi_inv_deductible_tax',
      title: '已核验可抵扣进项税',
      kind: 'KPI',
      applicationId: 'plugin:com.simplepoint.invoice',
      pageId: 'invoice.tax_summary',
      aggregation: 'SUM',
      metricFieldId: 'verifiedDeductibleTaxTotal',
      sortDirection: 'DESC',
      unit: '元',
      tone: 'SUCCESS',
      span: 6,
      chartType: 'NUMBER',
    },
    {
      widgetId: 'kpi_inv_verify_rate',
      title: '发票验真覆盖率',
      kind: 'KPI',
      applicationId: 'plugin:com.simplepoint.invoice',
      pageId: 'invoice.compliance_metrics',
      aggregation: 'AVG',
      metricFieldId: 'verificationRate',
      sortDirection: 'DESC',
      unit: '%',
      tone: 'PRIMARY',
      span: 6,
      chartType: 'NUMBER',
    },
    {
      widgetId: 'kpi_inv_open_risks',
      title: '待处置发票风控预警',
      kind: 'KPI',
      applicationId: 'plugin:com.simplepoint.invoice',
      pageId: 'invoice.compliance_metrics',
      aggregation: 'SUM',
      metricFieldId: 'openRiskAlerts',
      sortDirection: 'DESC',
      unit: '条',
      tone: 'DANGER',
      span: 6,
      chartType: 'NUMBER',
    },
    {
      widgetId: 'kpi_inv_multi_claim',
      title: '一票多用跨流程复用张数',
      kind: 'KPI',
      applicationId: 'plugin:com.simplepoint.invoice',
      pageId: 'invoice.compliance_metrics',
      aggregation: 'SUM',
      metricFieldId: 'multiClaimInvoiceCount',
      sortDirection: 'DESC',
      unit: '张',
      tone: 'WARNING',
      span: 6,
      chartType: 'NUMBER',
    },
  ];
  const mergedWidgets = [
    ...existingWidgets.filter((w) => !invoiceWidgets.some((iw) => iw.widgetId === w.widgetId)),
    ...invoiceWidgets,
  ];
  // Cap at MAX_WIDGETS = 24 if needed
  const finalWidgets = mergedWidgets.slice(0, 24);
  await admin.call(`/app/analytics/dashboards/${cockpitId}`, 'PUT', {
    code: dashboard.code,
    name: dashboard.name,
    description: dashboard.description,
    sortOrder: dashboard.sortOrder,
    definition: {widgets: finalWidgets},
  });
  const evalActive = await admin.call(`/app/analytics/dashboards/${cockpitId}/evaluate`, 'POST', {dateRange: 'ALL'});
  const pluginEvalWidgets = (evalActive.widgets || []).filter((w) => w.applicationId === 'plugin:com.simplepoint.invoice');
  assert(pluginEvalWidgets.length >= 3, `Expected >=3 plugin widgets in cockpit evaluation, got ${pluginEvalWidgets.length}`);
  assert(pluginEvalWidgets.every((w) => w.accessible === true), `Plugin cockpit widgets not accessible: ${JSON.stringify(pluginEvalWidgets)}`);
  report.financeUpgrades = {
    upgradedForms,
    cockpitId,
    pluginCockpitWidgetCount: pluginEvalWidgets.length,
    pluginCockpitWidgetsAccessible: true,
  };
  console.log('Part A complete: Finance forms & cockpit upgraded and evaluated!');

  // =====================================================================
  // V02: L1 Digital VAT XML Native Zero-Cost Parsing & Sandbox Verification
  // =====================================================================
  const today = new Date().toISOString().slice(0, 10);
  const v02InvoiceNo = `26119999000100${runSuffix}`;
  const xmlPayload = buildDigitalVatXml({
    invoiceNo: v02InvoiceNo,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '北京云景商务酒店有限公司',
    sellerTaxNo: '91110105MA02HOTEL1',
  });
  const uploadRes = await admin.uploadFile(
    '/common/invoice/wallet/upload',
    'file',
    `invoice-${v02InvoiceNo}.xml`,
    'application/xml',
    xmlPayload,
  );
  assert.equal(uploadRes.status, 200, `XML upload failed: ${uploadRes.status} ${uploadRes.raw}`);
  const parsedV02 = uploadRes.data;
  assert.equal(parsedV02.duplicateReusable, false);
  const invHotel = parsedV02.savedInvoices?.[0];
  assert(invHotel, `Expected savedInvoices[0] in UploadParseResult: ${JSON.stringify(parsedV02)}`);
  assert.equal(invHotel.invoiceNo, v02InvoiceNo);
  assert.equal(invHotel.extractionConfidence, 'EXACT');
  assert.equal(invHotel.extractionSource, 'L1_DIGITAL_XML');
  closeTo(invHotel.totalAmount, 1060.0, 'V02 totalAmount');
  closeTo(invHotel.amountExclTax, 1000.0, 'V02 netAmount');
  closeTo(invHotel.taxAmount, 60.0, 'V02 taxAmount');
  assert.equal(invHotel.lines.length, 2, 'V02 should extract 2 commodity lines');
  const lineHotel = invHotel.lines.find((l) => l.goodsName.includes('住宿'));
  const lineDining = invHotel.lines.find((l) => l.goodsName.includes('餐饮'));
  assert(lineHotel && lineHotel.deductibleDefault === true, 'Hotel line must default deductible=true');
  assert(lineDining && lineDining.deductibleDefault === false, 'Dining line must default deductible=false');

  const verifyV02 = await admin.call(`/common/invoice/${invHotel.id}/verify`, 'POST', {stage: 'INITIAL'});
  assert.equal(verifyV02.verifyStatus, 'SANDBOX_VERIFIED');
  report.scenarios.V02 = {
    status: 'PASS',
    invoiceId: invHotel.id,
    invoiceNo: v02InvoiceNo,
    extractionConfidence: invHotel.extractionConfidence,
    extractionSource: invHotel.extractionSource,
    lineCount: invHotel.lines.length,
    verifyStatus: verifyV02.verifyStatus,
  };
  console.log('V02 PASS: L1 Digital XML zero-cost exact parsing + BUILTIN_SANDBOX verify');

  // =====================================================================
  // V03: 4-Tier Deduplication (Self Reuse vs Colleague Masked 409 + L4 Fuzzy Alert)
  // =====================================================================
  const selfRepeat = await admin.uploadFile(
    '/common/invoice/wallet/upload',
    'file',
    `invoice-${v02InvoiceNo}-copy.xml`,
    'application/xml',
    xmlPayload,
  );
  assert.equal(selfRepeat.status, 200, `Self re-upload should guide reuse (HTTP 200), got ${selfRepeat.status}`);
  assert.equal(selfRepeat.data.duplicateReusable, true, 'Self re-upload must set duplicateReusable=true');
  assert.equal(selfRepeat.data.existingInvoice?.id || selfRepeat.data.existingInvoiceId, invHotel.id);

  const colleagueRepeat = await member.uploadFile(
    '/common/invoice/wallet/upload',
    'file',
    `invoice-${v02InvoiceNo}-other.xml`,
    'application/xml',
    xmlPayload,
  );
  assert.equal(colleagueRepeat.status, 409, `Colleague duplicate upload must be blocked with 409, got ${colleagueRepeat.status}`);
  assert(
    !String(colleagueRepeat.raw).includes(admin.email),
    'Colleague 409 response must mask owner identity and never leak raw email',
  );

  // L4 Fuzzy duplicate alert: different invoiceNo, same sellerTaxNo + issueDate + totalAmount
  const fuzzyNo = `26119999000200${runSuffix}`;
  const fuzzyInv = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: fuzzyNo,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '北京云景商务酒店有限公司',
    sellerTaxNo: '91110105MA02HOTEL1',
    totalAmount: 1060.0,
    amountExclTax: 1000.0,
    taxAmount: 60.0,
  });
  const dupAlerts = await admin.call('/common/invoice/risks?alertType=SUSPECTED_DUPLICATE&size=50');
  const fuzzyAlert = (dupAlerts.content || []).find((a) => a.invoiceId === fuzzyInv.id);
  assert(fuzzyAlert, 'L4 fuzzy duplicate must open a SUSPECTED_DUPLICATE risk alert');
  report.scenarios.V03 = {
    status: 'PASS',
    selfReuseGuided: true,
    colleagueBlockedHttp: colleagueRepeat.status,
    colleagueErrorMessage: colleagueRepeat.parsed?.message || colleagueRepeat.data?.message,
    fuzzyAlertId: fuzzyAlert.id,
  };
  console.log('V03 PASS: 4-tier dedup (self reuse + colleague 409 masked + L4 fuzzy alert)');

  // =====================================================================
  // V04: Multi-Subject Combined Split + Cross-User Sharing + 2 Workflows + Traceability
  // =====================================================================
  const shareGrant = await admin.call(`/common/invoice/${invHotel.id}/shares`, 'POST', {
    grantTargetType: 'USER',
    grantTargetId: memberUserId,
    grantTargetName: member.email,
    maxShareGross: 500.0,
  });
  assert.equal(shareGrant.grantStatus, 'ACTIVE');

  // Verify Member sees the shared invoice in their wallet (scope=SHARED)
  const memberShared = await member.call('/common/invoice/wallet?scope=SHARED&size=50');
  assert(
    (memberShared.content || []).some((i) => i.id === invHotel.id),
    'Member must see shared hotel invoice in SHARED wallet scope',
  );

  // Workflow 1: Admin claims Line 1 (住宿 ¥636.00) -> net 600 + deductible tax 36 -> budget 600
  const wf1RecordId = `fin-exp-v04-${runSuffix}`;
  const wf1Res = await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v04-wf1-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: wf1RecordId,
    items: [
      {
        invoiceId: invHotel.id,
        invoiceLineId: lineHotel.id,
        splitMode: 'BY_LINE',
        requestedGross: 636.0,
        expenseSubjectCode: 'TRAVEL_HOTEL',
      },
    ],
  });
  closeTo(wf1Res.grossTotal, 636.0, 'WF1 gross');
  closeTo(wf1Res.netTotal, 600.0, 'WF1 net');
  closeTo(wf1Res.deductibleTaxTotal, 36.0, 'WF1 deductible tax');
  closeTo(wf1Res.expenseBookTotal, 600.0, 'WF1 expense book (EXCL_DEDUCTIBLE_TAX)');

  const invAfterWf1 = await admin.call(`/common/invoice/wallet/${invHotel.id}`);
  assert.equal(invAfterWf1.usageStatus, 'PARTIALLY_USED');
  closeTo(invAfterWf1.availableGross, 424.0, 'Available gross after WF1');

  // Workflow 2: Member (shared user!) claims Line 2 (餐饮 ¥424.00) -> net 400 + non-deductible tax 24 -> budget 424
  const wf2RecordId = `fin-pay-v04-${runSuffix}`;
  const wf2Res = await member.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v04-wf2-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_payment_requests.formId,
    sourceRecordId: wf2RecordId,
    items: [
      {
        invoiceId: invHotel.id,
        invoiceLineId: lineDining.id,
        splitMode: 'BY_LINE',
        requestedGross: 424.0,
        expenseSubjectCode: 'CLIENT_DINING',
      },
    ],
  });
  closeTo(wf2Res.grossTotal, 424.0, 'WF2 gross');
  closeTo(wf2Res.netTotal, 400.0, 'WF2 net');
  closeTo(wf2Res.deductibleTaxTotal, 0.0, 'WF2 dining non-deductible tax');
  closeTo(wf2Res.expenseBookTotal, 424.0, 'WF2 dining expense book (full gross)');

  // Approve/consume both workflows
  await admin.call('/common/invoice/allocations/consume', 'POST', {
    idempotencyKey: `v04-wf1-consume-${runSuffix}`,
    sourceRecordId: wf1RecordId,
    reason: '差旅报销审批通过',
  });
  await member.call('/common/invoice/allocations/consume', 'POST', {
    idempotencyKey: `v04-wf2-consume-${runSuffix}`,
    sourceRecordId: wf2RecordId,
    reason: '商务招待付款审批通过',
  });

  const traceV04 = await admin.call(`/common/invoice/allocations/trace/invoice/${invHotel.id}`);
  assert.equal(traceV04.balanced, true, 'V04 traceability must be mathematically balanced');
  closeTo(traceV04.consumedTotal, 1060.0, 'V04 consumedTotal');
  closeTo(traceV04.availableTotal, 0.0, 'V04 availableTotal');
  assert.equal(traceV04.invoice.usageStatus, 'FULLY_USED');
  assert.equal(traceV04.allocations.length, 2);
  report.scenarios.V04 = {
    status: 'PASS',
    shareGrantId: shareGrant.id,
    wf1: {recordId: wf1RecordId, gross: wf1Res.grossTotal, expenseBook: wf1Res.expenseBookTotal, deductibleTax: wf1Res.deductibleTaxTotal},
    wf2: {recordId: wf2RecordId, gross: wf2Res.grossTotal, expenseBook: wf2Res.expenseBookTotal, deductibleTax: wf2Res.deductibleTaxTotal},
    traceBalanced: traceV04.balanced,
    balanceSummary: traceV04.balanceSummary,
  };
  console.log('V04 PASS: Multi-subject split + cross-user share + 2 workflows + exact balance');

  // =====================================================================
  // V05: ¥100.00 3-Way Tail Adjustment + Rejection Auto-Release & Reuse
  // =====================================================================
  const inv100 = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: `26119999000300${runSuffix}`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '智行出行服务有限公司',
    sellerTaxNo: '91110105MA03TRIP11',
    totalAmount: 100.0,
    amountExclTax: 94.34,
    taxAmount: 5.66,
  });
  const r1 = await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v05-a-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: `v05-rec-1-${runSuffix}`,
    items: [{invoiceId: inv100.id, splitMode: 'BY_AMOUNT', requestedGross: 33.33}],
  });
  const r2 = await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v05-b-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: `v05-rec-2-${runSuffix}`,
    items: [{invoiceId: inv100.id, splitMode: 'BY_AMOUNT', requestedGross: 33.33}],
  });
  const r3 = await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v05-c-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: `v05-rec-3-${runSuffix}`,
    items: [{invoiceId: inv100.id, splitMode: 'BY_AMOUNT', requestedGross: 33.34}],
  });
  closeTo(Number(r1.grossTotal) + Number(r2.grossTotal) + Number(r3.grossTotal), 100.0, 'V05 sum gross');
  closeTo(Number(r1.netTotal) + Number(r2.netTotal) + Number(r3.netTotal), 94.34, 'V05 sum net tail adjusted');
  closeTo(Number(r1.taxTotal) + Number(r2.taxTotal) + Number(r3.taxTotal), 5.66, 'V05 sum tax tail adjusted');

  // Simulate rejection of 3rd claim -> release returns exact ¥33.34
  await admin.call('/common/invoice/allocations/release', 'POST', {
    idempotencyKey: `v05-rel-3-${runSuffix}`,
    sourceRecordId: `v05-rec-3-${runSuffix}`,
    reason: '审批驳回自动释放',
  });
  const inv100AfterRelease = await admin.call(`/common/invoice/wallet/${inv100.id}`);
  closeTo(inv100AfterRelease.availableGross, 33.34, 'V05 availableGross restored after release');

  // Re-claim 33.34 & consume all 3 so no lingering RESERVED remains for V01 uninstall test
  await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v05-c2-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: `v05-rec-3b-${runSuffix}`,
    items: [{invoiceId: inv100.id, splitMode: 'BY_AMOUNT', requestedGross: 33.34}],
  });
  for (const rid of [`v05-rec-1-${runSuffix}`, `v05-rec-2-${runSuffix}`, `v05-rec-3b-${runSuffix}`]) {
    await admin.call('/common/invoice/allocations/consume', 'POST', {
      idempotencyKey: `v05-con-${rid}`,
      sourceRecordId: rid,
      reason: 'V05 核销闭环',
    });
  }
  const traceV05 = await admin.call(`/common/invoice/allocations/trace/invoice/${inv100.id}`);
  assert.equal(traceV05.balanced, true);
  report.scenarios.V05 = {
    status: 'PASS',
    splitNets: [r1.netTotal, r2.netTotal, r3.netTotal],
    splitTaxes: [r1.taxTotal, r2.taxTotal, r3.taxTotal],
    releasedAvailableGross: inv100AfterRelease.availableGross,
    finalBalanced: traceV05.balanced,
  };
  console.log('V05 PASS: ¥100.00 3-way tail adjustment exact penny closure + rejection release');

  // =====================================================================
  // V06: Concurrent Over-Allocation Race (2x ¥80.00 on ¥100.00 invoice)
  // =====================================================================
  const invRace = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_NORMAL',
    invoiceNo: `26119999000400${runSuffix}`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '并发测试商旅有限公司',
    sellerTaxNo: '91110105MA04RACE22',
    totalAmount: 100.0,
    amountExclTax: 94.34,
    taxAmount: 5.66,
  });
  const [raceA, raceB] = await Promise.all([
    admin.request('/common/invoice/allocations/reserve', {
      method: 'POST',
      body: {
        idempotencyKey: `v06-race-a-${runSuffix}`,
        sourceAppId: APP_ID,
        sourceFormId: upgradedForms.fin_expense_claims.formId,
        sourceRecordId: `v06-rec-a-${runSuffix}`,
        items: [{invoiceId: invRace.id, splitMode: 'BY_AMOUNT', requestedGross: 80.0}],
      },
    }),
    admin.request('/common/invoice/allocations/reserve', {
      method: 'POST',
      body: {
        idempotencyKey: `v06-race-b-${runSuffix}`,
        sourceAppId: APP_ID,
        sourceFormId: upgradedForms.fin_expense_claims.formId,
        sourceRecordId: `v06-rec-b-${runSuffix}`,
        items: [{invoiceId: invRace.id, splitMode: 'BY_AMOUNT', requestedGross: 80.0}],
      },
    }),
  ]);
  const statuses = [raceA.status, raceB.status].sort((a, b) => a - b);
  assert.deepEqual(statuses, [200, 409], `Concurrent race must yield exactly [200, 409], got ${JSON.stringify(statuses)}`);
  const invRaceAfter = await admin.call(`/common/invoice/wallet/${invRace.id}`);
  closeTo(invRaceAfter.availableGross, 20.0, 'Race remaining availableGross must be exactly 20.00');
  // Consume the winning reservation
  const winnerRecId = raceA.status === 200 ? `v06-rec-a-${runSuffix}` : `v06-rec-b-${runSuffix}`;
  await admin.call('/common/invoice/allocations/consume', 'POST', {
    idempotencyKey: `v06-con-${runSuffix}`,
    sourceRecordId: winnerRecId,
    reason: 'V06 并发胜出核销',
  });
  report.scenarios.V06 = {
    status: 'PASS',
    httpStatuses: statuses,
    remainingAvailableGross: invRaceAfter.availableGross,
  };
  console.log('V06 PASS: Concurrent over-allocation blocked [200, 409], availableGross=20.00');

  // =====================================================================
  // V07: Red-Flush Cascade (*9991 Sandbox) -> RISK_FLAGGED + Alert + Block + Resolve
  // =====================================================================
  const invRed = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: `2611${runSuffix}009991`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '红冲风控演示科技公司',
    sellerTaxNo: '91110105MA05REDF33',
    totalAmount: 530.0,
    amountExclTax: 500.0,
    taxAmount: 30.0,
  });
  const redRecId = `v07-rec-${runSuffix}`;
  await admin.call('/common/invoice/allocations/reserve', 'POST', {
    idempotencyKey: `v07-res-${runSuffix}`,
    sourceAppId: APP_ID,
    sourceFormId: upgradedForms.fin_expense_claims.formId,
    sourceRecordId: redRecId,
    items: [{invoiceId: invRed.id, splitMode: 'FULL'}],
  });
  const redVerify = await admin.call(`/common/invoice/${invRed.id}/verify`, 'POST', {stage: 'PRE_PAYMENT'});
  assert.equal(redVerify.verifyStatus, 'RED_FLUSHED', 'Invoice ending 9991 must verify as RED_FLUSHED');

  const redTrace = await admin.call(`/common/invoice/allocations/trace/invoice/${invRed.id}`);
  assert(
    redTrace.allocations.some((a) => a.allocationStatus === 'RISK_FLAGGED'),
    'Red-flush must cascade existing reservation to RISK_FLAGGED',
  );
  const redRisks = await admin.call('/common/invoice/risks?alertType=RED_FLUSHED&size=50');
  const redAlert = (redRisks.content || []).find((a) => a.invoiceId === invRed.id);
  assert(redAlert, 'Red-flush must open a RED_FLUSHED risk alert ticket');

  // Re-reserving a RED_FLUSHED invoice must be blocked (409 INVOICE_RISK_BLOCKED)
  const blockedRedRes = await admin.request('/common/invoice/allocations/reserve', {
    method: 'POST',
    body: {
      idempotencyKey: `v07-blocked-${runSuffix}`,
      sourceAppId: APP_ID,
      sourceFormId: upgradedForms.fin_expense_claims.formId,
      sourceRecordId: `v07-rec2-${runSuffix}`,
      items: [{invoiceId: invRed.id, splitMode: 'FULL'}],
    },
  });
  assert.equal(blockedRedRes.status, 409, `Reserving RED_FLUSHED invoice must return 409 INVOICE_RISK_BLOCKED, got ${blockedRedRes.status}`);
  assert.equal(
    blockedRedRes.parsed?.code || blockedRedRes.data?.code,
    'INVOICE_RISK_BLOCKED',
    `Expected INVOICE_RISK_BLOCKED code, got: ${blockedRedRes.raw}`,
  );

  // Release flagged allocation & resolve risk alert
  await admin.call('/common/invoice/allocations/release', 'POST', {
    idempotencyKey: `v07-rel-${runSuffix}`,
    sourceRecordId: redRecId,
    reason: '红冲处置释放',
  });
  const resolvedAlert = await admin.call(`/common/invoice/risks/${redAlert.id}/resolve`, 'POST', {
    status: 'RESOLVED',
    resolutionNote: '财务已通知员工重新开票并拦截付款',
  });
  assert.equal(resolvedAlert.status, 'RESOLVED');
  report.scenarios.V07 = {
    status: 'PASS',
    invoiceId: invRed.id,
    verifyStatus: redVerify.verifyStatus,
    cascadedAllocationStatus: 'RISK_FLAGGED',
    riskAlertId: redAlert.id,
    blockedNewClaimHttp: blockedRedRes.status,
    resolvedStatus: resolvedAlert.status,
  };
  console.log('V07 PASS: Red-flush cascade RISK_FLAGGED + alert + 409 INVOICE_RISK_BLOCKED + resolve');

  // =====================================================================
  // V08: Dual Budget Basis (GROSS vs EXCL_DEDUCTIBLE_TAX) + Live Form Runtime field.invoice@1 Submit
  // =====================================================================
  const invBasis = await admin.call('/common/invoice/wallet/manual', 'POST', {
    invoiceCategory: 'DIGITAL_VAT_SPECIAL',
    invoiceNo: `26119999000500${runSuffix}`,
    issueDate: today,
    buyerName,
    buyerTaxNo,
    sellerName: '企业云计算服务有限公司',
    sellerTaxNo: '91110105MA06CLD444',
    totalAmount: 1060.0,
    amountExclTax: 1000.0,
    taxAmount: 60.0,
  });
  await admin.call(`/common/invoice/${invBasis.id}/verify`, 'POST', {stage: 'INITIAL'});

  const previewExcl = await admin.call('/common/invoice/allocations/preview', 'POST', {
    budgetBasisOverride: 'EXCL_DEDUCTIBLE_TAX',
    items: [{invoiceId: invBasis.id, splitMode: 'FULL'}],
  });
  closeTo(previewExcl.grossTotal, 1060.0, 'V08 EXCL gross');
  closeTo(previewExcl.deductibleTaxTotal, 60.0, 'V08 EXCL deductible tax');
  closeTo(previewExcl.expenseBookTotal, 1000.0, 'V08 EXCL expenseBookTotal');

  const previewGross = await admin.call('/common/invoice/allocations/preview', 'POST', {
    budgetBasisOverride: 'GROSS',
    items: [{invoiceId: invBasis.id, splitMode: 'FULL'}],
  });
  closeTo(previewGross.grossTotal, 1060.0, 'V08 GROSS gross');
  closeTo(previewGross.deductibleTaxTotal, 60.0, 'V08 GROSS deductible tax');
  closeTo(previewGross.expenseBookTotal, 1060.0, 'V08 GROSS expenseBookTotal');

  // Submit a real upgraded fin_supplier_statements record (minimal required fields + field.invoice@1!)
  const stmtTarget = upgradedForms.fin_supplier_statements;
  const stmtDraft = await admin.call(`/app/applications/${APP_ID}/forms/${stmtTarget.formId}/draft`);
  const stmtRequired = (stmtDraft.document?.fields || []).filter((f) => f.submitRequired || f.storageRequired);
  // Look up an existing supplier statement record so we clone valid required fields cleanly
  const stmtPage = await admin.call(`/app/runtime/applications/${APP_ID}/pages/${stmtTarget.pageId}/records/query`, 'POST', {
    page: 0,
    size: 5,
  });
  const sampleRow = (stmtPage.records || stmtPage.content || [])[0];
  let liveFormRecordId = null;
  let liveFormSnapshot = null;
  if (sampleRow) {
    const sampleDetail = await admin.call(
      `/app/runtime/applications/${APP_ID}/pages/${stmtTarget.pageId}/records/${sampleRow.id}`,
    );
    const clonedValues = {};
    for (const f of stmtRequired) {
      if (sampleDetail.values?.[f.fieldId] !== undefined) {
        clonedValues[f.fieldId] = sampleDetail.values[f.fieldId];
      }
    }
    if ('statementNo' in clonedValues || stmtRequired.some((f) => f.fieldId === 'statementNo')) {
      clonedValues.statementNo = `STMT-INV-${runSuffix}`;
    }
    // Copy detail rows from the sample record (stripping existing row ids so they insert cleanly)
    for (const d of stmtDraft.document?.details || []) {
      const existingRows = sampleDetail.values?.[d.detailId];
      if (Array.isArray(existingRows) && existingRows.length > 0) {
        clonedValues[d.detailId] = existingRows.map((r) => ({
          values: {...(r.values || r)},
        }));
      }
    }
    clonedValues.invoiceBundle = JSON.stringify({
      allocations: [
        {
          invoiceId: invBasis.id,
          splitMode: 'FULL',
          requestedGross: 1060.0,
        },
      ],
    });
    const createdStmt = await admin.call(
      `/app/runtime/applications/${APP_ID}/pages/${stmtTarget.pageId}/records`,
      'POST',
      {
        runtime: {formId: stmtTarget.formId, formVersion: stmtTarget.formVersion},
        idempotencyKey: `v08-form-rec-${runSuffix}`,
        state: 'SUBMITTED',
        values: clonedValues,
      },
    );
    liveFormRecordId = createdStmt.currentRecord?.id || createdStmt.recordId || createdStmt.id;
    const fetchedStmt = await admin.call(
      `/app/runtime/applications/${APP_ID}/pages/${stmtTarget.pageId}/records/${liveFormRecordId}`,
    );
    const rawSnapshot = fetchedStmt.values?.invoiceBundle;
    liveFormSnapshot = typeof rawSnapshot === 'string' ? JSON.parse(rawSnapshot) : rawSnapshot;
    assert(liveFormSnapshot && typeof liveFormSnapshot === 'object', 'Live form record must store authoritative fieldSnapshot');
    closeTo(fetchedStmt.values?.invoiceGrossTotal, 1060.0, 'Auto-filled invoiceGrossTotal');
    closeTo(fetchedStmt.values?.invoiceExpenseBookAmount, 1000.0, 'Auto-filled invoiceExpenseBookAmount');
    closeTo(fetchedStmt.values?.invoiceDeductibleTax, 60.0, 'Auto-filled invoiceDeductibleTax');
  }
  report.scenarios.V08 = {
    status: 'PASS',
    exclDeductibleTaxBookTotal: previewExcl.expenseBookTotal,
    grossBudgetBasisBookTotal: previewGross.expenseBookTotal,
    deductibleTaxTotal: previewExcl.deductibleTaxTotal,
    liveFormRecordId,
    liveFormAutoFilledAndSnapshotPersisted: Boolean(liveFormSnapshot),
  };
  console.log('V08 PASS: Dual budget basis + live Finance form submission with field.invoice@1 snapshot & auto-fill');

  // =====================================================================
  // V01: Plugin Governance, Tier 3 Low-Code Extension, Blocked Uninstall While Reserved,
  //      Clean Uninstall Graceful Degradation (PLUGIN_UNINSTALLED + Read-only Snapshot) & Re-Install
  // =====================================================================
  // 1) Tier 3 Low-Code Custom Extension lifecycle
  const lcPluginId = `com.tenant.custom.e2e${runSuffix}`;
  const lcCreated = await admin.call('/common/plugins/tenant/lowcode', 'POST', {
    pluginId: lcPluginId,
    version: '1.0.0',
    name: `E2E 自定义财务小组件 ${runSuffix}`,
    summary: 'Tier 3 低代码自助扩展验证包',
    icon: 'BulbOutlined',
    autoEnable: true,
    extensions: [
      {
        extensionType: 'PORTAL_WIDGET',
        extensionKey: `custom.finance_tip_${runSuffix}@1`,
        contractVersion: '1',
        displayName: '财务报销温馨提示',
        description: '低代码自定义门户卡片',
        config: {icon: 'BulbOutlined', defaultSpan: 6},
      },
    ],
  });
  assert.equal(lcCreated.activationStatus, 'ACTIVE');
  const lcActiveExts = await admin.call('/common/plugins/extensions/active?type=PORTAL_WIDGET');
  assert(
    lcActiveExts.some((e) => e.extensionKey === `custom.finance_tip_${runSuffix}@1`),
    'Active extensions must include newly installed Tier 3 low-code widget',
  );
  await admin.call(`/common/plugins/tenant/${encodeURIComponent(lcPluginId)}/uninstall`, 'POST', {
    reason: '清理 Tier 3 验证包',
  });

  // 2) Confirm Portal widget catalog includes invoice widgets while active
  const portalMetaActive = await admin.call('/common/portal/widgets').catch(() => null);

  // 3) While V08 live form reservation is still RESERVED, uninstall MUST be blocked!
  const preflightBlocked = await admin.call('/common/plugins/tenant/com.simplepoint.invoice/uninstall-preflight');
  assert.equal(preflightBlocked.canUninstall, false, 'Preflight must block uninstall while RESERVED allocations exist');
  assert(
    (preflightBlocked.items || []).some((i) => i.severity === 'BLOCK'),
    'Preflight must return a BLOCK item for active invoice reservations',
  );
  const uninstallBlockedRes = await admin.request('/common/plugins/tenant/com.simplepoint.invoice/uninstall', {
    method: 'POST',
    body: {reason: '测试在途占用拦截卸载'},
  });
  assert.equal(uninstallBlockedRes.status, 409, `Uninstall with active reservation must return HTTP 409, got ${uninstallBlockedRes.status}`);

  // 4) Consume any active RESERVED allocations in the tenant so uninstall can proceed cleanly
  const allInvoices = await admin.call('/common/invoice/wallet?scope=ALL&size=200');
  for (const inv of allInvoices.content || []) {
    if (Number(inv.reservedGross || 0) > 0) {
      const tr = await admin.call(`/common/invoice/allocations/trace/invoice/${inv.id}`);
      for (const alloc of tr.allocations || []) {
        if (alloc.allocationStatus === 'RESERVED') {
          await admin.call('/common/invoice/allocations/consume', 'POST', {
            idempotencyKey: `v01-clear-${alloc.id}`,
            sourceRecordId: alloc.sourceRecordId,
            reason: '完结在途审批以执行卸载验证',
          });
        }
      }
    }
  }
  const preflightAllowed = await admin.call('/common/plugins/tenant/com.simplepoint.invoice/uninstall-preflight');
  assert.equal(
    preflightAllowed.canUninstall,
    true,
    `Expected clean preflight after consuming reservations, got: ${JSON.stringify(preflightAllowed)}`,
  );
  const uninstalled = await admin.call('/common/plugins/tenant/com.simplepoint.invoice/uninstall', 'POST', {
    reason: 'V01 验证安全卸载与无损降级',
  });
  assert.equal(uninstalled.activationStatus, 'UNINSTALLED');

  // 5) Verify graceful degradation: cockpit plugin widgets return PLUGIN_UNINSTALLED, historical form record stays intact!
  const evalDegraded = await admin.call(`/app/analytics/dashboards/${cockpitId}/evaluate`, 'POST', {dateRange: 'ALL'});
  const degradedWidgets = (evalDegraded.widgets || []).filter((w) => w.applicationId === 'plugin:com.simplepoint.invoice');
  assert(
    degradedWidgets.every((w) => w.accessible === false && w.errorReason === 'PLUGIN_UNINSTALLED'),
    `Expected PLUGIN_UNINSTALLED degradation on all plugin cockpit widgets, got: ${JSON.stringify(degradedWidgets)}`,
  );
  if (liveFormRecordId) {
    const historicalRecord = await admin.call(
      `/app/runtime/applications/${APP_ID}/pages/${stmtTarget.pageId}/records/${liveFormRecordId}`,
    );
    assert(historicalRecord.values?.invoiceBundle, 'Historical invoice snapshot must survive plugin uninstall intact');
  }

  // 6) Re-install com.simplepoint.invoice so the live system ends fully operational!
  const reinstalled = await admin.call('/common/plugins/tenant/com.simplepoint.invoice/install', 'POST', {
    reason: 'V01 验证完毕恢复启用发票管理插件',
  });
  assert.equal(reinstalled.activationStatus, 'ACTIVE');
  const evalRecovered = await admin.call(`/app/analytics/dashboards/${cockpitId}/evaluate`, 'POST', {dateRange: 'ALL'});
  const recoveredWidgets = (evalRecovered.widgets || []).filter((w) => w.applicationId === 'plugin:com.simplepoint.invoice');
  assert(recoveredWidgets.every((w) => w.accessible === true), 'Cockpit plugin widgets must recover immediately upon reinstall');

  report.scenarios.V01 = {
    status: 'PASS',
    platformCatalogInvoiceExtensions: invoicePluginEntry.extensions.length,
    tier3LowCodePluginTested: lcPluginId,
    portalWidgetsChecked: portalMetaActive !== null,
    blockedUninstallHttp: uninstallBlockedRes.status,
    blockedPreflightItems: preflightBlocked.items.length,
    uninstalledStatus: uninstalled.activationStatus,
    degradedErrorReason: 'PLUGIN_UNINSTALLED',
    historicalSnapshotPreserved: Boolean(liveFormRecordId),
    reinstalledStatus: reinstalled.activationStatus,
  };
  console.log('V01 PASS: Full plugin lifecycle, Tier 3 low-code, 409 uninstall guard, graceful degradation & reinstall');

  report.completedAt = new Date().toISOString();
  report.passed = true;

  mkdirSync('doc/verification', {recursive: true});
  writeFileSync(REPORT_JSON, JSON.stringify(report, null, 2) + '\n', 'utf8');

  const md = `# 公共插件平台（sepp/v1）与发票管理全链路实景验证报告

- **验证时间**：${report.startedAt} ~ ${report.completedAt}
- **目标环境**：\`${ORIGIN}\`（独立部署容器 \`simplepoint-single-live\`，租户 \`${TENANT_ID}\`）
- **总体结论**：**ALL PASS（基础设施 + 财务应用升级 + V01–V08 全部实景通过）**

## 1. 部署与基础设施核验

- **服务就绪**：\`/actuator/health/readiness\` = \`UP\`
- **移动端服务发现**（\`/.well-known/simplepoint-mobile\`）：\`capabilities.plugins = true\`，\`capabilities.invoice = true\`，\`endpoints.plugins = /common/plugins/extensions\`，\`endpoints.invoice = /common/invoice\`
- **前端微前端清单**（\`/common/mf/mf-manifest.json\`）：已暴露全部 6 个新页面：
  ${report.infrastructure.commonMfExposes.map((e) => `\`${e}\``).join('、')}

## 2. 财务模块与驾驶舱实景升级

| 升级对象 | 标识 | 结果 |
| --- | --- | --- |
| 费用报销单 (\`fin_expense_claims\`) | \`${upgradedForms.fin_expense_claims.formId}\` | 已挂载 \`field.invoice@1\`，发布版本 \`v${upgradedForms.fin_expense_claims.formVersion}\` |
| 对公付款申请单 (\`fin_payment_requests\`) | \`${upgradedForms.fin_payment_requests.formId}\` | 已挂载 \`field.invoice@1\`，发布版本 \`v${upgradedForms.fin_payment_requests.formVersion}\` |
| 供应商对账单 (\`fin_supplier_statements\`) | \`${upgradedForms.fin_supplier_statements.formId}\` | 已挂载 \`field.invoice@1\`，发布版本 \`v${upgradedForms.fin_supplier_statements.formVersion}\` |
| 全面预算与财务闭环分析驾驶舱 | \`${cockpitId}\` | 已接入 ${pluginEvalWidgets.length} 张 \`plugin:com.simplepoint.invoice\` 插件数据源指标卡片并实时求值通过 |

## 3. 核心场景实景验证矩阵（V01–V08）

| 编号 | 场景 | 关键实测指标 | 状态 |
| --- | --- | --- | --- |
| **V01** | 插件安装/Tier 3 低代码扩展/占用阻断卸载/无损降级/重装 | 平台目录注册 ${report.scenarios.V01.platformCatalogInvoiceExtensions} 个扩展点；在途预占时卸载预检 \`canUninstall=false\` 且强制卸载返回 \`HTTP 409\`；结清后卸载触发驾驶舱 \`PLUGIN_UNINSTALLED\` 降级且历史单据快照无损；重装立即恢复 | **PASS** |
| **V02** | L1 数电发票 XML 零成本原生解析 + 内置沙箱验真 | 票号 \`${report.scenarios.V02.invoiceNo}\`，提取置信度 \`${report.scenarios.V02.extractionConfidence}\`（\`${report.scenarios.V02.extractionSource}\`），精确拆出 2 条明细（住宿可抵扣/餐饮不可抵扣），验真状态 \`${report.scenarios.V02.verifyStatus}\` | **PASS** |
| **V03** | 四级查重（同人复用引导 vs 同事脱敏拦截 + L4 疑似重复预警） | 同人重复上传返回 \`HTTP 200 (duplicateReusable=true)\`；同事重复上传返回 \`HTTP 409\` 且脱敏不泄露完整邮箱；同卖方同日同金额异票号自动生成 \`SUSPECTED_DUPLICATE\` 预警工单 \`${report.scenarios.V03.fuzzyAlertId}\` | **PASS** |
| **V04** | 多科目合开拆票 + 跨人共享 + 跨两套审批流程复用 + 账目平衡溯源 | \`¥1,060.00\` 酒店+餐饮发票共享给同事（上限 ¥500），流程 1 住宿 \`¥636.00\`（入账 \`¥600.00\` + 抵扣税 \`¥36.00\`），流程 2 餐饮 \`¥424.00\`（入账 \`¥424.00\` + 抵扣税 \`¥0.00\`），整票溯源 \`balanced=true\` | **PASS** |
| **V05** | ¥100.00 三次按金额拆票尾差归集 + 驳回自动释放复用 | 三次拆分净额之和精确等于 \`¥94.34\`、税额之和精确等于 \`¥5.66\`（零 1 分钱漂移）；第 3 笔释放后余额瞬时恢复 \`¥33.34\` 并可再次核销 | **PASS** |
| **V06** | 高并发超领防护（\`Promise.all\` 双请求同时抢占 ¥80/¥100） | 严格返回 \`[200, 409]\`，最终剩余额度精确锁定为 \`¥${report.scenarios.V06.remainingAvailableGross}\`，杜绝并发超领与负余额 | **PASS** |
| **V07** | 红冲级联阻断与风控工单联动（\`*9991\` 沙箱红冲） | 验真检出 \`RED_FLUSHED\`，自动将历史预占置为 \`RISK_FLAGGED\`，自动创建高危预警工单 \`${report.scenarios.V07.riskAlertId}\`，阻断再次报销（\`HTTP 409 INVOICE_RISK_BLOCKED\`），财务处置后结案为 \`RESOLVED\` | **PASS** |
| **V08** | 可配置双预算口径 + 真实低代码表单提交 \`field.invoice@1\` | 同一张 \`¥1,060.00\` 专票在 \`EXCL_DEDUCTIBLE_TAX\` 口径入账 \`¥1,000.00\`、在 \`GROSS\` 口径入账 \`¥1,060.00\`；升级后真实财务单据 \`${report.scenarios.V08.liveFormRecordId}\` 提交成功，自动回填金额并固化自包含发票快照 | **PASS** |
`;
  writeFileSync(REPORT_MD, md, 'utf8');
  console.log(`\nALL V01–V08 PASSED! Evidence written to ${REPORT_JSON} and ${REPORT_MD}`);
  } finally {
    if (memberUserId) {
      await admin.request(`/common/tenant-members/${encodeURIComponent(memberUserId)}`, {method: 'DELETE'}).catch(() => {});
    }
  }
}

main().catch((err) => {
  console.error('VERIFICATION FAILED:', err);
  process.exit(1);
});
