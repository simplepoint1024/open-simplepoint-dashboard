import assert from 'node:assert/strict';
import test from 'node:test';
import {
  INVOICE_COMPONENT,
  buildDetailRowsFromAllocations,
  buildInvoiceFieldValue,
  formatInvoiceFieldSummary,
  getBuyerLampFromReport,
  getInvoiceFileUrl,
  getReuseLamp,
  getVerifyLamp,
  initializeInvoiceComponent,
  parseInvoiceFieldValue,
  readInvoiceComponentOptions,
  serializeInvoiceFieldValue,
} from './model.ts';

test('initializeInvoiceComponent seeds defaults without overwriting explicit settings', () => {
  const initialized = initializeInvoiceComponent({
    componentId: 'c1',
    componentType: INVOICE_COMPONENT,
    componentVersion: '1',
    properties: {
      allowPartialSplit: {kind: 'BOOLEAN', value: 'false'},
    },
  });
  const opts = readInvoiceComponentOptions(initialized.properties);
  assert.equal(opts.allowPartialSplit, false);
  assert.equal(opts.allowMultiple, true);
  assert.equal(opts.allowCrossUserShared, true);
  assert.equal(opts.budgetBasisOverride, 'INHERIT_TENANT');
  assert.equal(opts.requireVerifiedOverride, 'INHERIT_TENANT');
});

test('parseInvoiceFieldValue, serializeInvoiceFieldValue, and formatInvoiceFieldSummary handle single and multi-allocation snapshots', () => {
  const single = buildInvoiceFieldValue([
    {
      allocationId: 'alloc-1',
      invoiceId: 'inv-1',
      invoiceLineId: 'line-1',
      splitMode: 'BY_LINE',
      allocatedGross: '636.00',
      allocatedNet: '600.00',
      allocatedTax: '36.00',
      taxDeductible: true,
      deductibleTaxAmount: '36.00',
      budgetBasis: 'EXCL_DEDUCTIBLE_TAX',
      expenseBookAmount: '600.00',
      snapshot: {
        invoiceNo: '24442000000012345678',
        invoiceCategory: 'DIGITAL_VAT_SPECIAL',
        sellerName: '深圳某某大酒店有限公司',
        issueDate: '2026-12-15',
        goodsSummary: '*住宿服务*标准间住宿费',
        verifyStatus: 'VERIFIED',
        totalAmount: '1060.00',
        sharedMultiClaim: true,
      },
    },
  ]);

  const json = serializeInvoiceFieldValue(single);
  assert.ok(json);
  const reparsed = parseInvoiceFieldValue(json);
  assert.ok(reparsed);
  assert.equal(reparsed.totals.count, 1);
  assert.equal(reparsed.totals.grossTotal, '636.00');
  assert.equal(reparsed.totals.deductibleTaxTotal, '36.00');
  assert.equal(reparsed.totals.expenseBookTotal, '600.00');
  assert.equal(formatInvoiceFieldSummary(json), '数电专票 · 含税 ¥636.00 (可抵扣税 ¥36.00)');

  const multi = buildInvoiceFieldValue([
    ...single.allocations,
    {
      allocationId: 'alloc-2',
      invoiceId: 'inv-2',
      invoiceLineId: null,
      splitMode: 'FULL',
      allocatedGross: '424.00',
      allocatedNet: '400.00',
      allocatedTax: '24.00',
      taxDeductible: false,
      deductibleTaxAmount: '0.00',
      budgetBasis: 'EXCL_DEDUCTIBLE_TAX',
      expenseBookAmount: '424.00',
      snapshot: {
        invoiceNo: '24442000000087654321',
        invoiceCategory: 'DIGITAL_VAT_NORMAL',
        sellerName: '某某餐饮有限公司',
        issueDate: '2026-12-15',
        goodsSummary: '*餐饮服务*晚餐',
        verifyStatus: 'SANDBOX_VERIFIED',
        totalAmount: '424.00',
        sharedMultiClaim: false,
      },
    },
  ]);
  assert.equal(multi.totals.grossTotal, '1060.00');
  assert.equal(multi.totals.expenseBookTotal, '1024.00');
  assert.equal(multi.totals.deductibleTaxTotal, '36.00');
  assert.equal(formatInvoiceFieldSummary(multi), '2 张发票(2 笔) · 含税 ¥1,060.00 (可抵扣税 ¥36.00)');
  assert.equal(formatInvoiceFieldSummary(null), '—');
});

test('3-lamp helpers map verification, buyer match, and multi-claim states cleanly', () => {
  assert.equal(getVerifyLamp('VERIFIED').color, 'success');
  assert.equal(getVerifyLamp('RED_FLUSHED').color, 'error');
  assert.equal(getVerifyLamp('SANDBOX_VERIFIED').label, '沙箱已验');
  assert.equal(
    getBuyerLampFromReport({
      overallLevel: 'BLOCKED',
      items: [{ruleCode: 'BUYER_MATCH', level: 'BLOCK', message: '抬头不符'}],
    }).color,
    'error',
  );
  assert.equal(
    getBuyerLampFromReport({
      overallLevel: 'BLOCKED',
      items: [{ruleCode: 'BUYER_NAME_TAX_MATCH', level: 'BLOCK', message: '抬头不符'}],
    }).color,
    'error',
  );
  assert.equal(getReuseLamp(true, 'BY_LINE').color, 'purple');
  assert.equal(getReuseLamp(false, 'FULL').color, 'blue');
});

test('detail row generation and original file URLs respect configured mappings', () => {
  const opts = readInvoiceComponentOptions({
    detailTargetId: {kind: 'STRING', value: 'expenseItems'},
    detailDateFieldId: {kind: 'STRING', value: 'expenseDate'},
    detailInvoiceNoFieldId: {kind: 'STRING', value: 'invoiceNo'},
    detailAmountFieldId: {kind: 'STRING', value: 'lineAmount'},
    detailDescriptionFieldId: {kind: 'STRING', value: 'expenseDesc'},
  });
  assert.equal(opts.detailTargetId, 'expenseItems');
  const rows = buildDetailRowsFromAllocations(
    [
      {
        allocationId: 'alloc-1',
        invoiceId: 'inv-1',
        invoiceLineId: 'line-1',
        splitMode: 'BY_LINE',
        allocatedGross: '636.00',
        allocatedNet: '600.00',
        allocatedTax: '36.00',
        taxDeductible: true,
        deductibleTaxAmount: '36.00',
        budgetBasis: 'EXCL_DEDUCTIBLE_TAX',
        expenseBookAmount: '600.00',
        snapshot: {
          invoiceNo: '24442000000012345678',
          sellerName: '深圳大酒店',
          issueDate: '2026-12-18',
          goodsSummary: '*住宿服务*标准间',
        },
      },
    ],
    opts,
  );
  assert.equal(rows.length, 1);
  assert.deepEqual(rows[0], {
    expenseDate: '2026-12-18',
    invoiceNo: '24442000000012345678',
    lineAmount: '636.00',
    expenseDesc: '深圳大酒店 · *住宿服务*标准间',
  });
  assert.equal(getInvoiceFileUrl('inv/1'), '/common/invoice/wallet/inv%2F1/file');
  assert.equal(getInvoiceFileUrl('inv-1', true), '/common/invoice/wallet/inv-1/file?download=true');
});
